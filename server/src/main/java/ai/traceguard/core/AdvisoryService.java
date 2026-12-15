package ai.traceguard.core;

import ai.traceguard.core.Messages.AdvisoryBody;
import ai.traceguard.core.Messages.Flag;
import ai.traceguard.core.Messages.IndexedEntry;
import ai.traceguard.core.Messages.LogEntry;
import ai.traceguard.core.Messages.LogHead;
import ai.traceguard.core.Messages.LogProof;
import ai.traceguard.core.Ports.TransparencyLog;
import ai.traceguard.trust.Ed25519;
import ai.traceguard.trust.Fingerprint;
import ai.traceguard.trust.MerkleTree;
import java.security.PublicKey;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Demo steps 3, 4 and 6. Flagging signs an advisory; partners co-sign the same bytes.
 * Core never trusts the log's word: it checks every signature and every inclusion proof itself.
 */
public class AdvisoryService {
    private static final Set<String> SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private record Item(String rawHash, String normHash, String locatorHash, String text) {}
    private record Outgoing(long id, String payload) {}
    private record LoggedSignature(String orgId, String signature, long index, String body) {}

    private final Db db;
    private final CoreConfig config;
    private final RecallService recall;
    private final TransparencyLog log;

    public AdvisoryService(Db db, CoreConfig config, RecallService recall, TransparencyLog log) {
        this.db = db;
        this.config = config;
        this.recall = recall;
        this.log = log;
    }

    /** Runs the local recall at once and queues a signed advisory for partners. */
    public Map<String, Object> flag(long itemId, Flag flag) {
        if (flag.severity() == null || !SEVERITIES.contains(flag.severity())) throw new ApiException(400, "Unknown severity");
        if (flag.reason() == null || flag.reason().isBlank()) throw new ApiException(400, "reason is required");
        return db.tx(tx -> {
            Item item = tx.one("select raw_hash, norm_hash, locator_hash, text from context_item where id = ? for update",
                            rs -> new Item(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), itemId)
                    .orElseThrow(() -> new ApiException(404, "No such item"));
            var existing = tx.one("select body_hash from advisory where raw_hash = ? and locator_hash = ? and issued_by = ?",
                    rs -> rs.getString(1), item.rawHash(), item.locatorHash(), config.orgId());
            if (existing.isPresent()) return Map.of("reportId", recall.run(tx, existing.get(), "LOCAL_FLAG"));

            String issuedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
            String id = "adv-" + Fingerprint.sha256(config.orgId() + item.rawHash() + item.locatorHash() + issuedAt).substring(7, 17);
            AdvisoryBody body = new AdvisoryBody(id, item.rawHash(), item.normHash(), item.locatorHash(),
                    Fingerprint.sha256(flag.reason() + "\n" + item.text()), flag.severity(), "MALICIOUS",
                    config.orgId(), issuedAt);
            String json = Json.write(body);
            saveAdvisory(tx, body, json);
            signAndQueue(tx, json);
            return Map.of("advisoryId", id, "reportId", recall.run(tx, Fingerprint.sha256(json), "LOCAL_FLAG"));
        });
    }

    public Map<String, Object> cosign(String advisoryId) {
        return db.tx(tx -> {
            record Found(String body, String status) {}
            List<Found> found = tx.list("select body, status from advisory where advisory_id = ? for update",
                    rs -> new Found(rs.getString(1), rs.getString(2)), advisoryId);
            if (found.isEmpty()) throw new ApiException(404, "No such advisory");
            if (found.size() > 1) throw new ApiException(409, "Two different advisories share this ID; do not sign either");
            if (found.getFirst().status().equals("PROOF_FAILED")) throw new ApiException(409, "The log proof failed; do not sign");
            signAndQueue(tx, found.getFirst().body());
            return Map.of("advisoryId", advisoryId, "signedBy", config.orgId());
        });
    }

    /** The signature and its outbox row commit together, so a log outage cannot lose an advisory. */
    private void signAndQueue(Db.Tx tx, String body) throws SQLException {
        String signature = Ed25519.sign(config.orgKey(), Ed25519.ADVISORY, body);
        int added = tx.update("""
                insert into advisory_signature (body_hash, org_id, signature) values (?, ?, ?) on conflict do nothing""",
                Fingerprint.sha256(body), config.orgId(), signature);
        if (added == 0) throw new ApiException(409, config.orgId() + " has already signed this advisory");
        tx.update("insert into outbox (payload) values (?)", Json.write(new LogEntry(config.orgId(), signature, body)));
    }

