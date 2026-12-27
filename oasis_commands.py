"""Shared write serialization and bounded, anonymous diagnostics for the bridge and CLI."""
import json
import os
import tempfile
import time
from contextlib import contextmanager
from pathlib import Path

LIMIT = 40


@contextmanager
def _locked(path):
    # A distinct file from the session lock: a PUT may need to refresh tokens.
    with path.open("a+b") as lock:
        if os.name == "nt":
            import msvcrt
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_LOCK, 1)
        else:
            import fcntl
            fcntl.flock(lock, fcntl.LOCK_EX)
        yield


def _failed(row):
    status = str(row.get("status", "")).strip().lower()
    return (status in {"fail", "failed", "failure", "error", "offline", "false", "rejected"}
            or (status.isdigit() and int(status) >= 400)
            or row.get("success") is False or row.get("ok") is False
            or bool(row.get("error")) or row.get("error_code") not in (None, "", 0, "0"))


def unconfirmed(response, ids):
    """An HTTP ack alone is not a physical confirmation. Respect explicit node results."""
    if isinstance(response, dict):
        rows = next((response[k] for k in ("results", "responses", "nodes", "data")
                     if isinstance(response.get(k), list)), [response])
    else:
        rows = response if isinstance(response, list) else []
    seen, failed = set(), set()
    for row in rows:
        if not isinstance(row, dict):
            continue
        node = row.get("node_id") or row.get("id")
        if node in ids:
            seen.add(node)
            if _failed(row):
                failed.add(node)
        elif _failed(row) and not node:
            return ids
    if seen:
        return failed | (ids - seen)
    if (isinstance(response, dict) and _failed(response)) or any(
            isinstance(r, dict) and ("node_id" in r or _failed(r)) for r in rows):
        return ids
    return set()


def _kind(entry):
    values = next(iter(entry["payload"].values()))
    if "Light Set" in values:
        return "RGB"
    keys = {key.lower() for key in values}
    if keys & {"cct", "temperature", "color_temp", "color temperature", "kelvin"}:
        return "white"
    return "brightness" if keys & {"brightness", "bright"} else "power"


def history(token_file):
    try:
        rows = json.loads(Path(token_file).with_name("commands.json").read_text(encoding="utf8"))
        return rows[-LIMIT:] if isinstance(rows, list) else []
    except (ValueError, OSError):
        return []


def _record(token_file, event, **counts):
    # Only callers below supply the event enum and numeric fields. No payloads or exceptions.
    path = Path(token_file).with_name("commands.json")
    try:
        with _locked(path.with_suffix(".log.lock")):
            rows = history(token_file)
            if event in ("connectivity", "poll error"):
                last = next((r for r in reversed(rows) if isinstance(r, dict)
                             and r.get("event") in ("connectivity", "poll error")), None)
                if last and last.get("event") == event and all(last.get(k) == v for k, v in counts.items()):
                    return
            rows.append(dict(time=int(time.time()), event=event, **counts))
            with tempfile.NamedTemporaryFile(dir=path.parent, mode="w", delete=False) as tmp:
                json.dump(rows[-LIMIT:], tmp)
            try:
                os.replace(tmp.name, path)
            finally:
                Path(tmp.name).unlink(missing_ok=True)
    except OSError:
        pass  # A diagnostic failure must never cause a command to be replayed.


def connectivity(token_file, online=None):
    if online is None:
        _record(token_file, "poll error")
    else:
        _record(token_file, "connectivity", online=sum(bool(v) for v in online), total=len(online))


def send(token_file, entries, put):
    """Serialize even separate CLI processes. Group changes stay in one PUT."""
    ids = {e["node_id"] for e in entries}
    if not ids or "" in ids or len(ids) != len(entries):
        raise ValueError("Expected one command per light")
    kinds = {_kind(entry) for entry in entries}
    kind = kinds.pop() if len(kinds) == 1 else "mixed"
    with _locked(Path(token_file).with_name("commands.lock")):
        start = time.monotonic()
        failed = None
        try:
            response = put()
            failed = unconfirmed(response, ids)
        finally:
            ms = round((time.monotonic() - start) * 1000)
            _record(token_file, kind, total=len(ids), ms=ms,
                    unconfirmed=len(ids) if failed is None else len(failed),
                    error=failed is None)
        return response, failed, ms
