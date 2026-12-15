package ai.traceguard.adapter;

import ai.traceguard.core.ApiException;
import ai.traceguard.core.Messages.GateDecision;
import ai.traceguard.core.Ports.MergePolicy;
import java.util.Map;

/** Asks OPA for the decision in policy/merge.rego. */
public class OpaMergePolicy implements MergePolicy {
    private record Answer(GateDecision result) {}

    private final HttpJson http = new HttpJson();
    private final String baseUrl;

    public OpaMergePolicy(String baseUrl) { this.baseUrl = baseUrl; }

    @Override public GateDecision decide(Map<String, Object> input) {
        Answer answer = http.post(baseUrl + "/v1/data/traceguard/merge/decision", Map.of("input", input), Answer.class);
        if (answer.result() == null || answer.result().state() == null) throw new ApiException(502, "OPA has no merge policy loaded");
        return answer.result();
    }
}
