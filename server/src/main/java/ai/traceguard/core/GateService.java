package ai.traceguard.core;

import ai.traceguard.core.Messages.Approval;
import ai.traceguard.core.Messages.GateDecision;
import ai.traceguard.core.Messages.PullRequest;
import ai.traceguard.core.Messages.Signed;
import ai.traceguard.core.Ports.CommitStatus;
import ai.traceguard.core.Ports.MergePolicy;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Demo step 2: asks OPA whether a pull request needs a security review. */
public class GateService {
    private record Stored(long repoId, String repo, int number, String headSha, List<String> files,
                          List<String> commitShas, String reviewer, String approvalReason) {}

    private final Db db;
    private final String orgId;
    private final CaptureService capture;
    private final MergePolicy policy;
    private final CommitStatus status;

    public GateService(Db db, String orgId, CaptureService capture, MergePolicy policy, CommitStatus status) {
        this.db = db;
        this.orgId = orgId;
        this.capture = capture;
        this.policy = policy;
        this.status = status;
    }

    public GateDecision evaluate(Signed message) {
        PullRequest pr = Json.read(message.payload(), PullRequest.class);
        Stored stored = db.tx(tx -> {
            long repoId = capture.verify(tx, message);
            tx.update("""
                    insert into pull_request (repo_id, number, head_sha, title, files, commit_shas, state, reasons)
                    values (?, ?, ?, ?, ?, ?, 'pending', '{}')
                    on conflict (repo_id, number, head_sha) do update set files = excluded.files,
                      commit_shas = excluded.commit_shas, title = excluded.title""",
                    repoId, pr.number(), pr.headSha(), pr.title(), pr.files(), pr.commitShas());
            return load(tx, message.repo(), pr.number(), pr.headSha());
        });
        return decide(stored);
    }

    /** An approval belongs to one head commit. A new push needs a new review. */
    public GateDecision approve(String repo, int number, Approval approval) {
        if (approval.reviewer() == null || approval.reviewer().isBlank()) throw new ApiException(400, "reviewer is required");
        if (approval.reason() == null || approval.reason().isBlank()) throw new ApiException(400, "reason is required");
        Stored stored = db.tx(tx -> {
            load(tx, repo, number, approval.headSha());
            tx.update("""
                    update pull_request set reviewer = ?, approval_reason = ? where number = ? and head_sha = ?
                    and repo_id = (select id from repo where name = ?)""",
                    approval.reviewer(), approval.reason(), number, approval.headSha(), repo);
            return load(tx, repo, number, approval.headSha());
        });
        return decide(stored);
    }

    private GateDecision decide(Stored pr) {
        // One partner's unconfirmed advisory must not block our merges, so only ours or valid ones count.
        List<Map<String, Object>> context = db.tx(tx -> tx.list("""
                select i.kind, i.locator,
                       exists (select 1 from advisory a where a.raw_hash = i.raw_hash
                               and (a.issued_by = ? or a.status = 'VALID')) as flagged
                from influence f join context_item i on i.id = f.item_id join hunk h on h.id = f.hunk_id
                join git_commit c on c.id = h.commit_id
                where c.repo_id = ? and c.sha = any(?) group by i.id order by i.id""", rs -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("kind", rs.getString(1));
            item.put("locator", rs.getString(2));
            item.put("flagged", rs.getBoolean(3));
            return item;
        }, orgId, pr.repoId(), pr.commitShas()));

        Map<String, Object> input = new LinkedHashMap<>();
        input.put("repo", pr.repo());
        input.put("number", pr.number());
        input.put("files", pr.files());
        input.put("untrusted_context", context);
        input.put("approved", pr.reviewer() != null);

        GateDecision decision;
        try {
            decision = policy.decide(input);
        } catch (RuntimeException e) {
            // Fail closed: no policy answer means no merge.
            decision = new GateDecision("failure", List.of("The policy engine did not answer, so this needs a review"));
        }
        GateDecision result = decision;
        db.tx(tx -> tx.update("""
                update pull_request set state = ?, reasons = ?, updated_at = now()
                where repo_id = ? and number = ? and head_sha = ?""",
                result.state(), result.reasons(), pr.repoId(), pr.number(), pr.headSha()));
        status.publish(pr.repo(), pr.headSha(), result.state(),
                result.reasons().isEmpty() ? "No untrusted context in sensitive code" : result.reasons().getFirst());
        return result;
    }

    private static Stored load(Db.Tx tx, String repo, int number, String headSha) throws SQLException {
        return tx.one("""
                select p.*, r.name from pull_request p join repo r on r.id = p.repo_id
                where r.name = ? and p.number = ? and p.head_sha = ?""",
                rs -> new Stored(rs.getLong("repo_id"), rs.getString("name"), rs.getInt("number"), rs.getString("head_sha"),
                        List.of((String[]) rs.getArray("files").getArray()),
                        List.of((String[]) rs.getArray("commit_shas").getArray()),
                        rs.getString("reviewer"), rs.getString("approval_reason")), repo, number, headSha)
                .orElseThrow(() -> new ApiException(404, "No such pull request and head commit"));
    }

    public List<Map<String, Object>> pulls() {
        return db.tx(tx -> tx.list("""
                select p.*, r.name from pull_request p join repo r on r.id = p.repo_id order by p.updated_at desc limit 100""",
                rs -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("repo", rs.getString("name"));
                    row.put("number", rs.getInt("number"));
                    row.put("title", rs.getString("title"));
                    row.put("headSha", rs.getString("head_sha"));
                    row.put("files", rs.getArray("files").getArray());
                    row.put("state", rs.getString("state"));
                    row.put("reasons", rs.getArray("reasons").getArray());
                    row.put("reviewer", rs.getString("reviewer"));
                    row.put("approvalReason", rs.getString("approval_reason"));
                    return row;
                }));
    }
}
