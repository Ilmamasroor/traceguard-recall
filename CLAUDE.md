# TraceGuard Recall: notes for Claude Code

Hackathon prototype. Read README.md first. The proposal promised the six demo steps, so nothing may break them.

## Rules that must stay true
- AI output is displayed only. The gate and the recall never read it.
- Only hashes, signatures and status go to the log. Never add code, paths or captured text to `AdvisoryBody`.
- An advisory needs signatures from two different organisations, each with a verified log proof.
- The gate fails closed when OPA does not answer.
- The sidecar's `hook` command always exits with 0.
- Labels say "read", "in context" or "possibly influenced". Never write "caused".
- Every number in the documents comes from `docs/results.md`.

## Before every commit
- `cd server && mvn test` and `cd sidecar && npm test`
- `node scripts/demo.mjs all` against a fresh stack

## Traps
- Spring Boot 3.5 uses Jackson 2 (`com.fasterxml`). Do not move to Spring Boot 4 before the deadline.
- `server/src/test/.../Harness.java` serves the same endpoints without Spring. Keep it in step with `CoreController`.
- `AdvisoryBody` field order is part of what gets signed.
- Never commit `keys/` or `.env`.
