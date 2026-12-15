package ai.traceguard.core;

import ai.traceguard.core.Messages.Commit;
import ai.traceguard.core.Messages.CommitPush;
import ai.traceguard.core.Messages.Hunk;
import ai.traceguard.core.Messages.Signed;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Links each commit hunk to the outside items that were read before the matching edit.
 * Matching uses changed lines, so a squashed or rebased commit finds the same edits again.
 */
public class InfluenceMapper {
    private record Edit(long sessionId, long seq, int epoch) {}
    private record Read(long itemId, int epoch) {}
    private record Link(String label, String token) {}

    private final Db db;
    private final CaptureService capture;
    private final RecallService recall;

    public InfluenceMapper(Db db, CaptureService capture, RecallService recall) {
        this.db = db;
        this.capture = capture;
        this.recall = recall;
    }

    public Map<String, Object> ingest(Signed message) {
        return db.tx(tx -> {
            long repoId = capture.verify(tx, message);
            CommitPush push = Json.read(message.payload(), CommitPush.class);
            int hunks = 0, links = 0;
            for (Commit commit : push.commits()) {
                var commitId = tx.one("""
                        insert into git_commit (repo_id, sha, patch_id, subject) values (?, ?, ?, ?)
                        on conflict (repo_id, sha) do nothing returning id""",
                        rs -> rs.getLong(1), repoId, commit.sha(), commit.patchId(), commit.subject());
                if (commitId.isEmpty()) continue;
                for (Hunk hunk : commit.hunks()) {
                    links += save(tx, repoId, commitId.get(), hunk);
                    hunks++;
                }
            }
            if (push.mainShas() != null) {
                tx.update("update git_commit set on_main = (sha = any(?)) where repo_id = ?", push.mainShas(), repoId);
            }
            // Code that arrives after an advisory must appear in the existing report too.
            recall.refreshReports(tx);
            return Map.of("commits", push.commits().size(), "newHunks", hunks, "links", links);
        });
    }

    private int save(Db.Tx tx, long repoId, long commitId, Hunk hunk) throws SQLException {
        String diff = String.join("\n", hunk.lines()).replace("\u0000", "");
        long hunkId = tx.one("""
                insert into hunk (commit_id, hunk_hash, file_path, start_line, diff) values (?, ?, ?, ?, ?) returning id""",
                rs -> rs.getLong(1), commitId, Lines.hunkHash(hunk.lines()), hunk.filePath(), hunk.startLine(), diff)
                .orElseThrow();

        Map<Long, Link> links = new HashMap<>();
        Set<String> hunkTokens = Lines.distinctiveTokens(diff);
        for (Edit edit : editsMatching(tx, repoId, hunk)) {
            // Only reads that came before the edit can have influenced it.
            for (Read read : tx.list("select item_id, context_epoch from context_read where session_id = ? and seq < ?",
                    rs -> new Read(rs.getLong(1), rs.getInt(2)), edit.sessionId(), edit.seq())) {
                Link link = label(tx, read, edit, hunkTokens);
                links.merge(read.itemId(), link, (a, b) -> rank(a.label()) >= rank(b.label()) ? a : b);
            }
        }
        List<Object[]> rows = new ArrayList<>();
        links.forEach((itemId, link) -> rows.add(new Object[]{hunkId, itemId, link.label(), link.token()}));
        tx.batch("insert into influence (hunk_id, item_id, label, matched_token) values (?, ?, ?, ?)", rows);
        return rows.size();
    }

    private List<Edit> editsMatching(Db.Tx tx, long repoId, Hunk hunk) throws SQLException {
        Set<String> hashes = Lines.hashes(hunk.lines());
        String sql = """
                select distinct e.session_id, e.seq, e.context_epoch from agent_edit_line l
                join agent_edit e on e.id = l.edit_id where l.line_hash = any(?) and e.repo_id = ?""";
        Db.Row<Edit> row = rs -> new Edit(rs.getLong(1), rs.getLong(2), rs.getInt(3));
        List<Edit> sameFile = tx.list(sql + " and e.file_path = ?", row, hashes, repoId, hunk.filePath());
        // The file may have been renamed or moved since the edit.
        return sameFile.isEmpty() ? tx.list(sql, row, hashes, repoId) : sameFile;
    }

    private Link label(Db.Tx tx, Read read, Edit edit, Set<String> hunkTokens) throws SQLException {
        if (read.epoch() != edit.epoch()) return new Link("READ", null);
        String text = tx.one("select text from context_item where id = ?", rs -> rs.getString(1), read.itemId()).orElseThrow();
        for (String token : Lines.distinctiveTokens(text)) {
            if (hunkTokens.contains(token)) return new Link("POSSIBLY_INFLUENCED", token);
        }
        return new Link("IN_CONTEXT", null);
    }

    static int rank(String label) {
        return switch (label) {
            case "POSSIBLY_INFLUENCED" -> 3;
            case "IN_CONTEXT" -> 2;
            default -> 1;
        };
    }
}
