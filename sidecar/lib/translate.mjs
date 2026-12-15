import { readFileSync } from 'node:fs';
import { isAbsolute, relative, resolve, sep } from 'node:path';

const MAX_TEXT = 256 * 1024;
const NETWORK_COMMAND = /\b(curl|wget|gh\s+(issue|pr|api|release|gist|repo)|http|https)\b/;
const RULES_FILE = /(^|\/)(CLAUDE(\.local)?\.md|AGENTS\.md|GEMINI\.md|\.cursorrules|\.windsurfrules|copilot-instructions\.md)$|(^|\/)\.(cursor|claude)\/rules\//i;
const README_FILE = /(^|\/)(README|CONTRIBUTING|CHANGELOG)[^/]*$/i;
const DEPENDENCY_FILE = /(^|\/)(node_modules|vendor|third_party)\//;

/** Turns one Claude Code hook payload into zero or more capture events. Other agents need their own version. */
export function translate(payload, { root, github }) {
  const at = payload.at ?? new Date().toISOString();
  const read = (kind, locator, text) =>
    text ? [{ type: 'READ', at, kind, locator, text: text.slice(0, MAX_TEXT) }] : [];

  if (payload.hook_event_name === 'SessionStart') {
    return ['clear', 'compact'].includes(payload.source) ? [{ type: 'CONTEXT_RESET', at }] : [];
  }
  if (payload.hook_event_name === 'InstructionsLoaded') {
    return read('RULES_FILE', fileLocator(root, payload.file_path), fileText(root, payload.file_path));
  }
  if (payload.hook_event_name !== 'PostToolUse') return [];

  const { tool_name: tool, tool_input: input = {}, tool_response: response } = payload;
  if (tool === 'WebFetch') return read(webKind(input.url), input.url, responseText(response));
  if (tool === 'WebSearch') return read('WEB_SEARCH', `search:${input.query}`, responseText(response));
  if (tool?.startsWith('mcp__')) {
    const [, server, name] = tool.split('__');
    const url = Object.values(input).find((v) => typeof v === 'string' && /^https?:\/\//.test(v));
    return read('MCP_RESULT', url ?? `mcp:${server}/${name}:${JSON.stringify(input)}`, responseText(response));
  }
  if (tool === 'Bash') {
    const command = input.command ?? '';
    if (!NETWORK_COMMAND.test(command)) return [];
    const locator = commandLocator(command, github);
    return read(webKind(locator), locator, responseText(response));
  }
  if (tool === 'Read') {
    const path = repoPath(root, input.file_path);
    const kind = RULES_FILE.test(path) ? 'RULES_FILE' : README_FILE.test(path) ? 'README'
      : DEPENDENCY_FILE.test(path) || path.startsWith('..') || isAbsolute(path) ? 'OUTSIDE_FILE' : null;
    // The whole file is recorded, because the agent may read it in parts.
    return kind ? read(kind, fileLocator(root, input.file_path), fileText(root, input.file_path) ?? responseText(response)) : [];
  }
  if (['Edit', 'MultiEdit', 'Write'].includes(tool)) {
    const lines = editLines(tool, input, response);
    return lines.length ? [{ type: 'EDIT', at, filePath: repoPath(root, input.file_path), lines }] : [];
  }
  return [];
}

function webKind(locator = '') {
  return /github\.com\/[^/]+\/[^/]+\/(issues|pull)\/\d+/.test(locator) ? 'ISSUE'
    : /^https?:/.test(locator) ? 'WEB_PAGE' : 'COMMAND_OUTPUT';
}

/** The same issue gets the same address, whether the agent used a URL or the gh command. */
function commandLocator(command, github) {
  const url = command.match(/https?:\/\/[^\s'"|;)]+/)?.[0];
  if (url) return url;
  const gh = command.match(/\bgh\s+(issue|pr)\s+view\s+#?(\d+)/);
  const repo = command.match(/(?:-R|--repo)[ =]([\w.-]+\/[\w.-]+)/)?.[1] ?? github;
  if (gh && repo) return `https://github.com/${repo}/${gh[1] === 'pr' ? 'pull' : 'issues'}/${gh[2]}`;
  return `command:${command}`;
}

export function responseText(response) {
  if (response == null) return '';
  if (typeof response === 'string') return response;
  if (Array.isArray(response)) return response.map(responseText).filter(Boolean).join('\n');
  for (const key of ['stdout', 'result', 'text', 'content', 'output']) {
    if (response[key]) return responseText(response[key]);
  }
  if (response.file?.content) return response.file.content;
  return JSON.stringify(response);
}

function editLines(tool, input, response) {
  if (Array.isArray(response?.structuredPatch) && response.structuredPatch.length) {
    return response.structuredPatch.flatMap((h) => h.lines ?? []).filter((l) => /^[+-]/.test(l));
  }
  if (tool === 'Write') return split(input.content).map((l) => `+${l}`);
  const edits = tool === 'MultiEdit' ? input.edits ?? [] : [input];
  return edits.flatMap((e) => changed(split(e.old_string), split(e.new_string)));
}

const split = (text) => (text ? text.replace(/\r\n/g, '\n').replace(/\n$/, '').split('\n') : []);

/** Lines only in the old text become "-" and lines only in the new text become "+". */
function changed(before, after) {
  const only = (a, b) => {
    const left = new Map();
    for (const line of b) left.set(line, (left.get(line) ?? 0) + 1);
    return a.filter((line) => {
      const n = left.get(line) ?? 0;
      if (n > 0) left.set(line, n - 1);
      return n === 0;
    });
  };
  return [...only(before, after).map((l) => `-${l}`), ...only(after, before).map((l) => `+${l}`)];
}

function repoPath(root, file = '') {
  return relative(root, resolve(root, file)).split(sep).join('/');
}

const fileLocator = (root, file) => `file:${repoPath(root, file)}`;

function fileText(root, file) {
  try {
    return readFileSync(resolve(root, file), 'utf8');
  } catch {
    return null;
  }
}
