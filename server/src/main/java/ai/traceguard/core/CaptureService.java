package ai.traceguard.core;

import ai.traceguard.core.Messages.Batch;
import ai.traceguard.core.Messages.Event;
import ai.traceguard.core.Messages.NewRepo;
import ai.traceguard.core.Messages.Signed;
import ai.traceguard.core.Ports.Risk;
import ai.traceguard.core.Ports.RiskClassifier;
import ai.traceguard.trust.Ed25519;
import ai.traceguard.trust.Fingerprint;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/** Demo step 1: accepts signed batches of what an agent read and edited. */
public class CaptureService {
    public static final String GENESIS = "genesis";

    private record Session(long id, String lastBatchHash, int epoch, long lastSeq) {}
    private record NewItem(long id, String kind, String text, int hiddenChars) {}

    private final Db db;
    private final String orgId;
    private final RiskClassifier classifier;
    private final Executor background;

    public CaptureService(Db db, String orgId, RiskClassifier classifier, Executor background) {
        this.db = db;
        this.orgId = orgId;
        this.classifier = classifier;
        this.background = background;
    }

    public Map<String, Object> registerRepo(NewRepo request) {
        if (request.name() == null || request.name().isBlank()) throw new ApiException(400, "name is required");
        if (request.publicKey() == null) throw new ApiException(400, "publicKey is required");
        try {
            Ed25519.publicKey(request.publicKey());
        } catch (IllegalArgumentException e) {
            throw new ApiException(400, e.getMessage());
        }
        db.tx(tx -> tx.update("""
                insert into repo (name, capture_public_key) values (?, ?)
                on conflict (name) do update set capture_public_key = excluded.capture_public_key""",
                request.name(), request.publicKey()));
        return Map.of("name", request.name());
    }

    /** Checks the repository's signature and returns its ID. Every sidecar call goes through here. */
    long verify(Db.Tx tx, Signed message) throws SQLException {
        record Repo(long id, String key) {}
        Repo repo = tx.one("select id, capture_public_key from repo where name = ?",
                        rs -> new Repo(rs.getLong(1), rs.getString(2)), message.repo())
                .orElseThrow(() -> new ApiException(401, "Unknown repository"));
        if (message.payload() == null || message.signature() == null
                || !Ed25519.verify(Ed25519.publicKey(repo.key()), Ed25519.BATCH, message.payload(), message.signature())) {
            throw new ApiException(401, "Signature does not match the repository key");
        }
        return repo.id();
    }

    public Map<String, Object> ingest(Signed message) {
        List<NewItem> newItems = new ArrayList<>();
        Map<String, Object> result = db.tx(tx -> {
            newItems.clear();
            long repoId = verify(tx, message);
            Batch batch = Json.read(message.payload(), Batch.class);
            String batchHash = Fingerprint.sha256(message.payload());

            tx.update("""
                    insert into agent_session (repo_id, external_id, agent, last_batch_hash) values (?, ?, ?, ?)
                    on conflict (repo_id, external_id) do nothing""",
                    repoId, batch.sessionId(), batch.agent() == null ? "unknown" : batch.agent(), GENESIS);
            Session session = tx.one("""
                    select id, last_batch_hash, context_epoch, last_seq from agent_session
                    where repo_id = ? and external_id = ? for update""",
                    rs -> new Session(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getLong(4)),
                    repoId, batch.sessionId()).orElseThrow();

            if (tx.one("select 1 from capture_batch where hash = ?", rs -> 1, batchHash).isPresent()) {
                return Map.of("batchHash", batchHash, "duplicate", true);
            }
            if (!session.lastBatchHash().equals(batch.prevHash())) {
                throw new ApiException(409, "Broken batch chain: an earlier batch is missing or was changed");
            }

            int epoch = session.epoch();
            long lastSeq = session.lastSeq();
            for (Event event : batch.events()) {
                if (event.seq() <= lastSeq) throw new ApiException(400, "Events must be in increasing order");
                lastSeq = event.seq();
                switch (event.type()) {
                    case "READ" -> saveRead(tx, session.id(), epoch, event, newItems);
                    case "EDIT" -> saveEdit(tx, repoId, session.id(), epoch, event);
                    case "CONTEXT_RESET" -> epoch++;
                    default -> throw new ApiException(400, "Unknown event type " + event.type());
                }
            }
            tx.update("insert into capture_batch (hash, session_id) values (?, ?)", batchHash, session.id());
            tx.update("update agent_session set last_batch_hash = ?, context_epoch = ?, last_seq = ? where id = ?",
                    batchHash, epoch, lastSeq, session.id());
            return Map.of("batchHash", batchHash, "duplicate", false);
        });
        for (NewItem item : newItems) background.execute(() -> classify(item));
        return result;
    }

