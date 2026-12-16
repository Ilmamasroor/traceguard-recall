# AI tools and open-source software used

ActTrident AI Hackathon 2026 allows AI tools and open-source software if their use is disclosed. This is our disclosure.

## AI tools

| Tool | Used for | Checked how |
| --- | --- | --- |
| Claude (Anthropic) | Early idea and prior-art research | TEAM: say how you checked it |
| Claude (Anthropic) | Drafting the architecture document, build plan and README | TEAM: say how you checked it |
| Claude (Anthropic) | Writing the first version of the code in every folder, the tests, the demo sessions and the evaluation script | Automated tests and the results in `docs/results.md`. TEAM: add your own review |
| Claude Code (Anthropic) | Setting up the laptop tools, creating the repository, running the first Docker build, demo and tests, adding the live version files, and updating the README and `render.yaml` | We checked the demo output and test results |

TEAM: add any AI tool used for the Round 1 proposal or the video, then delete every line or note that starts with TEAM.

## What the team did

Ilma chose the project and the Java, Spring Boot and React stack. She ran the build, demo and evaluation on her laptop,
and deployed the site on Render and Vercel.

TEAM: Muneeba writes two or three true sentences here: what you decided, built, fixed, tested and measured.

## AI inside the product

- The product protects AI coding agents. Claude Code is the one agent it supports.
- An AI model can add a risk label to captured text. It is optional and off by default; built-in rules make the label instead.
- The label is only displayed. Fixed OPA rules, hashes and signature checks make every decision.
- When the model is on, captured text is sent to the chosen provider.

## Open-source software

| Software | Used for | Licence |
| --- | --- | --- |
| Spring Boot 3.5.15 | Server framework | Apache-2.0 |
| Spring AI 1.1.8 | Optional AI risk label | Apache-2.0 |
| Jackson | JSON | Apache-2.0 |
| PostgreSQL 16 | Database | PostgreSQL Licence |
| PostgreSQL JDBC Driver | Database access | BSD-2-Clause |
| JUnit 5 | Java tests | EPL-2.0 |
| Open Policy Agent 1.4.2 | Merge gate | Apache-2.0 |
| React 19.3.1 | Dashboard | MIT |
| Vite 8.4.4 and its React plugin 6.3.1 | Dashboard build | MIT |
| TypeScript 7.0.2 | Dashboard | Apache-2.0 |
| nginx | Serves the dashboard | BSD-2-Clause |
| Regorus | Ran the policy in the first test run only | MIT |

Java, Node.js, Docker and Git are used as tools. Signing and hashing use the functions built into Java and Node.js.
The Merkle tree follows the published RFC 6962 design.

## Data

The issues, sessions and packages in the demo and the evaluation are made up. No real malicious code and no personal
data are included.
