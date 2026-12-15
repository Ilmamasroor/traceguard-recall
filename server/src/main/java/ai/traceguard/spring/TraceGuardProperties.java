package ai.traceguard.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("traceguard")
public record TraceGuardProperties(String orgId, String keysDir, int threshold, String adminToken, String logUrl,
                                   String opaUrl, String githubApiUrl, String githubToken) {}