    private void saveRead(Db.Tx tx, long sessionId, int epoch, Event event, List<NewItem> newItems) throws SQLException {
        if (event.text() == null || event.locator() == null) throw new ApiException(400, "READ needs text and locator");
        // PostgreSQL text cannot hold NUL. The hash still covers the original text.
        String storedText = event.text().replace("\u0000", "");
        Fingerprint print = Fingerprint.of(event.locator(), event.text());
        // The same text at the same address is stored, and classified, only once.
        var inserted = tx.one("""
                insert into context_item (kind, raw_hash, norm_hash, locator, locator_hash, text, hidden_chars)
                values (?, ?, ?, ?, ?, ?, ?) on conflict (raw_hash, locator_hash) do nothing returning id""",
                rs -> rs.getLong(1), event.kind(), print.rawHash(), print.normHash(),
                Fingerprint.normaliseLocator(event.locator()), print.locatorHash(), storedText, print.hiddenChars());
        long itemId = inserted.isPresent() ? inserted.get()
                : tx.one("select id from context_item where raw_hash = ? and locator_hash = ?",
                        rs -> rs.getLong(1), print.rawHash(), print.locatorHash()).orElseThrow();
        if (inserted.isPresent()) newItems.add(new NewItem(itemId, event.kind(), storedText, print.hiddenChars()));
        tx.update("insert into context_read (session_id, seq, item_id, context_epoch, read_at) values (?, ?, ?, ?, ?)",
                sessionId, event.seq(), itemId, epoch, time(event.at()));
    }

    private void saveEdit(Db.Tx tx, long repoId, long sessionId, int epoch, Event event) throws SQLException {
        if (event.filePath() == null || event.lines() == null) throw new ApiException(400, "EDIT needs filePath and lines");
        long editId = tx.one("""
                insert into agent_edit (repo_id, session_id, seq, file_path, context_epoch, edited_at)
                values (?, ?, ?, ?, ?, ?) returning id""", rs -> rs.getLong(1),
                repoId, sessionId, event.seq(), event.filePath(), epoch, time(event.at())).orElseThrow();
        tx.batch("insert into agent_edit_line (edit_id, line_hash) values (?, ?)",
                Lines.hashes(event.lines()).stream().map(hash -> new Object[]{editId, hash}).toList());
    }

    private void classify(NewItem item) {
        Risk risk = classifier.classify(item.kind(), item.text(), item.hiddenChars());
        db.tx(tx -> tx.update("update context_item set ai_risk = ?, ai_reason = ?, ai_source = ? where id = ?",
                risk.level(), risk.reason(), risk.source(), item.id()));
    }

    private static OffsetDateTime time(String iso) {
        try {
            return iso == null ? OffsetDateTime.now(ZoneOffset.UTC) : Instant.parse(iso).atOffset(ZoneOffset.UTC);
        } catch (java.time.format.DateTimeParseException e) {
            throw new ApiException(400, "Times must be ISO 8601 in UTC");
        }
    }

    public List<Map<String, Object>> items() {
        return db.tx(tx -> tx.list("""
                select i.*, (select count(distinct r.session_id) from context_read r where r.item_id = i.id) as sessions,
                       (select count(*) from influence f join hunk h on h.id = f.hunk_id
                          join git_commit c on c.id = h.commit_id where f.item_id = i.id and c.on_main) as merged_hunks,
                       exists (select 1 from advisory a where a.raw_hash = i.raw_hash
                                 and (a.issued_by = ? or a.status = 'VALID')) as flagged
                from context_item i order by i.id desc limit 200""", rs -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("kind", rs.getString("kind"));
            row.put("locator", rs.getString("locator"));
            row.put("text", rs.getString("text"));
            row.put("rawHash", rs.getString("raw_hash"));
            row.put("hiddenChars", rs.getInt("hidden_chars"));
            row.put("risk", rs.getString("ai_risk"));
            row.put("riskReason", rs.getString("ai_reason"));
            row.put("riskSource", rs.getString("ai_source"));
            row.put("sessions", rs.getInt("sessions"));
            row.put("mergedHunks", rs.getInt("merged_hunks"));
            row.put("flagged", rs.getBoolean("flagged"));
            return row;
        }, orgId));
    }
}
