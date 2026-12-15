package ai.traceguard.adapter;

import ai.traceguard.core.Ports.CommitStatus;
import java.lang.System.Logger.Level;
import java.util.Map;

/** Shows the gate result on the pull request. Without a token the result stays in the dashboard. */
public class GitHubCommitStatus implements CommitStatus {
    private static final System.Logger LOG = System.getLogger(GitHubCommitStatus.class.getName());

    private final HttpJson http = new HttpJson();
    private final String apiUrl;
    private final String token;

    public GitHubCommitStatus(String apiUrl, String token) {
        this.apiUrl = apiUrl;
        this.token = token;
    }

    @Override public void publish(String repo, String sha, String state, String description) {
        if (token == null || token.isBlank() || !repo.matches("[\\w.-]+/[\\w.-]+")) return;
        String shortText = description.length() > 140 ? description.substring(0, 137) + "..." : description;
        try {
            http.post(apiUrl + "/repos/" + repo + "/statuses/" + sha,
                    Map.of("state", state, "context", "traceguard/merge-gate", "description", shortText), Map.class,
                    "Authorization", "Bearer " + token, "Accept", "application/vnd.github+json");
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Could not set the GitHub status for {0}: {1}", sha, e.getMessage());
        }
    }
}
