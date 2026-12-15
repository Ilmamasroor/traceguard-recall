package ai.traceguard.core;

import java.util.List;

/** The JSON messages Core exchanges with the sidecar, the dashboard and the log. */
public final class Messages {
    private Messages() {}

    /** The payload stays a string, so the exact bytes that were signed are the bytes that are checked. */
    public record Signed(String repo, String payload, String signature) {}

    public record NewRepo(String name, String publicKey) {}

    public record Batch(String sessionId, String agent, String prevHash, List<Event> events) {}

    /** type is READ, EDIT or CONTEXT_RESET. Edit lines start with "+" or "-". */
    public record Event(long seq, String type, String at, String kind, String locator, String text,
                        String filePath, List<String> lines) {}

    public record CommitPush(List<Commit> commits, List<String> mainShas) {}

    public record Commit(String sha, String patchId, String subject, List<Hunk> hunks) {}

    public record Hunk(String filePath, int startLine, List<String> lines) {}

    public record PullRequest(int number, String title, String headSha, List<String> files, List<String> commitShas) {}

    public record Approval(String headSha, String reviewer, String reason) {}

    public record Flag(String severity, String reason) {}

    public record GateDecision(String state, List<String> reasons) {}

    public record AdvisoryBody(String advisoryId, String rawHash, String normHash, String locatorHash,
                               String evidenceHash, String severity, String status, String issuedBy, String issuedAt) {}

    public record LogEntry(String orgId, String signature, String body) {
        /** Exactly what the Merkle leaf covers. */
        public String leafText() { return orgId + "\n" + signature + "\n" + body; }
    }

    public record IndexedEntry(long index, LogEntry entry) {}

    public record LogHead(long size, String root, String signature) {
        public String signedText() { return size + "\n" + root; }
    }

    public record LogProof(long index, long size, List<String> path) {}
}
