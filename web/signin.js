const el = id => document.getElementById(id);
let login, checking = false;

function auth(action, body = {}) {
  return apiJson("/api/auth/" + action, {
    method: "POST", headers: {"Content-Type": "application/json", "X-Afterglow": "1"},
    body: JSON.stringify(body), redirect: "error"
  });
}

function authAction(id, action) {
  const node = el(id);
  node.addEventListener(node.matches("form") ? "submit" : "click", async event => {
    event.preventDefault();
    showError("");
    const button = event.submitter || node;
    button.disabled = true;
    try { await action(); }
    catch (e) { showError(e.message); }
    finally { button.disabled = false; }
  });
}

function waiting(active) {
  el("choices").hidden = active;
  el("returnForm").hidden = !active;
  el("returnUrl").value = "";
  if (!active) el("providerLink").removeAttribute("href");
}

for (const provider of ["Google", "SignInWithApple"]) {
  authAction(provider, async () => {
    const result = await auth("begin", {provider});
    el("providerLink").href = result.url;
    el("instructions").textContent = login.handler === "enabled"
      ? "Finish signing in with Oasis and allow Windows to open Afterglow. This page will update automatically."
      : "Finish signing in with Oasis in the new tab, then return here.";
    waiting(true);
    el("providerLink").click();
  });
}
authAction("cancelLogin", async () => { await auth("cancel"); waiting(false); });
authAction("emailForm", async () => {
  const password = el("password").value;
  el("password").value = "";
  await auth("password", {email: el("email").value, password});
  location.reload();
});
authAction("returnForm", async () => {
  const url = el("returnUrl").value;
  el("returnUrl").value = "";
  await auth("callback", {url});
  location.reload();
});
authAction("signout", async () => {
  if (!confirm("Sign out of Afterglow and the Python tools on this computer?")) return;
  queued.clear();
  clearTimeout(wakeup);
  await auth("logout");
  location.reload();
});
authAction("handlerBtn", async () => {
  const enable = login.handler === "available";
  if (!confirm(enable ? "Register Afterglow to open rainmaker:// links for this Windows user?"
                      : "Remove Afterglow’s Windows link registration?")) return;
  await auth("handler", {enable});
  location.reload();
});

async function start() {
  try { login = await auth("status"); }
  catch {
    // Remote dashboards can still use the light API, never the sign-in form.
    const response = await fetch("/api/lights");
    login = {signedIn: (await response.json()).signedIn, remote: true};
  }
  const signed = login.signedIn;
  el("signin").hidden = signed || login.remote === true;
  el("cards").hidden = el("refreshBtn").hidden = !signed;
  el("signout").hidden = !signed || !!login.remote;
  if (login.handler && login.handler !== "unsupported") {
    el("integration").hidden = false;
    const enabled = login.handler === "enabled";
    el("handlerBtn").textContent = enabled ? "Disable automatic return" : "Enable automatic return";
    el("handlerBtn").hidden = login.handler === "conflict";
    el("handlerInfo").textContent = login.handler === "conflict"
      ? "An existing Windows setting prevents automatic return. Use the manual option."
      : "Windows can open rainmaker:// links in this copy of Afterglow. Disable this before moving or deleting the project.";
  }
  if (signed) {
    poll(true);
    setInterval(() => {
      if (!document.hidden && state.dragging.size === 0) poll(false);
    }, 5000);
  } else {
    el("status").textContent = login.remote ? "Sign in on the computer running Afterglow." : "Ready to sign in";
    if (login.remote) return;
    setInterval(async () => {
      if (checking || el("returnForm").hidden) return;
      checking = true;
      try {
        const result = await auth("status");
        if (result.signedIn) location.reload();
        else if (!result.pending) {
          waiting(false);
          showError("Sign-in ended. Please start again.");
        }
      } catch (e) { showError(e.message); }
      finally { checking = false; }
    }, 1800);
  }
}
start().catch(e => showError(e.message));