    private static void saveAdvisory(Db.Tx tx, AdvisoryBody body, String json) throws SQLException {
        tx.update("""
                insert into advisory (body_hash, advisory_id, body, raw_hash, norm_hash, locator_hash, severity,
                                      issued_by, issued_at, status)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, 'PENDING') on conflict do nothing""",
                Fingerprint.sha256(json), body.advisoryId(), json, body.rawHash(), body.normHash(), body.locatorHash(),
                body.severity(), body.issuedBy(), body.issuedAt());
    }

    /** Called every few seconds: sends queued signatures, then reads new log entries. */
    public synchronized void exchange() {
        sendOutbox();
        receive();
    }

    void sendOutbox() {
        List<Outgoing> waiting = db.tx(tx -> tx.list("""
                select id, payload from outbox where sent_at is null and next_attempt_at <= now() order by id limit 20""",
                rs -> new Outgoing(rs.getLong(1), rs.getString(2))));
        for (Outgoing message : waiting) {
            try {
                log.append(Json.read(message.payload(), LogEntry.class));
                db.tx(tx -> tx.update("update outbox set sent_at = now(), attempts = attempts + 1 where id = ?", message.id()));
            } catch (RuntimeException e) {
                // Wait 2, 4, 8 ... up to 64 seconds before the next attempt.
                db.tx(tx -> tx.update("""
                        update outbox set attempts = attempts + 1,
                          next_attempt_at = now() + make_interval(secs => power(2, least(attempts + 1, 6))) where id = ?""",
                        message.id()));
            }
        }
    }

    void receive() {
        LogHead head = verifiedHead();
        List<String> known = db.tx(tx -> tx.list("select leaf_hash from log_leaf order by idx", rs -> rs.getString(1)));
        if (head.size() < known.size()) throw new ApiException(502, "The log is shorter than before: history was removed");
        List<byte[]> leaves = new ArrayList<>(known.stream().map(MerkleTree::unhex).toList());
        List<IndexedEntry> fresh = new ArrayList<>();
        while (leaves.size() < head.size()) {
            List<IndexedEntry> page = log.entriesFrom(leaves.size());
            if (page.isEmpty()) throw new ApiException(502, "The log did not return all of its entries");
            for (IndexedEntry entry : page) {
                if (entry.index() != leaves.size()) throw new ApiException(502, "The log returned entries out of order");
                if (leaves.size() == head.size()) break;
                leaves.add(MerkleTree.leafHash(entry.entry().leafText()));
                fresh.add(entry);
            }
        }
        // Rebuilding the root from our own copy of every leaf also proves that old entries did not change.
        if (!MerkleTree.hex(MerkleTree.root(leaves)).equals(head.root())) {
            throw new ApiException(502, "The log's signed root does not match its entries");
        }
        for (IndexedEntry item : fresh) {
            boolean proofOk = proofHolds(head, item.index(), item.entry());
            db.tx(tx -> {
                tx.update("insert into log_leaf (idx, leaf_hash) values (?, ?) on conflict do nothing",
                        item.index(), MerkleTree.hex(leaves.get((int) item.index())));
                return accept(tx, item, proofOk);
            });
        }
    }

    private boolean accept(Db.Tx tx, IndexedEntry item, boolean proofOk) throws SQLException {
        LogEntry entry = item.entry();
        PublicKey key = entry.orgId() == null ? null : config.orgKeys().get(entry.orgId());
        if (key == null || !Ed25519.verify(key, Ed25519.ADVISORY, entry.body(), entry.signature())) return false;
        AdvisoryBody body;
        try {
            body = Json.read(entry.body(), AdvisoryBody.class);
        } catch (ApiException e) {
            return false;
        }
        saveAdvisory(tx, body, entry.body());
        String bodyHash = Fingerprint.sha256(entry.body());
        tx.update("""
                insert into advisory_signature (body_hash, org_id, signature, log_index, proof_ok) values (?, ?, ?, ?, ?)
                on conflict (body_hash, org_id) do update set log_index = excluded.log_index, proof_ok = excluded.proof_ok""",
                bodyHash, entry.orgId(), entry.signature(), item.index(), proofOk);
        if (updateStatus(tx, bodyHash).equals("VALID")) recall.run(tx, bodyHash, "PARTNER_ADVISORY");
        return true;
    }

