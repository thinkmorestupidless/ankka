// Holds the page to the rules module's name. `topology.js` is loaded by the page as `AnkkaTopology`,
// and `app.js` keeps its own state in a variable called `topology`. A rule called through the state
// object throws on the page, and the page's handlers turn that into an empty list or "This trace is
// no longer available", so nothing but a test says so. `node --test cli/src/test/js`.
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const rules = require('../../main/resources/console/topology.js');
const app = fs.readFileSync(path.join(__dirname, '../../main/resources/console/app.js'), 'utf8');

test('app.js calls no rule through its own topology state', () => {
  const wrong = Object.keys(rules).filter((rule) => new RegExp(`\\btopology\\.${rule}\\b`).test(app));
  assert.deepEqual(wrong, [], `called as topology.<rule>, which is the page's state: ${wrong.join(', ')}`);
});

test('every rule app.js calls on AnkkaTopology exists', () => {
  const called = [...new Set([...app.matchAll(/\bAnkkaTopology\.(\w+)/g)].map((match) => match[1]))];
  assert.ok(called.includes('spanWho'), 'a trace names each span through AnkkaTopology.spanWho');
  assert.ok(called.includes('mcpEndpoints'), 'the routes list MCP endpoints through AnkkaTopology.mcpEndpoints');
  const missing = called.filter((rule) => typeof rules[rule] !== 'function');
  assert.deepEqual(missing, [], `not exported by topology.js: ${missing.join(', ')}`);
});
