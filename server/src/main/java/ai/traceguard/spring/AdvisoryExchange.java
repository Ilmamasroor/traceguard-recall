package ai.traceguard.spring;

import ai.traceguard.core.AdvisoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sends queued signatures and reads the shared log every two seconds. */
@Component
@Profile("core")
public class AdvisoryExchange {
    private static final Logger LOG = LoggerFactory.getLogger(AdvisoryExchange.class);
    private final AdvisoryService advisories;

    public AdvisoryExchange(AdvisoryService advisories) { this.advisories = advisories; }

    @Scheduled(fixedDelay = 2000)
    void run() {
        try {
            advisories.exchange();
        } catch (RuntimeException e) {
            LOG.warn("Advisory exchange will retry: {}", e.getMessage());
        }
    }
}
