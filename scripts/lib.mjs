import { execFileSync, spawnSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

export const root = join(fileURLToPath(import.meta.url), '..', '..');

const env = Object.fromEntries(readFileSync(join(root, '.env'), 'utf8').split('\n')
  .filter((l) => l.includes('=') && !l.startsWith('#')).map((l) => [l.slice(0, l.indexOf('=')), l.slice(l.indexOf('=') + 1).trim()]));

export const orgs = {
  a: { name: 'org-a', core: process.env.CORE_A ?? 'http://localhost:8081', token: env.ADMIN_TOKEN_A },
  b: { name: 'org-b', core: process.env.CORE_B ?? 'http://localhost:8082', token: env.ADMIN_TOKEN_B },
};
export const logUrl = process.env.LOG_URL ?? 'http://localhost:8090';

export async function call(org, path, body) {
  const response = await fetch(`${org.core}/api/v1${path}`, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${org.token}` },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const answer = await response.json();
  if (!response.ok) throw Object.assign(new Error(answer.error ?? `HTTP ${response.status}`), { status: response.status });
  return answer;
}

export function git(cwd, ...args) {
  return execFileSync('git', ['-c', 'user.name=Demo Dev', '-c', 'user.email=demo@example.test', '-c', 'commit.gpgsign=false',
    '-c', 'core.autocrlf=false', '-c', 'core.hooksPath=/dev/null', ...args], { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
}

/** Runs the sidecar exactly as a developer would. */
export function tg(cwd, ...args) {
  const run = spawnSync(process.execPath, [join(root, 'sidecar', 'tg.mjs'), ...args], { cwd, encoding: 'utf8' });
  if (run.status === 2 || run.status === null) throw new Error(run.stderr || 'The sidecar failed');
  return run.stdout.trim();
}

/** WAIT_FACTOR gives a very small server more time. */
export async function until(what, check, ms = 20_000) {
  const end = Date.now() + ms * Number(process.env.WAIT_FACTOR ?? 1);
  for (;;) {
    const value = await check();
    if (value) return value;
    if (Date.now() > end) throw new Error(`Timed out waiting for ${what}`);
    await new Promise((done) => setTimeout(done, 300));
  }
}

/** Runs SQL against the log's database, to play the part of a dishonest log operator. */
export function logSql(sql) {
  const command = process.env.LOG_PSQL ? process.env.LOG_PSQL.split(' ')
    : ['docker', 'compose', 'exec', '-T', 'db', 'psql', '-U', 'tg', '-d', 'tg_tlog'];
  return execFileSync(command[0], [...command.slice(1), '-v', 'ON_ERROR_STOP=1', '-tAc', sql], { cwd: root, encoding: 'utf8' }).trim();
}
