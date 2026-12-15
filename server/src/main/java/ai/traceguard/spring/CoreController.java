package ai.traceguard.spring;

import ai.traceguard.core.AdvisoryService;
import ai.traceguard.core.CaptureService;
import ai.traceguard.core.GateService;
import ai.traceguard.core.InfluenceMapper;
import ai.traceguard.core.Messages.Approval;
import ai.traceguard.core.Messages.Flag;
import ai.traceguard.core.Messages.GateDecision;
import ai.traceguard.core.Messages.NewRepo;
import ai.traceguard.core.Messages.Signed;
import ai.traceguard.core.RecallService;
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

/**
 * The first three calls come from the sidecar and are signed with the repository key.
 * Every other call needs the admin token, which AdminTokenFilter checks.
 */
@RestController
@Profile("core")
@RequestMapping("/api/v1")
public class CoreController {
    private final CaptureService capture;
    private final InfluenceMapper mapper;
    private final GateService gate;
    private final AdvisoryService advisories;
    private final RecallService recall;

    public CoreController(CaptureService capture, InfluenceMapper mapper, GateService gate,
                          AdvisoryService advisories, RecallService recall) {
        this.capture = capture;
        this.mapper = mapper;
        this.gate = gate;
        this.advisories = advisories;
        this.recall = recall;
    }

    @PostMapping("/batches") Map<String, Object> batch(@RequestBody Signed message) { return capture.ingest(message); }

    @PostMapping("/commits") Map<String, Object> commits(@RequestBody Signed message) { return mapper.ingest(message); }

    @PostMapping("/pulls/evaluate") GateDecision evaluate(@RequestBody Signed message) { return gate.evaluate(message); }

    @PostMapping("/repos") Map<String, Object> repo(@RequestBody NewRepo repo) { return capture.registerRepo(repo); }

    @GetMapping("/pulls") List<Map<String, Object>> pulls() { return gate.pulls(); }

    @PostMapping("/pulls/{number}/approve")
    GateDecision approve(@PathVariable("number") int number, @RequestParam("repo") String repo, @RequestBody Approval approval) {
        return gate.approve(repo, number, approval);
    }

    @GetMapping("/items") List<Map<String, Object>> items() { return capture.items(); }

    @PostMapping("/items/{id}/flag")
    Map<String, Object> flag(@PathVariable("id") long id, @RequestBody Flag flag) { return advisories.flag(id, flag); }

    @GetMapping("/advisories") List<Map<String, Object>> advisories() { return advisories.advisories(); }

    @PostMapping("/advisories/{id}/cosign")
    Map<String, Object> cosign(@PathVariable("id") String id) { return advisories.cosign(id); }

    @PostMapping("/log/audit") Map<String, Object> audit() { return advisories.audit(); }

    @GetMapping("/reports") List<Map<String, Object>> reports() { return recall.reports(); }

    @GetMapping("/reports/{id}") Map<String, Object> report(@PathVariable("id") long id) { return recall.report(id); }
}
