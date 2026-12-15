package edu.devcheck.it;

import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.devcheck.ai.*;
import javax.swing.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static edu.devcheck.it.DraftEvaluationTest.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Only the explicit real profile mode can construct this one-use journal. */
final class EvaluationSession implements ModelClient {
    private static final Path RESULTS = Path.of("../evidence/M4/DEV-011/attempts");
    private final Path journal;
    private static final int INPUT_LIMIT = 8192, OUTPUT_LIMIT = 4096;
    private static final int RESERVE = 2 * INPUT_LIMIT + 8 * OUTPUT_LIMIT; // micro-CNY
    private final HttpClient http;
    private final char[] key;
    private int count, spent;
    private ObjectNode row;
    private boolean accounted;

    private EvaluationSession(HttpClient http, char[] key, Path journal) {
        this.journal = journal;
        this.http = http;
        this.key = key;
    }

    static boolean permitted(int count, long spent) {
        return count < 16 && spent >= 0 && spent <= 5_000_000 - RESERVE;
    }

    static void start(List<ModelTasks.Input> inputs) throws Exception {
        // A newly authorized replication must never overwrite or join the frozen batch.
        String run = System.getProperty("dc.eval.run", "");
        if (!run.isEmpty() && !run.matches("[a-zA-Z0-9_-]{1,48}"))
            throw new IllegalArgumentException("Invalid replication ID");
        Path destination = run.isEmpty() ? RESULTS : Path.of("../.devcheck-evaluation", run);
        if (System.getenv("CI") != null || Files.exists(destination))
            throw new IllegalStateException("No evaluation in CI or over an existing attempt journal");
        char[] key = prompt();
        try {
            if (key.length < 12 || !new String(key).matches("sk-[A-Za-z0-9_-]+"))
                throw new IllegalArgumentException("Cancelled or invalid key format");
            Files.createDirectories(destination.getParent());
            Files.createDirectory(destination);
            try (var http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                    .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()) {
                var session = new EvaluationSession(http, key, destination);
                for (var input : inputs) session.run(input);
            }
        } finally {
            Arrays.fill(key, '\0');
        }
    }

    private static char[] prompt() throws Exception {
        char[][] value = {new char[0]};
        SwingUtilities.invokeAndWait(() -> {
            var field = new JPasswordField(32);
            var pane = new JOptionPane(new Object[]{"DeepSeek API Key · 仅发送公开 10 题 + 6 次重复",
                    "最多 16 次、5 元。仅保留脱敏回答与用量，不保存密钥。",field},
                    JOptionPane.PLAIN_MESSAGE, JOptionPane.OK_CANCEL_OPTION);
            var window = pane.createDialog("DevCheck | DEV-011 真实评测");
            window.setAlwaysOnTop(true);
            window.setVisible(true);
            if (Integer.valueOf(JOptionPane.OK_OPTION).equals(pane.getValue())) value[0] = field.getPassword();
            field.setText("");
            window.dispose();
        });
        return value[0];
    }

    private void run(ModelTasks.Input input) throws Exception {
        if (!permitted(count, spent)) throw new IOException("Budget exhausted");
        Path file = journal.resolve("%02d.json".formatted(++count));
        row = JSON.createObjectNode().put("attempt",count).put("question",input.acId().substring(3))
                .put("first",count <= 10).put("started",Instant.now().toString())
                .put("manifest",MANIFEST).put("model",ChatClient.PROFILE).put("stream",false)
                .put("responseFormat","json_object").put("maxTokens",OUTPUT_LIMIT);
        Files.write(file, JSON.writeValueAsBytes(row), StandardOpenOption.CREATE_NEW);
        long start = System.nanoTime();
        accounted = false;
        try {
            var draft = new ModelTasks(this).draft(input, Instant.now().plusSeconds(60));
            row.put("result","REVIEW_REQUIRED").put("responseHash",draft.responseHash());
        } catch (Exception ex) {
            row.put("result", row.has("answer") ? "INVALID_DRAFT" : "REQUEST_FAILED");
        } finally {
            row.put("elapsedMs",(System.nanoTime()-start)/1_000_000).put("cumulativeMicroCny",spent);
            Files.write(file, JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(row));
            System.out.println("Recorded attempt " + count + " / 16: " + row.path("result").asText());
        }
        if (!accounted) throw new IOException("Missing usage or invalid provider response; stopped");
    }

    @Override public String generate(String system, String data, Instant deadline) throws Exception {
        byte[] payload = JSON.writeValueAsBytes(Map.of("model",ChatClient.PROFILE, "stream",false,
                "response_format",Map.of("type","json_object"), "max_tokens",OUTPUT_LIMIT,
                "messages",List.of(Map.of("role","system","content",system),Map.of("role","user","content",data))));
        if (payload.length + 512 > INPUT_LIMIT || row.has("templateHash"))
            throw new IOException("Oversize or duplicate");
        row.put("templateHash",digest(system.getBytes(UTF_8))).put("dataHash",digest(data.getBytes(UTF_8)));
        String secret = new String(key);
        var request = HttpRequest.newBuilder(URI.create("https://api.deepseek.com/chat/completions"))
                .timeout(Duration.between(Instant.now(), deadline)).header("Authorization","Bearer " + secret)
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofByteArray(payload)).build();
        spent += RESERVE;
        var reply = http.send(request,HttpResponse.BodyHandlers.ofByteArray());
        row.put("http",reply.statusCode());
        if (reply.statusCode()!=200 || reply.body().length>262144) throw new IOException();
        var result = JSON.readTree(reply.body());
        String model = result.path("model").asText();
        String text = result.at("/choices/0/message/content").textValue();
        if (!model.matches("[a-zA-Z0-9._-]{1,100}") || model.contains(secret) || text==null
                || text.contains(secret) || text.matches("(?s).*sk-[a-zA-Z0-9_-]{16,}.*")) throw new IOException();
        row.put("servedModel",model).put("answer",text);
        int in = result.at("/usage/prompt_tokens").asInt(-1);
        int out = result.at("/usage/completion_tokens").asInt(-1);
        row.put("inputTokens",in).put("outputTokens",out);
        if (in<=0 || in>INPUT_LIMIT || out<0 || out>OUTPUT_LIMIT) throw new IOException();
        int cost = in * 2 + out * 8;
        spent += cost - RESERVE;
        row.put("upperMicroCny",cost);
        accounted = true;
        return text;
    }
}
