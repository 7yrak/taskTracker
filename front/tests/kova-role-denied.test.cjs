const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const ts = require('typescript');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '../src/app/core/kova-auth.ts'), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022, experimentalDecorators: true },
});
const noop = () => undefined;
const exportsForTest = {};
vm.runInNewContext(outputText, {
  exports: exportsForTest,
  require: () => new Proxy({}, { get: (_t, name) => (name === 'Injectable' ? () => (target) => target : noop) }),
  URL,
});
const { endsKovaSession } = exportsForTest;

test('un rechazo por rol no saca a la persona de TaskTracker', () => {
  assert.equal(endsKovaSession(403, 'role'), false);
});

test('sesión vencida o acceso revocado sí la cierran', () => {
  assert.equal(endsKovaSession(401, null), true);
  assert.equal(endsKovaSession(401, 'role'), true);
  assert.equal(endsKovaSession(403, null), true);
  assert.equal(endsKovaSession(403, 'otro'), true);
});

test('otros errores no tocan la sesión', () => {
  for (const status of [400, 404, 409, 500, 503]) assert.equal(endsKovaSession(status, null), false, String(status));
});
