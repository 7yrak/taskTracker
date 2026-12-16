const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const ts = require('typescript');
const vm = require('node:vm');

const source = fs.readFileSync(path.join(__dirname, '../src/app/core/theme-tokens.ts'), 'utf8');
const { outputText } = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } });
const t = {};
vm.runInNewContext(outputText, { exports: t, Math, Object, Array, JSON, parseInt, String, Number });

test('contrast follows WCAG: black on white is 21:1 and identical colors 1:1', () => {
  assert.equal(Math.round(t.contrast('#000000', '#FFFFFF')), 21);
  assert.equal(t.contrast('#336699', '#336699'), 1);
});

test('inkOn picks the readable text color for light and dark backgrounds', () => {
  assert.equal(t.inkOn('#FFFFFF'), '#101010');
  assert.equal(t.inkOn('#0B1F2A'), '#FFFFFF');
  assert.ok(t.contrast(t.inkOn('#FFC400'), '#FFC400') >= 4.5);
});

test('every token derives text that meets AA for ANY chosen color, in light and dark', () => {
  const samples = ['#FFFFFF', '#000000', '#FFFF00', '#00FFFF', '#7F7F7F', '#215B7A', '#DC2626', '#FFC400', '#101010'];
  for (const dark of [false, true]) {
    for (const token of t.TOKENS) {
      for (const color of samples) {
        const { checks } = t.derive(token.id, color, dark);
        for (const check of checks) {
          // Todos los textos se corrigen solos; solo el resalte puede avisar que es poco visible.
          if (token.id === 'signal' || token.id === 'nonworking') continue;
          assert.ok(check.ok, `${token.id} ${color} ${dark ? 'dark' : 'light'}: ${check.label} ${check.ratio}`);
        }
      }
    }
  }
});

test('accent derives the variables the app already uses, with readable text on buttons', () => {
  const { vars } = t.derive('accent', '#0A5F3C', false);
  for (const name of ['--accent', '--accent-bright', '--accent-strong', '--accent-text', '--accent-dim', '--on-accent'])
    assert.match(vars[name], /^#[0-9A-F]{6}$|^rgb\(/, name);
  assert.ok(t.contrast(vars['--on-accent'], vars['--accent']) >= 4.5);
});

test('a too-light accent is darkened for text but keeps the chosen button color', () => {
  const { vars, checks } = t.derive('accent', '#FFEE99', false);
  assert.equal(vars['--accent'], '#FFEE99');
  assert.ok(t.contrast(vars['--accent-text'], '#FFFFFF') >= 4.5);
  assert.ok(checks.some(c => c.note));
});

test('header derives its own foreground and does not touch other variables', () => {
  const { vars } = t.derive('header', '#17344A', false);
  assert.deepEqual(Object.keys(vars).sort(), ['--header-bg', '--header-border', '--header-fg', '--header-fg-strong', '--header-hover', '--header-label']);
  assert.equal(vars['--header-fg'], '#FFFFFF');
});

test('palette tokens derive base, soft, border and text; legend tokens derive their own variables', () => {
  assert.deepEqual(Object.keys(t.derive('red', '#CC0000', false).vars).sort(), ['--red', '--red-border', '--red-soft', '--red-text']);
  assert.ok(t.derive('holiday', '#2563EB', true).vars['--legend-holiday-bg']);
  assert.equal(t.derive('nonworking', '#AABBCC', false).vars['--legend-nonworking'], '#AABBCC');
  assert.ok(t.contrast(t.derive('overload', '#FFEEEE', false).vars['--legend-overload'], '#FFFFFF') >= 3);
});

test('cssVars is empty without customizations and ignores unknown ids and invalid values', () => {
  assert.deepEqual(Object.keys(t.cssVars({}, false)), []);
  assert.deepEqual(Object.keys(t.cssVars({ nope: '#112233', accent: 'red', red: '#12345' }, false)), []);
  assert.ok(Object.keys(t.cssVars({ red: '#cc0000' }, true)).includes('--red-soft'));
});

test('clean keeps only known tokens with valid hex and normalizes case', () => {
  assert.deepEqual(JSON.parse(JSON.stringify(t.clean({ accent: '#0a5f3c', x: '#111111', red: 'rojo', blue: null }))), { accent: '#0A5F3C' });
  assert.deepEqual(JSON.parse(JSON.stringify(t.clean('x'))), {});
});

test('front token ids match the backend whitelist', () => {
  const java = fs.readFileSync(path.join(__dirname, '../../back/src/main/java/com/tasktracker/config/ThemeController.java'), 'utf8');
  const block = java.slice(java.indexOf('Set.of('), java.indexOf(');', java.indexOf('Set.of(')));
  const backend = [...block.matchAll(/"([a-z]+)"/g)].map(m => m[1]).sort();
  assert.deepEqual([...t.TOKENS.map(x => x.id)].sort(), backend);
});
