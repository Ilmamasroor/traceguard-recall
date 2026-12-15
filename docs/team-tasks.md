# Tasks for 15 and 16 December

Do task 1 together first. Then work in separate folders so you do not edit the same files.

## 1. Both, tonight
- [ ] Run `node scripts/keys.mjs`, then `docker compose up --build -d`
- [ ] Run `node scripts/demo.mjs all`
- [ ] Push to a GitHub repository and give each other access. Check that `keys/` and `.env` are not in it

The Spring Boot layer was written without access to Maven Central, so this is its first real build. If it fails,
paste the error into Claude Code in this folder.

## 2. Ilma
- [ ] Run `cd server && mvn test`
- [ ] Read `InfluenceMapper`, `RecallService` and `AdvisoryService` until you can explain them without notes
- [ ] Run `node scripts/evaluate.mjs` on your laptop and copy the numbers into the architecture document
- [ ] Optional: set an API key and check the AI risk label
- [ ] Record the demo video

## 3. Teammate
- [ ] Install the sidecar in a small test repository and capture one real Claude Code session
- [ ] Set `GITHUB_TOKEN` and show the gate result on a real pull request
- [ ] Time the manual comparison in `docs/manual-comparison.md`
- [ ] Test the README on a fresh clone, on the other laptop

## 4. Both, before submitting
- [ ] `docker compose down -v`, start again and rehearse the demo twice
- [ ] Each of you explains the other person's part
