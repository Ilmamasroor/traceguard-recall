import { createHash, createPrivateKey, generateKeyPairSync, sign } from 'node:crypto';
import { existsSync, mkdirSync, readFileSync, renameSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { git } from './git.mjs';

const sleep = (ms) => new Promise((done) => setTimeout(done, ms));

/** Sidecar state lives inside .git, so it can never be committed. */
export class Client {
  constructor(root) {
    this.root = root;
    this.dir = join(resolve(root, git(root, ['rev-parse', '--git-common-dir']).trim()), 'traceguard');
    this.configFile = join(this.dir, 'config.json');
  }

  get installed() { return existsSync(this.configFile); }
  get config() { return (this.cached ??= JSON.parse(readFileSync(this.configFile, 'utf8'))); }

  async install({ core, token, repo, knownShas }) {
    mkdirSync(this.dir, { recursive: true });
    const { publicKey, privateKey } = generateKeyPairSync('ed25519');
    const spki = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
    const answer = await request(`${core}/api/v1/repos`, { name: repo, publicKey: spki }, { Authorization: `Bearer ${token}` });
    writeFileSync(join(this.dir, 'key.pem'), privateKey.export({ type: 'pkcs8', format: 'pem' }), { mode: 0o600 });
    this.save('config.json', { core, repo });
    this.save('known.json', knownShas);
    return answer;
  }

  save(name, value) {
    const file = join(this.dir, name);
    writeFileSync(`${file}.tmp`, JSON.stringify(value), { mode: 0o600 });
    renameSync(`${file}.tmp`, file);
  }

  load(name, fallback) {
    const file = join(this.dir, name);
    return existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : fallback;
  }

  /** Signs the exact payload string that is sent. */
  async send(path, payload) {
    const text = typeof payload === 'string' ? payload : JSON.stringify(payload);
    const key = createPrivateKey(readFileSync(join(this.dir, 'key.pem')));
    const signature = sign(null, Buffer.from(`traceguard-capture-v1\n${text}`), key).toString('base64');
    return request(`${this.config.core}/api/v1${path}`, { repo: this.config.repo, payload: text, signature });
  }

  /** Saves events first, then sends. If Core is down they wait on disk for the next call. */
  async capture(sessionId, agent, events) {
    if (events.length) {
      await this.locked(sessionId, () => {
        const state = this.session(sessionId, agent);
        for (const event of events) state.queue.push({ seq: ++state.seq, ...event });
        this.save(sessionFile(sessionId), state);
      });
    }
    await this.locked(sessionId, () => this.flushSession(sessionId, agent));
  }

  async flushSession(sessionId, agent) {
    const state = this.session(sessionId, agent);
    while (state.pending || state.queue.length) {
      if (!state.pending) {
        // The same bytes are sent again after a failure, so Core can recognise a repeat.
        const events = state.queue.splice(0, 50);
        state.pending = JSON.stringify({ sessionId, agent: state.agent, prevHash: state.prevHash, events });
        this.save(sessionFile(sessionId), state);
      }
      await this.send('/batches', state.pending);
      state.prevHash = `sha256:${createHash('sha256').update(state.pending).digest('hex')}`;
      state.pending = null;
      this.save(sessionFile(sessionId), state);
    }
  }

  session(id, agent) {
    return this.load(sessionFile(id), { agent, seq: 0, prevHash: 'genesis', queue: [], pending: null });
  }

  /** Hooks can run at the same time, so each session's state has one writer. */
  async locked(sessionId, work) {
    const lock = join(this.dir, `${sessionFile(sessionId)}.lock`);
    for (let i = 0; ; i++) {
      try {
        mkdirSync(lock);
        break;
      } catch (error) {
        if (error.code !== 'EEXIST') throw error;
        if (Date.now() - (statSync(lock, { throwIfNoEntry: false })?.mtimeMs ?? Date.now()) > 30_000) rmSync(lock, { recursive: true, force: true });
        if (i > 200) throw new Error('Another hook is holding the session lock');
        await sleep(25 + Math.random() * 25);
      }
    }
    try {
      return await work();
    } finally {
      rmSync(lock, { recursive: true, force: true });
    }
  }
}

const sessionFile = (id) => `session-${createHash('sha256').update(id).digest('hex').slice(0, 24)}.json`;

export async function request(url, body, headers = {}) {
  const response = await fetch(url, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { 'Content-Type': 'application/json', ...headers },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(Number(process.env.TG_TIMEOUT_MS ?? 15_000)),
  });
  const text = await response.text();
  let answer = {};
  try { answer = text ? JSON.parse(text) : {}; } catch { /* not JSON */ }
  if (!response.ok) throw Object.assign(new Error(answer.error ?? `HTTP ${response.status}`), { status: response.status });
  return answer;
}
