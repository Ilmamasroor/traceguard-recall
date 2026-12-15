package ai.traceguard.core;

import ai.traceguard.core.Messages.GateDecision;
import ai.traceguard.core.Messages.IndexedEntry;
import ai.traceguard.core.Messages.LogEntry;
import ai.traceguard.core.Messages.LogHead;
import ai.traceguard.core.Messages.LogProof;
import java.util.List;
import java.util.Map;

/** Everything outside Core sits behind one of these interfaces (hexagonal architecture). */
public final class Ports {
    private Ports() {}

    /** Advisory only. The gate and the recall engine never read this result. */
    public interface RiskClassifier {
        Risk classify(String kind, String text, int hiddenChars);
    }

    /** level is LOW, MEDIUM or HIGH; source names what produced it, such as "rules". */
    public record Risk(String level, String reason, String source) {}

    public interface MergePolicy {
        GateDecision decide(Map<String, Object> input);
    }

    public interface CommitStatus {
        void publish(String repo, String sha, String state, String description);
    }

    public interface TransparencyLog {
        long append(LogEntry entry);
        LogHead head();
        List<IndexedEntry> entriesFrom(long index);
        LogProof proof(long index, long treeSize);
    }
}
