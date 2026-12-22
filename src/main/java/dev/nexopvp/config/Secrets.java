package dev.nexopvp.config;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import dev.nexopvp.client.NexoPvPClient;
import dev.nexopvp.utils.FileUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * API key storage. The key is kept in config/nexopvp/secrets.json (owner-only permissions where the OS
 * supports it) and is NEVER written to config.json, config exports, logs, or the learning database.
 * If no key is stored, the NEXOPVP_API_KEY environment variable is used.
 */
public final class Secrets {
    private static final Gson GSON = new Gson();
    private static String key = "";

    private Secrets() {}

    private static Path file() { return ConfigManager.dir().resolve("secrets.json"); }

    public static void load() {
        try {
            if (Files.exists(file())) {
                JsonObject o = GSON.fromJson(Files.readString(file()), JsonObject.class);
                if (o != null && o.has("apiKey")) key = o.get("apiKey").getAsString().trim();
            }
        } catch (Exception e) {
            NexoPvPClient.LOG.warn("Could not read secrets file (key ignored)");
        }
    }

    public static void save() {
        try {
            JsonObject o = new JsonObject();
            o.addProperty("apiKey", key);
            Path f = file();
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("secrets.json.tmp");
            Files.deleteIfExists(tmp);
            try { Files.createFile(tmp, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))); }
            catch (UnsupportedOperationException ignored) { Files.createFile(tmp); } // non-POSIX filesystem: nothing to restrict
            Files.writeString(tmp, GSON.toJson(o)); // owner-only from the first byte, never world-readable
            Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            NexoPvPClient.LOG.error("Failed to save secrets");
        }
    }

    public static void set(String k) { key = k == null ? "" : k.trim(); }

    /** The key to use: stored key first, then environment variable. */
    public static String get() {
        if (!key.isEmpty()) return key;
        String env = System.getenv("NEXOPVP_API_KEY");
        return env == null ? "" : env.trim();
    }

    public static String stored() { return key; }
    public static boolean fromEnvOnly() { return key.isEmpty() && !get().isEmpty(); }

    /** Display form that never reveals more than the last 4 characters. */
    public static String mask(String k) {
        if (k == null || k.isEmpty()) return "";
        int n = k.length();
        return "\u2022".repeat(Math.min(24, Math.max(8, n - 4))) + (n > 8 ? k.substring(n - 4) : "");
    }
}
