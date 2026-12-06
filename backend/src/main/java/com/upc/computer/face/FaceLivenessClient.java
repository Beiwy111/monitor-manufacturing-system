package com.upc.computer.face;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Required server-side RGB presentation attack check; never accepts browser verdicts. */
@Component
public class FaceLivenessClient {
    private static final String MODEL_VERSION = "sfaf-b6d5f04ad787-v1";
    private final FaceAuthProperties properties;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER).build();
    private final Semaphore slots = new Semaphore(2);
    private final Semaphore healthSlot = new Semaphore(1);
    private volatile Readiness readiness;
    private record Readiness(String config, boolean available, long until) { }

    public FaceLivenessClient(FaceAuthProperties properties, ObjectMapper json) {
        this.properties = properties; this.json = json;
    }

    private URI configuredBase() {
        try {
            String key = properties.getLivenessApiKey();
            URI base = URI.create(properties.getLivenessUrl());
            if (key == null || key.length() < 32 || !key.chars().allMatch(character -> character >= 33 && character <= 126)
                    || !("http".equals(base.getScheme()) || "https".equals(base.getScheme()))
                    || base.getHost() == null || base.getUserInfo() != null || base.getQuery() != null
                    || base.getFragment() != null || !(base.getPath().isEmpty() || "/".equals(base.getPath()))
                    || !Double.isFinite(properties.getLivenessThreshold()) || properties.getLivenessThreshold() < 0.5
                    || properties.getLivenessThreshold() > 1 || properties.getLivenessTimeoutSeconds() < 1
                    || properties.getLivenessTimeoutSeconds() > 15) throw new IllegalArgumentException();
            return base;
        } catch (Exception ex) {
            throw new FaceException(503, "LIVENESS_NOT_CONFIGURED", "人脸登录需要配置本地活体检测，请使用密码登录或联系管理员");
        }
    }

    public boolean available() {
        try { requireReady(); return true; } catch (FaceException ex) { return false; }
    }

    public void requireReady() {
        URI base = configuredBase();
        String config = base + "\n" + properties.getLivenessApiKey();
        if (cachedReady(config)) return;
        // Public capability/challenge requests must never queue behind a stalled health probe.
        if (!healthSlot.tryAcquire()) throw unavailable();
        try {
            if (cachedReady(config)) return;
            JsonNode response = call(base, "/health", null);
            if (!response.path("ready").isBoolean() || !response.path("ready").booleanValue()
                    || !validVersion(response.path("modelVersion"))) throw unavailable();
            readiness = new Readiness(config, true, System.nanoTime() + TimeUnit.SECONDS.toNanos(3));
        } catch (FaceException ex) {
            readiness = new Readiness(config, false, System.nanoTime() + TimeUnit.SECONDS.toNanos(1));
            throw ex;
        } finally { healthSlot.release(); }
    }

    private boolean cachedReady(String config) {
        Readiness cached = readiness;
        if (cached == null || !config.equals(cached.config()) || System.nanoTime() >= cached.until()) return false;
        if (!cached.available()) throw unavailable();
        return true;
    }

    public void requireLive(FaceImageQuality.Capture capture, JsonNode trustedFace) {
        URI base = configuredBase();
        if (!slots.tryAcquire()) throw new FaceException(503, "LIVENESS_BUSY", "活体检测繁忙，请稍后重试或使用密码登录");
        try {
            JsonNode box = trustedFace.path("box");
            for (String field : List.of("x_min", "y_min", "x_max", "y_max")) {
                if (!box.path(field).isIntegralNumber() || !box.path(field).canConvertToInt()) throw invalid();
            }
            int x = box.path("x_min").intValue(), y = box.path("y_min").intValue();
            int right = box.path("x_max").intValue(), bottom = box.path("y_max").intValue();
            if (x < 0 || y < 0 || right <= x || bottom <= y || right > capture.image().getWidth()
                    || bottom > capture.image().getHeight()) throw invalid();
            JsonNode result = call(base, "/check", Map.of("image", Base64.getEncoder().encodeToString(capture.jpeg()),
                    "box", Map.of("x", x, "y", y, "width", right - x, "height", bottom - y)));
            JsonNode scores = result.path("modelScores");
            if (!validVersion(result.path("modelVersion")) || !scores.isArray() || scores.size() != 2
                    || !result.path("label").isTextual() || !List.of("live", "spoof").contains(result.path("label").textValue())) throw invalid();
            double first = score(scores.get(0)), second = score(scores.get(1)), average = score(result.path("liveScore"));
            if (Math.abs(average - (first + second) / 2) > 0.000001) throw invalid();
            if (!"live".equals(result.path("label").textValue()) || first < properties.getLivenessThreshold()
                    || second < properties.getLivenessThreshold()) {
                throw new FaceException(401, "LIVENESS_REJECTED", "活体检测未通过，请本人正视镜头重新采集，或使用密码登录");
            }
        } finally { slots.release(); }
    }

    private boolean validVersion(JsonNode value) {
        return value.isTextual() && MODEL_VERSION.equals(value.textValue());
    }

    private double score(JsonNode value) {
        if (!value.isNumber()) throw invalid();
        double result = value.doubleValue();
        if (!Double.isFinite(result) || result < 0 || result > 1) throw invalid();
        return result;
    }

    private JsonNode call(URI base, String path, Object body) {
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            var builder = HttpRequest.newBuilder(base.resolve(path))
                    .timeout(Duration.ofSeconds(properties.getLivenessTimeoutSeconds()))
                    .header("X-API-Key", properties.getLivenessApiKey()).header("Accept", "application/json");
            if (body != null) builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            pending = http.sendAsync(builder.build(), ignored -> new BoundedBody());
            // Explicit end-to-end deadline covers headers AND a stalled or oversized response body.
            var response = pending.get(properties.getLivenessTimeoutSeconds(), TimeUnit.SECONDS);
            if (response.statusCode() != 200) throw unavailable();
            JsonNode parsed = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(response.body());
            if (parsed == null || !parsed.isObject()) throw invalid();
            return parsed;
        } catch (FaceException ex) {
            readiness = null; throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt(); readiness = null; throw unavailable();
        } catch (Exception ex) {
            readiness = null; throw unavailable();
        } finally { if (pending != null && !pending.isDone()) pending.cancel(true); }
    }

    private static FaceException unavailable() {
        return new FaceException(503, "LIVENESS_UNAVAILABLE", "本地活体检测尚未就绪或连接超时，请使用密码登录");
    }
    private static FaceException invalid() {
        return new FaceException(503, "LIVENESS_INVALID_RESPONSE", "活体检测返回异常，请使用密码登录或联系管理员");
    }

    /** Bound network buffering before JSON parsing. No image/response bodies are logged or persisted. */
    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        @Override public CompletionStage<byte[]> getBody() { return body; }
        @Override public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        @Override public void onNext(List<ByteBuffer> chunks) {
            for (ByteBuffer chunk : chunks) {
                if (chunk.remaining() > 8192 - bytes.size()) { subscription.cancel(); body.completeExceptionally(invalid()); return; }
                byte[] part = new byte[chunk.remaining()]; chunk.get(part); bytes.writeBytes(part);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { body.completeExceptionally(error); }
        @Override public void onComplete() { body.complete(bytes.toByteArray()); }
    }
}