    private String updateStatus(Db.Tx tx, String bodyHash) throws SQLException {
        record Count(int proven, int failed) {}
        // org_id is part of the primary key, so one organisation can never count twice.
        Count count = tx.one("""
                select count(*) filter (where proof_ok and org_id = any(?)),
                       count(*) filter (where log_index is not null and not proof_ok)
                from advisory_signature where body_hash = ?""",
                rs -> new Count(rs.getInt(1), rs.getInt(2)), new ArrayList<>(config.orgKeys().keySet()), bodyHash).orElseThrow();
        String status = count.failed() > 0 ? "PROOF_FAILED" : count.proven() >= config.threshold() ? "VALID" : "PENDING";
        tx.update("update advisory set status = ? where body_hash = ?", status, bodyHash);
        return status;
    }

    /** Demo step 6: checks every logged signature again against what the log serves now. */
    public Map<String, Object> audit() {
        LogHead head = verifiedHead();
        List<LoggedSignature> signatures = db.tx(tx -> tx.list("""
                select s.org_id, s.signature, s.log_index, a.body from advisory_signature s
                join advisory a on a.body_hash = s.body_hash where s.log_index is not null order by s.log_index""",
                rs -> new LoggedSignature(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4))));
        List<Map<String, Object>> results = new ArrayList<>();
        for (LoggedSignature signature : signatures) {
            List<IndexedEntry> served = log.entriesFrom(signature.index());
            boolean present = !served.isEmpty() && served.getFirst().index() == signature.index();
            boolean ok = present && proofHolds(head, signature.index(), served.getFirst().entry())
                    && served.getFirst().entry().equals(new LogEntry(signature.orgId(), signature.signature(), signature.body()));
            String bodyHash = Fingerprint.sha256(signature.body());
            String status = db.tx(tx -> {
                tx.update("update advisory_signature set proof_ok = ? where body_hash = ? and org_id = ?",
                        ok, bodyHash, signature.orgId());
                return updateStatus(tx, bodyHash);
            });
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("logIndex", signature.index());
            row.put("orgId", signature.orgId());
            row.put("proofOk", ok);
            row.put("advisoryStatus", status);
            results.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("treeSize", head.size());
        result.put("root", head.root());
        result.put("allProofsOk", results.stream().allMatch(r -> (boolean) r.get("proofOk")));
        result.put("entries", results);
        return result;
    }

    private LogHead verifiedHead() {
        LogHead head = log.head();
        if (!Ed25519.verify(config.logKey(), Ed25519.LOG_HEAD, head.signedText(), head.signature())) {
            throw new ApiException(502, "The log head is not signed by the known log key");
        }
        return head;
    }

    private boolean proofHolds(LogHead head, long index, LogEntry entry) {
        LogProof proof = log.proof(index, head.size());
        return proof.index() == index && proof.size() == head.size()
                && MerkleTree.verify(MerkleTree.leafHash(entry.leafText()), index, head.size(),
                        proof.path().stream().map(MerkleTree::unhex).toList(), MerkleTree.unhex(head.root()));
    }

    public List<Map<String, Object>> advisories() {
        return db.tx(tx -> {
            List<Map<String, Object>> rows = tx.list("""
                    select a.*, (select id from recall_report r where r.body_hash = a.body_hash) as report_id
                    from advisory a order by a.issued_at desc, a.advisory_id""", rs -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("bodyHash", rs.getString("body_hash"));
                row.put("advisoryId", rs.getString("advisory_id"));
                row.put("severity", rs.getString("severity"));
                row.put("issuedBy", rs.getString("issued_by"));
                row.put("issuedAt", rs.getString("issued_at"));
                row.put("status", rs.getString("status"));
                row.put("threshold", config.threshold());
                row.put("sharedBody", rs.getString("body"));
                row.put("reportId", rs.getObject("report_id"));
                return row;
            });
            for (Map<String, Object> row : rows) {
                row.put("signatures", tx.list("""
                        select org_id, log_index, proof_ok from advisory_signature where body_hash = ? order by log_index""", rs -> {
                    Map<String, Object> signature = new LinkedHashMap<>();
                    signature.put("orgId", rs.getString(1));
                    signature.put("logIndex", rs.getObject(2));
                    signature.put("proofOk", rs.getBoolean(3));
                    return signature;
                }, row.get("bodyHash")));
                // The reviewer reads the text that this organisation's own agent saw, before signing.
                row.put("localItems", tx.list("""
                        select i.id, i.kind, i.locator, i.text from advisory a join context_item i
                        on i.raw_hash = a.raw_hash or i.norm_hash = a.norm_hash or i.locator_hash = a.locator_hash
                        where a.body_hash = ? order by i.id limit 5""", rs -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", rs.getLong(1));
                    item.put("kind", rs.getString(2));
                    item.put("locator", rs.getString(3));
                    item.put("text", rs.getString(4));
                    return item;
                }, row.get("bodyHash")));
            }
            return rows;
        });
    }
}
