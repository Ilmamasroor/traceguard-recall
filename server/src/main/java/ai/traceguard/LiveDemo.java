package ai.traceguard;

import org.springframework.boot.SpringApplication;

/**
 * Runs the log and both organisations in one Java process, so the public demo fits on a small server.
 * Each one is still its own Spring application, with its own port, database, private key and admin token,
 * and they still talk to each other only over HTTP. Normal use runs them as separate containers.
 */
final class LiveDemo {
    private LiveDemo() {}

    static void start() {
        run("log", 8090, "tg_tlog", "org-a", "");
        run("core", 8081, "tg_org_a", "org-a", System.getenv("ADMIN_A"));
        run("core", 8082, "tg_org_b", "org-b", System.getenv("ADMIN_B"));
    }

    /** These arguments take priority over environment variables such as PORT, which the host sets for nginx. */
    private static void run(String profile, int port, String database, String org, String adminToken) {
        SpringApplication.run(TraceGuardApplication.class,
                "--spring.profiles.active=" + profile,
                "--server.address=127.0.0.1",
                "--server.port=" + port,
                "--spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/" + database,
                "--spring.datasource.hikari.maximum-pool-size=3",
                "--traceguard.org-id=" + org,
                "--traceguard.admin-token=" + adminToken);
    }
}
