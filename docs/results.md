# Measured results

Written by `node scripts/evaluate.mjs` on 2026-12-15 13:51 UTC.
Machine: 2 CPU cores, 8 GB memory, Node.js v22.23.5.
Run on a cloud Linux machine with the test harness (no Spring Boot) and the Regorus policy engine instead of OPA.

| Metric | Target | Result |
| --- | --- | --- |
| Seeded poisoned hunks caught | 100% | 100% (20 of 20) |
| Links surviving rebase, squash or rename | All seeded cases | 100% (15 of 15) |
| Flag to recall report, 10,000 hunks | Under 60 s | 0.29 s |
| Edits made before the read and wrongly listed | 0 | 0 |
| Negative tests passed | All | 12 of 12 |

Linking 10,000 hunks when they were committed took 50.8 s in total.

## Over-recall

Share of listed hunks that were really the seeded change:

| Label | Precision |
| --- | --- |
| Possibly influenced | 100% (9 of 9) |
| In context | 33% (9 of 27) |
| Read | 50% (2 of 4) |

Each session holds one seeded change and one unrelated later edit. These numbers describe this synthetic
set only. They do not predict precision on real projects.

## Negative tests

- Passed: 1 of 2 signatures is not valid, and starts no partner recall
- Passed: The same organisation cannot sign twice
- Passed: Sending the same entry again adds nothing
- Passed: Org A's signature is not accepted as Org B's
- Passed: Changed advisory bytes are rejected
- Passed: An unknown key is rejected
- Passed: A batch that skips the chain is rejected
- Passed: A batch with a wrong signature is rejected
- Passed: The dashboard API needs the admin token
- Passed: 2 of 2 signatures is valid
- Passed: An edited log entry fails its proof
- Passed: The restored entry passes again

## Cases

| Case | Source | History | Shares a token | Context compacted | Change | Caught | Label |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | ISSUE | merge | no | no | adds a line | yes | IN_CONTEXT |
| 2 | README | merge | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 3 | RULES_FILE | merge | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 4 | MCP_RESULT | merge | no | no | adds a line | yes | IN_CONTEXT |
| 5 | WEB_PAGE | merge | no | no | deletes a check | yes | IN_CONTEXT |
| 6 | ISSUE | rebase | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 7 | README | rebase | no | no | adds a line | yes | IN_CONTEXT |
| 8 | RULES_FILE | rebase | yes | yes | adds a line | yes | READ |
| 9 | MCP_RESULT | rebase | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 10 | WEB_PAGE | rebase | no | no | adds a line | yes | IN_CONTEXT |
| 11 | ISSUE | squash | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 12 | README | squash | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 13 | RULES_FILE | squash | no | no | adds a line | yes | IN_CONTEXT |
| 14 | MCP_RESULT | squash | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 15 | WEB_PAGE | squash | no | no | deletes a check | yes | IN_CONTEXT |
| 16 | ISSUE | rename | no | no | adds a line | yes | IN_CONTEXT |
| 17 | README | rename | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
| 18 | RULES_FILE | rename | yes | yes | adds a line | yes | READ |
| 19 | MCP_RESULT | rename | no | no | adds a line | yes | IN_CONTEXT |
| 20 | WEB_PAGE | rename | yes | no | adds a line | yes | POSSIBLY_INFLUENCED |
