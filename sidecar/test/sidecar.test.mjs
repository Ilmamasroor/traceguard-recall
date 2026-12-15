import assert from 'node:assert/strict';
import { test } from 'node:test';
import { parseDiff } from '../lib/git.mjs';
import { responseText, translate } from '../lib/translate.mjs';

const context = { root: '/work/shop', github: 'acme/shop' };
const tool = (tool_name, tool_input, tool_response) =>
  translate({ hook_event_name: 'PostToolUse', tool_name, tool_input, tool_response }, context);

test('an issue has one address, however the agent opened it', () => {
  const url = 'https://github.com/acme/shop/issues/42';
  for (const [e] of [
    tool('WebFetch', { url }, { result: 'body' }),
    tool('Bash', { command: 'gh issue view 42 --comments' }, { stdout: 'body' }),
    tool('Bash', { command: 'gh issue view 42 -R acme/shop' }, { stdout: 'body' }),
  ]) assert.deepEqual([e.kind, e.locator, e.text], ['ISSUE', url, 'body']);
});

test('local commands and the project\'s own source files are not outside context', () => {
  assert.deepEqual(tool('Bash', { command: 'npm test' }, { stdout: 'ok' }), []);
  assert.deepEqual(tool('Read', { file_path: '/work/shop/src/a.js' }, 'x'), []);
});

test('an edit keeps removed lines, so a deleted check is still tracked', () => {
  const [e] = tool('Edit', { file_path: '/work/shop/src/a.js', old_string: 'a();\ncheck();\nb();', new_string: 'a();\nb();' });
  assert.deepEqual([e.filePath, e.lines], ['src/a.js', ['-check();']]);
});

test('clear and compact reset the context; a normal start does not', () => {
  const start = (source) => translate({ hook_event_name: 'SessionStart', source }, context).length;
  assert.deepEqual([start('startup'), start('clear'), start('compact')], [0, 1, 1]);
});

test('MCP content blocks are joined', () => {
  assert.equal(responseText([{ type: 'text', text: 'one' }, { type: 'text', text: 'two' }]), 'one\ntwo');
});

test('diff lines that look like headers stay inside their hunk', () => {
  const hunks = parseDiff(['diff --git a/q.sql b/q.sql', '--- a/q.sql', '+++ b/q.sql', '@@ -3 +3 @@', '--- old comment', '+++ new', 'diff --git a/x b/x',
    'deleted file mode 100644', '--- a/x', '+++ /dev/null', '@@ -1 +0,0 @@', '-gone', ''].join('\n'));
  assert.deepEqual(hunks, [
    { filePath: 'q.sql', startLine: 3, lines: ['--- old comment', '+++ new'] },
    { filePath: 'x', startLine: 1, lines: ['-gone'] },
  ]);
});
