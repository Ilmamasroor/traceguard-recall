package ai.traceguard.core;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Demo steps 3 and 4: finds every hunk linked to a flagged item. It only looks at this organisation's data. */
public class RecallService {
    private static final String INSERT_FINDINGS = """
            insert into recall_finding (report_id, hunk_id, item_id, label, matched_token, match_type)
            select r.id, f.hunk_id, f.item_id, f.label, f.matched_token,
                   case when i.raw_hash = a.raw_hash then 'EXACT'
                        when i.norm_hash = a.norm_hash then 'NORMALISED' else 'LOCATOR' end
            from recall_report r
            join advisory a on a.body_hash = r.body_hash
            join context_item i on i.id in (
                select id from context_item where raw_hash = a.raw_hash
                union select id from context_item where norm_hash = a.norm_hash
                union select id from context_item where locator_hash = a.locator_hash)
            join influence f on f.item_id = i.id
            """;

    private final Db db;

    public RecallService(Db db) { this.db = db; }

    /** One report per advisory. Running it again adds only what is new. */
    long run(Db.Tx tx, String bodyHash, String trigger) throws SQLException {
        long start = System.nanoTime();
        tx.update("insert into recall_report (body_hash, trigger) values (?, ?) on conflict (body_hash) do nothing",
                bodyHash, trigger);
        long reportId = tx.one("select id from recall_report where body_hash = ?", rs -> rs.getLong(1), bodyHash)
                .orElseThrow();
        tx.update(INSERT_FINDINGS + "where r.id = ? on conflict do nothing", reportId);
        long millis = Math.max(1, (System.nanoTime() - start) / 1_000_000);
        tx.update("update recall_report set duration_ms = ? where id = ? and duration_ms = 0", millis, reportId);
        return reportId;
    }

    void refreshReports(Db.Tx tx) throws SQLException {
        if (tx.one("select 1 from recall_report limit 1", rs -> 1).isPresent()) {
            tx.update(INSERT_FINDINGS + "on conflict do nothing");
        }
    }

    public List<Map<String, Object>> reports() {
        return db.tx(tx -> tx.list("""
                select r.id, r.trigger, r.created_at, r.duration_ms, a.advisory_id, a.severity, a.status, a.issued_by,
                       count(distinct f.hunk_id) filter (where c.on_main) as merged,
                       count(distinct f.hunk_id) as total
                from recall_report r join advisory a on a.body_hash = r.body_hash
                left join recall_finding f on f.report_id = r.id
                left join hunk h on h.id = f.hunk_id left join git_commit c on c.id = h.commit_id
                group by r.id, a.body_hash order by r.id desc""", rs -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("trigger", rs.getString("trigger"));
            row.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            row.put("durationMs", rs.getLong("duration_ms"));
            row.put("advisoryId", rs.getString("advisory_id"));
            row.put("severity", rs.getString("severity"));
            row.put("status", rs.getString("status"));
            row.put("issuedBy", rs.getString("issued_by"));
            row.put("mergedHunks", rs.getInt("merged"));
            row.put("totalHunks", rs.getInt("total"));
            return row;
        }));
    }

    public Map<String, Object> report(long id) {
        Map<String, Object> report = new LinkedHashMap<>(reports().stream()
                .filter(r -> r.get("id").equals(id)).findFirst()
                .orElseThrow(() -> new ApiException(404, "No such report")));
        List<Map<String, Object>> findings = db.tx(tx -> tx.list("""
                select f.label, f.matched_token, f.match_type, h.id as hunk_id, h.file_path, h.start_line, h.diff,
                       c.sha, c.subject, c.on_main, p.name as repo, i.locator, i.kind,
                       array(select o.sha from git_commit o where o.repo_id = c.repo_id and o.patch_id = c.patch_id
                             and o.sha <> c.sha and not o.on_main) as earlier
                from recall_finding f join hunk h on h.id = f.hunk_id join git_commit c on c.id = h.commit_id
                join repo p on p.id = c.repo_id join context_item i on i.id = f.item_id
                where f.report_id = ?
                order by c.on_main desc, case f.label when 'POSSIBLY_INFLUENCED' then 1 when 'IN_CONTEXT' then 2 else 3 end,
                         case f.match_type when 'EXACT' then 1 when 'NORMALISED' then 2 else 3 end, h.file_path, h.start_line
                limit 500""", rs -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("hunkId", rs.getLong("hunk_id"));
            row.put("repo", rs.getString("repo"));
            row.put("sha", rs.getString("sha"));
            row.put("subject", rs.getString("subject"));
            row.put("onMain", rs.getBoolean("on_main"));
            row.put("earlierShas", new ArrayList<>(List.of((String[]) rs.getArray("earlier").getArray())));
            row.put("filePath", rs.getString("file_path"));
            row.put("startLine", rs.getInt("start_line"));
            row.put("diff", rs.getString("diff"));
            row.put("label", rs.getString("label"));
            row.put("matchedToken", rs.getString("matched_token"));
            row.put("matchType", rs.getString("match_type"));
            row.put("itemKind", rs.getString("kind"));
            row.put("itemLocator", rs.getString("locator"));
            return row;
        }, id));
        report.put("findings", findings);
        return report;
    }
}
