package ai.traceguard.spring;

import ai.traceguard.core.Messages.IndexedEntry;
import ai.traceguard.core.Messages.LogEntry;
import ai.traceguard.core.Messages.LogHead;
import ai.traceguard.core.Messages.LogProof;
import ai.traceguard.log.LogService;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public to read. Writing needs a valid signature from a registered organisation. */
@RestController
@Profile("log")
@RequestMapping("/log")
public class LogController {
    private final LogService log;

    public LogController(LogService log) { this.log = log; }

    @PostMapping("/entries") Map<String, Object> append(@RequestBody LogEntry entry) { return log.append(entry); }

    @GetMapping("/entries") List<IndexedEntry> entries(@RequestParam(name = "from", defaultValue = "0") long from) {
        return log.entriesFrom(from);
    }

    @GetMapping("/entries/{index}/proof")
    LogProof proof(@PathVariable("index") long index, @RequestParam("size") long size) { return log.proof(index, size); }

    @GetMapping("/head") LogHead head() { return log.head(); }
}
