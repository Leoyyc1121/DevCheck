package edu.devcheck.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

/** OpenAI-compatible transport. The only configurable endpoint is a local test double. */
public final class ChatClient implements ModelClient {
    public static final String PROFILE = "deepseek-flash";
    private static final URI ENDPOINT = URI.create("https://api.deepseek.com/chat/completions");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Semaphore SLOTS = new Semaphore(2);
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build();
    private final URI endpoint;
    private final String key;

    /** Safe to pass through the job boundary. Never retain provider bodies or HTTP headers. */
    public static final class Rejected extends IOException {
        private final int status;

        private Rejected(int status) {
            super("Model HTTP " + status);
            this.status = status;
        }

        public int status() { return status; }
    }

    public ChatClient(String key) { this(ENDPOINT, key); }

    private ChatClient(URI endpoint, String key) {
        if (key == null || !key.matches("[!-~]{1,2048}")) throw new IllegalArgumentException("Invalid model configuration");
        this.endpoint = endpoint;
        this.key = key;
    }

    public static ChatClient localTest(int port) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException();
        return new ChatClient(URI.create("http://127.0.0.1:" + port + "/chat/completions"), "test-only");
    }

    @Override public String generate(String instruction, String data, Instant deadline) throws Exception {
        if (!SLOTS.tryAcquire()) throw new IOException("Model busy");
        try {
            var body = JSON.writeValueAsBytes(Map.of("model", PROFILE, "stream", false,
                    "response_format", Map.of("type","json_object"), "messages", List.of(
                    Map.of("role","system","content", instruction), Map.of("role","user","content", data))));
            long ms = Math.min(30_000, Duration.between(Instant.now(),deadline).toMillis());
            if (ms <= 0) throw new TimeoutException();
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofMillis(ms))
                    .header("Authorization","Bearer " + key).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
            var future = HTTP.sendAsync(request, info -> new LimitedBody());
            HttpResponse<byte[]> response;
            try { response = future.get(ms,TimeUnit.MILLISECONDS); }
            finally { future.cancel(true); }
            if (response.statusCode()!=200) throw new Rejected(response.statusCode());
            var content = JSON.readTree(response.body()).at("/choices/0/message/content");
            if (!content.isTextual() || content.asText().contains(key)) throw new IOException();
            return content.textValue();
        } catch (InterruptedException | TimeoutException | Rejected e) {
            throw e;
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof HttpTimeoutException) throw new TimeoutException();
            throw new IOException("Model unavailable");
        } catch (Exception invalid) {
            throw new IOException("Model response unavailable");
        } finally {
            SLOTS.release();
        }
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long remaining = 256 * 1024;
        public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
        public void onSubscribe(Flow.Subscription s) { subscription=s; delegate.onSubscribe(s); }
        public void onNext(List<ByteBuffer> buffers) {
            for (var b : buffers) if ((remaining -= b.remaining()) < 0) {
                subscription.cancel();
                onError(new IOException("Response too large"));
                return;
            }
            delegate.onNext(buffers);
        }
        public void onComplete() { delegate.onComplete(); }
        public void onError(Throwable t) { delegate.onError(t); }
    }
}
