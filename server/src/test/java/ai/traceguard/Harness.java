package ai.traceguard;

import ai.traceguard.adapter.GitHubCommitStatus;
import ai.traceguard.adapter.HttpTransparencyLog;
import ai.traceguard.adapter.KeyFolder;
import ai.traceguard.adapter.OpaMergePolicy;
import ai.traceguard.adapter.RuleRiskClassifier;
import ai.traceguard.core.AdvisoryService;
import ai.traceguard.core.ApiException;
import ai.traceguard.core.CaptureService;
import ai.traceguard.core.CoreConfig;
import ai.traceguard.core.Db;
import ai.traceguard.core.GateService;
import ai.traceguard.core.InfluenceMapper;
import ai.traceguard.core.Json;
import ai.traceguard.core.Messages;
import ai.traceguard.core.RecallService;
import ai.traceguard.log.LogService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.postgresql.ds.PGSimpleDataSource;

/**
 * Runs the same services behind the JDK's HTTP server, without Spring. Used only for tests.
 * It reads the same environment variables as application.yml. Argument: core or log.
 */
public final class Harness {
    private interface Handler { Object handle(String path, Map<String, String> query, String body); }

    public static void main(String[] args) throws Exception {
        KeyFolder keys = new KeyFolder(Path.of(env("KEYS_DIR", "../keys")));
        Db db = new Db(dataSource());
        Handler handler;
        String token;
        if (args[0].equals("log")) {
            db.createSchema("/log-schema.sql");
            handler = log(new LogService(db, keys.privateKey("log"), keys.orgKeys()));
            token = null;
        } else {
            db.createSchema("/core-schema.sql");
            String org = env("ORG_ID", "org-a");
            CoreConfig config = new CoreConfig(org, keys.privateKey(org), keys.orgKeys(),
                    Integer.parseInt(env("SIGNATURE_THRESHOLD", "2")), keys.logKey(), env("ADMIN_TOKEN", ""));
            token = "Bearer " + config.adminToken();
            RecallService recall = new RecallService(db);
            CaptureService capture = new CaptureService(db, org, new RuleRiskClassifier(), Runnable::run);
            AdvisoryService advisories = new AdvisoryService(db, config, recall,
                    new HttpTransparencyLog(env("LOG_URL", "http://localhost:8090")));
            GateService gate = new GateService(db, org, capture, new OpaMergePolicy(env("OPA_URL", "http://localhost:8181")),
                    new GitHubCommitStatus(env("GITHUB_API_URL", "https://api.github.com"), env("GITHUB_TOKEN", "")));
            handler = core(capture, new InfluenceMapper(db, capture, recall), gate, advisories, recall);
            Executors.newSingleThreadScheduledExecutor().scheduleWithFixedDelay(() -> {
                try { advisories.exchange(); } catch (RuntimeException e) { System.out.println("retry: " + e.getMessage()); }
            }, 500, 500, TimeUnit.MILLISECONDS);
        }
        HttpServer server = HttpServer.create(new InetSocketAddress(Integer.parseInt(env("PORT", "8081"))), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> serve(exchange, handler, token));
        server.start();
        System.out.println("ready " + args[0] + " " + server.getAddress().getPort());
    }

    private static void serve(HttpExchange x, Handler handler, String token) throws java.io.IOException {
        int status = 200;
        Object answer;
        String path = x.getRequestURI().getPath();
        try {
            boolean signed = path.matches("/api/v1/(batches|commits|pulls/evaluate)");
            if (token != null && !signed && !token.equals(x.getRequestHeaders().getFirst("Authorization"))) {
                throw new ApiException(401, "Missing or wrong admin token");
            }
            Map<String, String> query = new java.util.HashMap<>();
            if (x.getRequestURI().getQuery() != null) {
                for (String pair : x.getRequestURI().getQuery().split("&")) query.put(pair.split("=")[0], pair.split("=", 2)[1]);
            }
            answer = handler.handle(x.getRequestMethod() + " " + path, query,
                    new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        } catch (ApiException e) {
            status = e.status();
            answer = Map.of("error", e.getMessage());
        } catch (RuntimeException e) {
            e.printStackTrace();
            status = 500;
            answer = Map.of("error", "Internal error");
        }
        byte[] bytes = Json.write(answer).getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json");
        x.sendResponseHeaders(status, bytes.length);
        try (var out = x.getResponseBody()) { out.write(bytes); }
    }

    private static Handler core(CaptureService capture, InfluenceMapper mapper, GateService gate,
                                AdvisoryService advisories, RecallService recall) {
        return (path, query, body) -> {
            String[] p = path.split("/");
            return switch (path.replaceAll("/(\\d+|adv-[0-9a-f]+)(/|$)", "/*$2")) {
                case "POST /api/v1/batches" -> capture.ingest(Json.read(body, Messages.Signed.class));
                case "POST /api/v1/commits" -> mapper.ingest(Json.read(body, Messages.Signed.class));
                case "POST /api/v1/pulls/evaluate" -> gate.evaluate(Json.read(body, Messages.Signed.class));
                case "POST /api/v1/repos" -> capture.registerRepo(Json.read(body, Messages.NewRepo.class));
                case "GET /api/v1/pulls" -> gate.pulls();
                case "POST /api/v1/pulls/*/approve" ->
                        gate.approve(query.get("repo"), Integer.parseInt(p[4]), Json.read(body, Messages.Approval.class));
                case "GET /api/v1/items" -> capture.items();
                case "POST /api/v1/items/*/flag" -> advisories.flag(Long.parseLong(p[4]), Json.read(body, Messages.Flag.class));
                case "GET /api/v1/advisories" -> advisories.advisories();
                case "POST /api/v1/advisories/*/cosign" -> advisories.cosign(p[4]);
                case "POST /api/v1/log/audit" -> advisories.audit();
                case "GET /api/v1/reports" -> recall.reports();
                case "GET /api/v1/reports/*" -> recall.report(Long.parseLong(p[4]));
                default -> throw new ApiException(404, "Not found");
            };
        };
    }

    private static Handler log(LogService log) {
        return (path, query, body) -> switch (path.replaceAll("/\\d+/", "/*/")) {
            case "POST /log/entries" -> log.append(Json.read(body, Messages.LogEntry.class));
            case "GET /log/entries" -> log.entriesFrom(Long.parseLong(query.getOrDefault("from", "0")));
            case "GET /log/entries/*/proof" -> log.proof(Long.parseLong(path.split("/")[3]), Long.parseLong(query.get("size")));
            case "GET /log/head" -> log.head();
            default -> throw new ApiException(404, "Not found");
        };
    }

    static DataSource dataSource() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setUrl(env("DB_URL", "jdbc:postgresql://localhost:5432/tg_org_a"));
        source.setUser(env("DB_USER", "tg"));
        source.setPassword(env("DB_PASSWORD", "tg"));
        return source;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
