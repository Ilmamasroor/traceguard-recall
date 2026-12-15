// Creates the demo keys and tokens. It never overwrites existing ones.
import { generateKeyPairSync, randomBytes } from 'node:crypto';
import { existsSync, mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(fileURLToPath(import.meta.url), '..', '..');
const keys = join(root, 'keys');
if (existsSync(keys) || existsSync(join(root, '.env'))) {
  console.log('keys/ or .env already exists. Delete both to start again.');
  process.exit(0);
}
mkdirSync(join(keys, 'orgs'), { recursive: true });
mkdirSync(join(keys, 'private'), { recursive: true });
for (const name of ['org-a', 'org-b', 'log']) {
  const { publicKey, privateKey } = generateKeyPairSync('ed25519');
  writeFileSync(join(keys, name === 'log' ? '.' : 'orgs', `${name}.pub`), publicKey.export({ type: 'spki', format: 'der' }).toString('base64'));
  writeFileSync(join(keys, 'private', `${name}.key`), privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64'));
}
const token = () => randomBytes(24).toString('hex');
writeFileSync(join(root, '.env'), `ADMIN_TOKEN_A=${token()}
ADMIN_TOKEN_B=${token()}
DB_PASSWORD=${token()}
# Optional. Without these, the risk label comes from built-in rules and GitHub is not updated.
AI_PROVIDER=none
OPENAI_API_KEY=
AI_MODEL=gpt-4o-mini
GITHUB_TOKEN=
`, { mode: 0o600 });
console.log('Created keys/ and .env');
