package dev.nexopvp.ai.llm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Minimal blocking client for two wire formats:
 *   ANTHROPIC - POST {base}/v1/messages (x-api-key)
 *   OPENAI / CUSTOM - POST {base}/chat/completions (Bearer) - works with OpenAI, OpenRouter, Ollama, LM Studio...
 * Always called from the advisor's background thread, never from the game tick.
 */
public final class LlmClient {
    public record Req(String provider, String model, String baseUrl, int timeoutSec, String key) {}

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    private LlmClient() {}

    public static String defaultBase(String provider) {
        return switch (provider) {
            case "ANTHROPIC" -> "https://api.anthropic.com";
            case "OPENAI" -> "https://api.openai.com/v1";
            case "GROQ" -> "https://api.groq.com/openai/v1";
            case "GEMINI" -> "https://generativelanguage.googleapis.com/v1beta/openai";
            default -> "";
        };
    }

    public static String complete(Req r, String system, String user, int maxTokens) throws Exception {
        String base = (r.baseUrl() == null || r.baseUrl().isBlank()) ? defaultBase(r.provider()) : r.baseUrl().trim();
        if (base.isEmpty()) throw new IllegalStateException("Base URL is required for the CUSTOM provider");
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        checkTransport(URI.create(base));

        boolean anthropic = r.provider().equals("ANTHROPIC");
        JsonObject body = new JsonObject();
        body.addProperty("model", r.model());
        JsonArray msgs = new JsonArray();
        HttpRequest.Builder rb;

        if (anthropic) {
            body.addProperty("max_tokens", maxTokens);
            body.addProperty("system", system);
            msgs.add(msg("user", user));
            body.add("messages", msgs);
            rb = HttpRequest.newBuilder(URI.create(base + "/v1/messages"))
                    .header("x-api-key", r.key())
                    .header("anthropic-version", "2023-06-01");
        } else {
            // OpenAI's newer models require max_completion_tokens; generic compatible servers want max_tokens.
            body.addProperty(r.provider().equals("OPENAI") ? "max_completion_tokens" : "max_tokens", maxTokens);
            if (r.provider().equals("GEMINI")) body.addProperty("reasoning_effort", "low"); // thinking tokens would eat the small reply budget
            msgs.add(msg("system", system));
            msgs.add(msg("user", user));
            body.add("messages", msgs);
            rb = HttpRequest.newBuilder(URI.create(base + "/chat/completions"));
            if (!r.key().isEmpty()) rb.header("Authorization", "Bearer " + r.key());
        }

        HttpRequest req = rb.timeout(Duration.ofSeconds(r.timeoutSec()))
                .header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() / 100 != 2) {
            throw new IOException("HTTP " + res.statusCode() + ": " + redact(truncate(res.body(), 200), r.key()));
        }
        JsonObject root = JsonParser.parseString(res.body()).getAsJsonObject();
        if (anthropic) {
            for (JsonElement el : root.getAsJsonArray("content")) {
                JsonObject b = el.getAsJsonObject();
                if (b.has("type") && b.get("type").getAsString().equals("text")) return b.get("text").getAsString();
            }
            throw new IOException("No text block in response");
        }
        JsonElement content = root.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content");
        if (content == null || content.isJsonNull()) throw new IOException("Empty reply (model returned no text; try a bigger token budget or another model)");
        return content.getAsString();
    }

    private static JsonObject msg(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }

    /** The key must never travel over plain HTTP to a remote host. Loopback/LAN (Ollama etc.) is allowed. */
    private static void checkTransport(URI u) {
        String scheme = u.getScheme() == null ? "" : u.getScheme();
        if (scheme.equals("https")) return;
        String h = u.getHost() == null ? "" : u.getHost();
        boolean ipv4 = h.matches("\\d{1,3}(\\.\\d{1,3}){3}"); // a literal address: "10.evil.com" must not count as LAN
        boolean local = h.equals("localhost") || h.equals("[::1]") || h.equals("::1")
                || (ipv4 && (h.startsWith("127.") || h.startsWith("10.") || h.startsWith("192.168.") || h.matches("172\\.(1[6-9]|2\\d|3[01])\\..*")));
        if (!(scheme.equals("http") && local)) throw new IllegalStateException("Refusing non-HTTPS endpoint for a remote host");
    }

    public static String redact(String s, String key) {
        if (s == null) return "";
        return key == null || key.length() < 6 ? s : s.replace(key, "***");
    }

    public static String truncate(String s, int n) { return s == null ? "" : s.length() <= n ? s : s.substring(0, n) + "..."; }
}
