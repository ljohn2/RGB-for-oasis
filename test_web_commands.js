// Run the real dashboard script with a simulated clock and no browser or hardware.
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const vm = require("node:vm");
const test = require("node:test");

function dashboard() {
  const html = readFileSync("web/index.html", "utf8");
  const script = html.match(/<script>([\s\S]*?)<\/script>/)[1];
  let now = 0;
  let timer;
  let complete;
  const requests = [];
  const errors = [];
  const context = vm.createContext({
    performance: { now: () => now },
    navigator: {},
    document: { getElementById: () => ({}) },
    setTimeout(fn, ms) { timer = {fn, time: now + Math.max(0, ms)}; },
    clearTimeout() { timer = null; },
    request(url, opts) {
      assert.equal(url, "/api/batch/set");
      requests.push(JSON.parse(opts.body).changes);
      return new Promise(resolve => { complete = resolve; });
    },
    report: msg => errors.push(msg),
  });
  vm.runInContext(script + `
    state.lights = [{id: "a"}, {id: "b"}];
    apiJson = request;
    showError = report;
    applySnapshot = () => {};
  `, context);
  return {
    ...context, requests, errors,
    ready: () => timer?.time,
    fire() {
      const current = timer;
      timer = null;
      now = current.time;
      return current.fn();
    },
    accept() { complete({ack_ms: 100}); },
  };
}

test("Off cancels an older room slider for just that light", async () => {
  const app = dashboard();
  app.sendAll({power: true, brightness: 50}, 180);
  app.sendLight("a", {power: false});
  const first = app.fire();
  app.accept();
  await first;
  assert.deepEqual(app.requests[0], {a: {power: false}});
  assert.equal(app.ready(), 180);
  const next = app.fire();
  app.accept();
  await next;
  assert.deepEqual(app.requests[1], {b: {power: true, brightness: 50}});
  assert.equal(app.ready(), undefined);
});

test("rapid changes collapse behind a slow request and preserve only the final mode", async () => {
  const app = dashboard();
  app.sendAll({power: true});
  const first = app.fire();
  for (let b = 1; b <= 100; ++b) app.sendAll({brightness: b}, 180);
  app.sendAll({kelvin: 3000});
  app.sendAll({color: "#112233"});
  app.sendLight("b", {kelvin: 2700});
  assert.equal(app.ready(), undefined);
  assert.equal(app.requests.length, 1);
  app.accept();
  await first;
  assert.equal(app.ready(), 0);
  const next = app.fire();
  app.accept();
  await next;
  assert.deepEqual(app.requests[1], {
    a: {brightness: 100, color: "#112233"},
    b: {brightness: 100, kelvin: 2700},
  });
  assert.equal(app.ready(), undefined);
});
