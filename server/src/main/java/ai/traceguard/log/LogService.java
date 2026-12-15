package ai.traceguard.log;

import ai.traceguard.core.ApiException;
import ai.traceguard.core.Db;
import ai.traceguard.core.Messages.IndexedEntry;
import ai.traceguard.core.Messages.LogEntry;
import ai.traceguard.core.Messages.LogHead;
import ai.traceguard.core.Messages.LogProof;
import ai.traceguard.trust.Ed25519;
import ai.traceguard.trust.MerkleTree;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.List;
import java.util.Map;

/** An append-only log. It holds hashes and signatures only, never code or captured text. */
public class LogService {
    private static final int PAGE = 100;

    private final Db db;
    private final PrivateKey logKey;
    private final Map<String, PublicKey> orgKeys;

    public LogService(Db db, PrivateKey logKey, Map<String, PublicKey> orgKeys) {
        this.db = db;
        this.logKey = logKey;
        this.orgKeys = Map.copyOf(orgKeys);
    }

    public Map<String, Object> append(LogEntry entry) {
        PublicKey key = entry.orgId() == null ? null : orgKeys.get(entry.orgId());
        if (key == null) throw new ApiException(403, "Unknown organisation");
        if (entry.body() == null || entry.body().length() > 4096) throw new ApiException(400, "Entry body is missing or too long");
        if (entry.signature() == null || !Ed25519.verify(key, Ed25519.ADVISORY, entry.body(), entry.signature())) {
            throw new ApiException(403, "Signature does not match " + entry.orgId());
        }
        String leaf = MerkleTree.hex(MerkleTree.leafHash(entry.leafText()));
        long index = db.tx(tx -> {
            // One writer at a time keeps the indexes gapless.
            tx.list("select pg_advisory_xact_lock(4242)", rs -> 1);
            var existing = tx.one("select idx from log_entry where leaf_hash = ?", rs -> rs.getLong(1), leaf);
            if (existing.isPresent()) return existing.get();
            return tx.one("""
                    insert into log_entry (idx, org_id, signature, body, leaf_hash)
                    select count(*), ?, ?, ?, ? from log_entry returning idx""", rs -> rs.getLong(1),
                    entry.orgId(), entry.signature(), entry.body(), leaf).orElseThrow();
        });
        return Map.of("index", index);
    }

    public LogHead head() {
        List<byte[]> leaves = leaves();
        String root = MerkleTree.hex(MerkleTree.root(leaves));
        LogHead unsigned = new LogHead(leaves.size(), root, "");
        return new LogHead(leaves.size(), root, Ed25519.sign(logKey, Ed25519.LOG_HEAD, unsigned.signedText()));
    }

    public List<IndexedEntry> entriesFrom(long index) {
        return db.tx(tx -> tx.list("select idx, org_id, signature, body from log_entry where idx >= ? order by idx limit " + PAGE,
                rs -> new IndexedEntry(rs.getLong(1), new LogEntry(rs.getString(2), rs.getString(3), rs.getString(4))), index));
    }

    /** A proof for one entry in the tree as it was when it held treeSize entries. */
    public LogProof proof(long index, long treeSize) {
        List<byte[]> leaves = leaves();
        if (treeSize < 1 || treeSize > leaves.size() || index < 0 || index >= treeSize) throw new ApiException(404, "No such entry");
        return new LogProof(index, treeSize, MerkleTree.proof(leaves.subList(0, (int) treeSize), (int) index)
                .stream().map(MerkleTree::hex).toList());
    }

    private List<byte[]> leaves() {
        return db.tx(tx -> tx.list("select leaf_hash from log_entry order by idx", rs -> MerkleTree.unhex(rs.getString(1))));
    }
}
