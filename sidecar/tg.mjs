#!/usr/bin/env node
import { appendFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseArgs } from 'node:util';
import { Client } from './lib/client.mjs';
import { git, githubName, readCommit, repoRoot } from './lib/git.mjs';
import { translate } from './lib/translate.mjs';

const HELP = `TraceGuard sidecar. Run it inside a Git repository.

  tg init --core URL --token TOKEN [--repo OWNER/NAME]   Register this repository and add the Claude Code hooks
  tg replay FILE                                         Play a recorded session through the same code as the hooks
  tg sync [--main BRANCH]                                Send new commits on the main branch
  tg pr --number N --title TEXT [--base main] [--head HEAD]   Ask the merge gate about a pull request
  tg hook                                                Used by Claude Code; reads one hook payload from stdin`;

const self = fileURLToPath(import.meta.url);

async function init(root, options) {
  if (!options.core || !options.token) throw new Error('init needs --core and --token');
  const repo = options.repo ?? githubName(root);
  if (!repo) throw new Error('No GitHub remote found. Pass --repo OWNER/NAME');
  let knownShas = [];
  try { knownShas = git(root, ['rev-list', '--all']).split('\n').filter(Boolean); } catch { /* no commits yet */ }
  const client = new Client(root);
  if (client.installed) throw new Error('Already installed here');
  await client.install({ core: options.core.replace(/\/$/, ''), token: options.token, repo, knownShas });
  addHooks(root);
  console.log(`Registered ${repo}. Claude Code will be captured from its next session.`);
}

/** Local settings are used because the path to this file differs on each laptop. */
function addHooks(root) {
  const file = join(root, '.claude', 'settings.local.json');
  mkdirSync(dirname(file), { recursive: true });
  const settings = existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : {};
  const command = `node "${self.replaceAll('\\', '/')}" hook`;
  const entry = { hooks: [{ type: 'command', command, timeout: 20 }] };
  settings.hooks ??= {};
  for (const [event, matcher] of [
    ['PostToolUse', 'WebFetch|WebSearch|Bash|Read|Edit|MultiEdit|Write|mcp__.*'],
    ['SessionStart', 'clear|compact'],
    ['InstructionsLoaded', ''],
  ]) {
    settings.hooks[event] = [...(settings.hooks[event] ?? []).filter((e) => !JSON.stringify(e).includes('tg.mjs')), { matcher, ...entry }];
  }
  writeFileSync(file, `${JSON.stringify(settings, null, 2)}\n`);
  const exclude = join(new Client(root).dir, '..', 'info', 'exclude');
  mkdirSync(dirname(exclude), { recursive: true });
  appendFileSync(exclude, '\n.claude/settings.local.json\n');
}

/** A capture problem must never stop the developer's agent, so this always exits with 0. */
async function hook() {
  try {
    const payload = JSON.parse(readFileSync(0, 'utf8'));
    const root = repoRoot(payload.cwd ?? process.cwd());
    const client = new Client(root);
    if (!client.installed) return;
    await client.capture(payload.session_id, 'claude-code', translate(payload, { root, github: githubName(root) }));
  } catch (error) {
    console.error(`TraceGuard: ${error.message}. Events are kept and will be sent later.`);
  }
}

/** A recorded session holds real hook payloads. Edits are also applied to the files. */
async function replay(root, file) {
  const session = JSON.parse(readFileSync(file, 'utf8'));
  const client = new Client(root);
  const context = { root, github: githubName(root) };
  const events = [];
  for (const payload of session.payloads) {
    const { tool_name: tool, tool_input: input } = payload;
    if (payload.hook_event_name === 'PostToolUse' && ['Edit', 'Write'].includes(tool)) {
      const path = resolve(root, input.file_path);
      if (!path.startsWith(resolve(root))) throw new Error('A recorded session may only edit files in this repository');
      mkdirSync(dirname(path), { recursive: true });
      if (tool === 'Write') writeFileSync(path, input.content);
      else {
        const before = readFileSync(path, 'utf8');
        if (!before.includes(input.old_string)) throw new Error(`Text to replace is not in ${input.file_path}`);
        writeFileSync(path, before.replace(input.old_string, () => input.new_string));
      }
    }
    events.push(...translate(payload, context));
  }
  await client.capture(session.sessionId, session.agent ?? 'claude-code', events);
  console.log(`Replayed ${session.payloads.length} hook payloads: ${events.filter((e) => e.type === 'READ').length} reads, ${events.filter((e) => e.type === 'EDIT').length} edits`);
}

async function sendCommits(client, root, shas, mainShas) {
  const known = new Set(client.load('known.json', []));
  const fresh = shas.filter((sha) => !known.has(sha));
  for (let i = 0; i === 0 || i < fresh.length; i += 100) {
    const part = fresh.slice(i, i + 100);
    const last = i + 100 >= fresh.length;
    await client.send('/commits', { commits: part.map((sha) => readCommit(root, sha)), mainShas: last ? mainShas : undefined });
    part.forEach((sha) => known.add(sha));
    client.save('known.json', [...known]);
  }
  return fresh.length;
}

async function sync(root, { main = 'main' }) {
  const client = new Client(root);
  const shas = git(root, ['rev-list', '--first-parent', '--reverse', main]).split('\n').filter(Boolean);
  const count = await sendCommits(client, root, shas, shas);
  console.log(`Sent ${count} new commits from ${main}`);
}

async function pr(root, { number, title, base = 'main', head = 'HEAD' }) {
  if (!number || !title) throw new Error('pr needs --number and --title');
  const client = new Client(root);
  const headSha = git(root, ['rev-parse', head]).trim();
  const commitShas = git(root, ['rev-list', '--reverse', '--no-merges', `${base}..${headSha}`]).split('\n').filter(Boolean);
  const files = git(root, ['diff', '--name-only', `${base}...${headSha}`]).split('\n').filter(Boolean);
  await sendCommits(client, root, commitShas);
  const decision = await client.send('/pulls/evaluate', { number: Number(number), title, headSha, files, commitShas });
  console.log(`Merge gate: ${decision.state}${decision.reasons.length ? ` - ${decision.reasons.join('; ')}` : ''}`);
  process.exitCode = decision.state === 'success' ? 0 : 1;
}

const [command, ...rest] = process.argv.slice(2);
try {
  if (command === 'hook') await hook();
  else {
    const { values, positionals } = parseArgs({
      args: rest, allowPositionals: true,
      options: Object.fromEntries(['core', 'token', 'repo', 'main', 'number', 'title', 'base', 'head'].map((n) => [n, { type: 'string' }])),
    });
    const commands = { init, sync, pr, replay: (root) => replay(root, positionals[0]) };
    if (!commands[command]) console.log(HELP);
    else await commands[command](repoRoot(process.cwd()), values);
  }
} catch (error) {
  console.error(`Error: ${error.message}`);
  process.exitCode = 2;
}
