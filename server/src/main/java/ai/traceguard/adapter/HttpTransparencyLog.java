package ai.traceguard.adapter;

import ai.traceguard.core.Messages.IndexedEntry;
import ai.traceguard.core.Messages.LogEntry;
import ai.traceguard.core.Messages.LogHead;
import ai.traceguard.core.Messages.LogProof;
import ai.traceguard.core.Ports.TransparencyLog;
import java.util.List;
import java.util.Map;

public class HttpTransparencyLog implements TransparencyLog {
    private final HttpJson http = new HttpJson();
    private final String baseUrl;

    public HttpTransparencyLog(String baseUrl) { this.baseUrl = baseUrl; }

    @Override public long append(LogEntry entry) {
        return ((Number) http.post(baseUrl + "/log/entries", entry, Map.class).get("index")).longValue();
    }

    @Override public LogHead head() { return http.get(baseUrl + "/log/head", LogHead.class); }

    @Override public List<IndexedEntry> entriesFrom(long index) {
        return List.of(http.get(baseUrl + "/log/entries?from=" + index, IndexedEntry[].class));
    }

    @Override public LogProof proof(long index, long treeSize) {
        return http.get(baseUrl + "/log/entries/" + index + "/proof?size=" + treeSize, LogProof.class);
    }
}
