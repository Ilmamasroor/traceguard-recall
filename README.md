# TraceGuard Recall

A product recall for poisoned AI coding-agent context.

When text that a coding agent read is later proven malicious, TraceGuard Recall lists the merged code it may
have influenced. It does this first in your own organisation, then across partners, without sharing source code.

## Links

- Live demo: https://traceguard-recall.vercel.app
- Demo video: coming soon
- Architecture: [docs/architecture.pdf](docs/architecture.pdf)
- Test results: [docs/results.md](docs/results.md)

Anyone can view the live demo. Making changes needs the judge login. If the demo was asleep, it may take about
5 minutes to load.

![A recall report that lists four merged hunks under three confidence labels](docs/images/recall-report.png)

## Run it

You need Docker, Git and Node.js 22.12 or newer.

```
node scripts/keys.mjs
docker compose up --build -d
```

The first build downloads the Java libraries and takes several minutes. Then open http://localhost:5173.

## Run the demo

```
node scripts/demo.mjs all
```

Run one step at a time with `node scripts/demo.mjs 1`, then 2, 3, 4 and 6. Add `--ui` to make the approve, flag
and co-sign clicks yourself in the dashboard.

| Step | What happens |
| --- | --- |
| 1 | Organisation A's agent reads an issue with a hidden instruction, then changes authentication code |
| 2 | The merge gate asks for a review. It is approved anyway and squash-merged |
| 3 | Organisation A flags the issue, and the recall lists the affected hunks |
| 4 | Organisation B co-signs. At 2 of 2 signatures its own recall runs |
| 5 | The same lookup by hand. This comparison was planned but not done in this round: see [docs/manual-comparison.md](docs/manual-comparison.md) |
| 6 | A forged signature is rejected, and an edited log entry fails its proof |

The demo plays a recorded session through the same code that handles live Claude Code hooks. The issue is made up.

To start again with empty databases: `docker compose down -v`, then `docker compose up -d`.

## Capture a real Claude Code session

Inside any Git repository:

```
node /path/to/traceguard/sidecar/tg.mjs init --core http://localhost:8081 --token ADMIN_TOKEN_A --repo OWNER/NAME
```

Replace `ADMIN_TOKEN_A` with the value in `.env`. Start a new Claude Code session, let it read an issue or web page and
edit a file, then commit and run `tg.mjs sync`. To check a pull request, run
`tg.mjs pr --number 1 --title "My change" --base main`.

To show the gate result on GitHub, put a fine-grained token with "Commit statuses: read and write" in `.env` as
`GITHUB_TOKEN`, run `docker compose up -d`, and use the real `OWNER/NAME`.

## Use an AI model for the risk label

Set `AI_PROVIDER=openai` and `OPENAI_API_KEY` in `.env`, then run `docker compose up -d`. Captured text is then sent
to that provider. Without a key, built-in rules make the label, and the dashboard says so. The label never decides anything.

## Tests and results

```
cd server && mvn test
cd sidecar && npm test
docker compose run --rm opa test /policy
node scripts/evaluate.mjs
```

The last command runs 20 labelled injections, a 10,000-hunk benchmark and 12 negative tests, then writes
[docs/results.md](docs/results.md). It fills the databases with test data, so reset them before you record a demo.

## How it is built

| Folder | Contents |
| --- | --- |
| `server/` | Core and the transparency log: Java 25, Spring Boot, PostgreSQL |
| `sidecar/` | Claude Code hooks and Git reader: Node.js, no dependencies |
| `policy/` | The merge gate rules, in Rego for OPA |
| `web/` | The dashboard: React and TypeScript |
| `scripts/` | Keys, demo and evaluation |
| `scenarios/` | Recorded demo sessions |

In `server/`, the logic in `core`, `log` and `trust` is plain Java. Only the `spring` package depends on Spring.

## AI and open-source disclosure

AI tools wrote the first version of this code. [docs/ai-and-open-source.md](docs/ai-and-open-source.md) lists every AI tool
and open-source component, what each was used for, and what the team did.

## Limits

- Influence is an estimate. Reading a source before an edit does not prove that it caused the edit.
- A reworded payload at a new address is missed.
- Files that the agent changes through shell commands are not recorded as edits.
- Code merged before the sidecar was installed cannot be recalled.
- A summary of a web page can differ between sessions, so partners then match on its address instead of its text.
- This is a prototype. Locally, all services run on one computer and the keys are demo keys.
