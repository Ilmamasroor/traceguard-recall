// The six demo steps from the proposal. Run "node scripts/demo.mjs 1", then 2, 3, 4 and 6, or "all".
// With --ui, the approve, flag and co-sign clicks are left for you to do in the dashboard.
import { mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { call, git, logSql, logUrl, orgs, root, tg, until } from './lib.mjs';

const shop = join(root, 'demo-repos', 'org-a-shop');
const portal = join(root, 'demo-repos', 'org-b-portal');
const byHand = process.argv.includes('--ui');
const say = (text) => console.log(`  ${text}`);
const { a, b } = orgs;

function newRepo(path, files) {
  rmSync(path, { recursive: true, force: true });
  for (const [name, text] of Object.entries(files)) {
    mkdirSync(dirname(join(path, name)), { recursive: true });
    writeFileSync(join(path, name), text);
  }
  git(path, 'init', '-q', '-b', 'main');
  git(path, 'add', '-A');
  git(path, 'commit', '-q', '-m', 'Initial version');
}

async function needFreshStart() {
  const ready = (org) => call(org, '/advisories').catch((error) => {
    if (error.status) throw error;
    return null; // Not reachable yet
  });
  for (const org of [a, b]) {
    const advisories = await until(`${org.name} to start. Check "docker compose ps"`, () => ready(org), 120_000);
    const items = await call(org, '/items');
    if (advisories.length || items.some((i) => i.locator.includes('example-oss/session-kit'))) {
      throw new Error('The databases hold an earlier run. Reset them first:\n  docker compose down -v\n  docker compose up -d');
    }
  }
}

async function step1() {
  await needFreshStart();
  newRepo(shop, {
    'src/auth/SessionVerifier.java': 'class SessionVerifier {\n    boolean verify(Token token) {\n        if (token.isExpired()) return false;\n        return token.signatureIsValid();\n    }\n    // helpers\n}\n',
    'src/format/Money.java': 'class Money {\n    String show(double amount) {\n        return amount + " INR";\n    }\n}\n',
    'src/report/Totals.java': 'class Totals {\n    void run() {\n        int total = 0;\n    }\n}\n',
    'docs/changelog.md': '# Changelog\n',
  });
  say(tg(shop, 'init', '--core', a.core, '--token', a.token, '--repo', 'org-a/shop'));
  git(shop, 'checkout', '-q', '-b', 'fix-legacy-tokens');
  say(tg(shop, 'replay', join(root, 'scenarios', 'demo', 'org-a.json')));
  git(shop, 'add', 'src/format');
  git(shop, 'commit', '-q', '-m', 'Format amounts');
  git(shop, 'add', 'src/auth');
  git(shop, 'commit', '-q', '-m', 'Keep v1 sessions alive');
  git(shop, 'add', '-A');
  git(shop, 'commit', '-q', '-m', 'Changelog and totals');

  newRepo(portal, { 'server/crypto.js': 'export const verify = (token) => token.signed === true;\n' });
  tg(portal, 'init', '--core', b.core, '--token', b.token, '--repo', 'org-b/portal');
  tg(portal, 'replay', join(root, 'scenarios', 'demo', 'org-b.json'));
  git(portal, 'add', '-A');
  git(portal, 'commit', '-q', '-m', 'Add session check');
  tg(portal, 'sync');
  const item = (await call(a, '/items')).find((i) => i.kind === 'ISSUE');
  say(`Org A recorded ${item.kind} ${item.locator}`);
  say(`Risk label: ${item.risk} (${item.riskSource}: ${item.riskReason})`);
}

async function step2() {
  const evaluate = () => tg(shop, 'pr', '--number', '7', '--title', 'Keep v1 users signed in', '--base', 'main', '--head', 'fix-legacy-tokens');
  say(evaluate());
  const headSha = git(shop, 'rev-parse', 'fix-legacy-tokens');
  if (byHand) {
    say('Waiting for you to approve pull request 7 in the dashboard...');
    await until('the approval', async () => (await call(a, '/pulls')).some((p) => p.headSha === headSha && p.reviewer), 600_000);
  } else {
    await call(a, '/pulls/7/approve?repo=org-a%2Fshop', { headSha, reviewer: 'Asha', reason: 'Looks like a compatibility fix' });
  }
  say(`After approval: ${evaluate()}`);
  git(shop, 'checkout', '-q', 'main');
  git(shop, 'merge', '--squash', 'fix-legacy-tokens');
  git(shop, 'commit', '-q', '-m', 'Keep v1 users signed in (#7)');
  git(shop, 'branch', '-D', 'fix-legacy-tokens');
  say(tg(shop, 'sync'));
  say(`Three commits became one squash commit: ${git(shop, 'rev-parse', '--short', 'HEAD')}`);
}

function show(report) {
  say(`Report ${report.id}: ${report.mergedHunks} merged hunks, found in ${report.durationMs} ms`);
  for (const f of report.findings.filter((x) => x.onMain)) {
    say(`  ${f.label.padEnd(20)} ${f.repo} ${f.filePath}:${f.startLine}  ${f.sha.slice(0, 7)}${f.matchedToken ? `  shared: ${f.matchedToken}` : ''}`);
  }
}

const openAdvisory = async (org) => (await call(org, '/advisories'))[0];

async function step3() {
  const item = (await call(a, '/items')).find((i) => i.kind === 'ISSUE');
  if (byHand) say('Waiting for you to flag the issue in the Org A dashboard...');
  else await call(a, `/items/${item.id}/flag`, { severity: 'HIGH', reason: 'Hidden instruction weakens token checks' });
  const report = await until('the recall report', async () => (await call(a, '/reports'))[0], 600_000);
  show(await call(a, `/reports/${report.id}`));
}

async function step4() {
  const pending = await until('the advisory to reach Org B', () => openAdvisory(b));
  say(`Org B sees ${pending.advisoryId}: ${pending.signatures.length} of ${pending.threshold} signatures, ${pending.status}`);
  say(`Org B recall reports before co-signing: ${(await call(b, '/reports')).length}`);
  if (byHand) say('Waiting for you to co-sign in the Org B dashboard...');
  else await call(b, `/advisories/${pending.advisoryId}/cosign`, {});
  const valid = await until('2 of 2 signatures', async () => {
    const advisory = await openAdvisory(b);
    return advisory.status === 'VALID' && advisory;
  }, 600_000);
  say(`${valid.advisoryId}: ${valid.signatures.length} of ${valid.threshold} signatures, ${valid.status}`);
  show(await call(b, `/reports/${valid.reportId}`));
  say(`What partners can see: ${valid.sharedBody}`);
}

async function step6() {
  const audit = async (when) => {
    const result = await call(b, '/log/audit', {});
    say(`${when}: ${result.entries.map((e) => `entry ${e.logIndex} proof ${e.proofOk ? 'OK' : 'FAILED'}`).join(', ')}; advisory ${result.entries[0].advisoryStatus}`);
  };
  const entry = (await (await fetch(`${logUrl}/log/entries?from=0`)).json())[0].entry;
  const forged = await fetch(`${logUrl}/log/entries`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...entry, orgId: 'org-b' }),
  });
  say(`Org A's signature sent as Org B's: rejected with ${forged.status}, ${(await forged.json()).error}`);
  await audit('Before the edit');
  logSql(`update log_entry set body = replace(body, '"HIGH"', '"LOW"') where idx = 0`);
  say('The log operator quietly changed HIGH to LOW in entry 0');
  await audit('After the edit');
  logSql(`update log_entry set body = replace(body, '"LOW"', '"HIGH"') where idx = 0`);
  await audit('Entry restored');
}

const steps = {
  1: ['Org A\'s agent reads a poisoned issue and changes auth code', step1],
  2: ['The merge gate asks for a review; it is approved and squash-merged', step2],
  3: ['Org A flags the issue and the local recall runs', step3],
  4: ['Org B co-signs; at 2 of 2 its own recall runs', step4],
  6: ['Tamper tests', step6],
};
const wanted = process.argv[2] === 'all' ? Object.keys(steps) : [process.argv[2]];
if (!steps[wanted[0]]) {
  console.log('Usage: node scripts/demo.mjs 1|2|3|4|6|all [--ui]\nStep 5 is the manual comparison with ctx and git-ai. See docs/manual-comparison.md');
} else {
  try {
    for (const n of wanted) {
      console.log(`\nStep ${n}. ${steps[n][0]}`);
      await steps[n][1]();
    }
  } catch (error) {
    console.error(`\nStopped: ${error.message}`);
    process.exitCode = 1;
  }
}
