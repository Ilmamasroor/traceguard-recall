package ai.traceguard.adapter;

import ai.traceguard.core.ApiException;
import ai.traceguard.core.Json;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** JSON over HTTP with short timeouts. A very small server can raise them with -Dtraceguard.http.seconds. */
final class HttpJson {
    private static final Duration TIMEOUT = Duration.ofSeconds(Integer.getInteger("traceguard.http.seconds", 5));

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    <T> T get(String url, Class<T> type) {
        return send(HttpRequest.newBuilder(URI.create(url)).GET(), type);
    }

    <T> T post(String url, Object body, Class<T> type, String... headers) {
        var request = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.write(body)));
        if (headers.length > 0) request.headers(headers);
        return send(request, type);
    }

    private <T> T send(HttpRequest.Builder request, Class<T> type) {
        try {
            HttpResponse<String> response = client.send(request.timeout(TIMEOUT).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) throw new ApiException(502, "Upstream answered " + response.statusCode());
            return Json.read(response.body(), type);
        } catch (IOException e) {
            throw new ApiException(502, "Upstream is unreachable");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(502, "Interrupted");
        }
    }
}
