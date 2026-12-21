package dev.nexopvp.tools;

import com.google.gson.Gson;
import dev.nexopvp.ai.memory.Encounter;
import dev.nexopvp.client.NexoPvPClient;
import dev.nexopvp.config.ConfigManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** A recorded fight: positions, health and decisions every 5 ticks. Stored as JSON in config/nexopvp/logs/replays. */
public final class Replay {
    public static final int EVERY = 5;           // ticks between frames
    private static final int MAX_FRAMES = 3000;  // 4 minutes
    private static final int KEEP = 40;          // newest replays kept on disk
    private static final Gson GSON = new Gson();

    public static final class Frame {
        public int t;
        public float me, tg;                     // health
        public float mx, mz, tx, tz, myaw, tyaw; // positions and facing
        public String style = "", state = "";
    }

    public String opponent = "", outcome = "", style = "";
    public double dealt, taken;
    public List<Frame> frames = new ArrayList<>();

    // ---- recording ----
    private static final List<Frame> live = new ArrayList<>();

    public static void add(Frame f) {
        if (live.size() < MAX_FRAMES) live.add(f);
    }

    public static void discard() { live.clear(); }

    /** Called when a fight ends. Fights under ~3 seconds are not worth keeping. */
    public static void finish(Encounter e) {
        try {
            if (live.size() >= 12) {
                Replay r = new Replay();
                r.opponent = e.opponent == null ? "" : e.opponent;
                r.outcome = String.valueOf(e.outcome);
                r.style = String.valueOf(e.dominantStyle);
                r.dealt = e.dealt; r.taken = e.taken;
                r.frames = new ArrayList<>(live);
                Path dir = dir();
                Files.createDirectories(dir);
                String name = Instant.now().toString().replace(':', '-').replaceAll("\\..*", "") + "_"
                        + r.opponent.replaceAll("[^A-Za-z0-9_-]", "") + "_" + r.outcome + ".json";
                Files.writeString(dir.resolve(name), GSON.toJson(r));
                prune(dir);
            }
        } catch (Exception ex) {
            NexoPvPClient.LOG.warn("Replay save failed: {}", ex.toString());
        } finally {
            live.clear();
        }
    }

    // ---- files ----
    private static Path dir() { return ConfigManager.dir().resolve("logs").resolve("replays"); }

    /** Newest first. */
    public static List<Path> list() {
        try (Stream<Path> s = Files.list(dir())) {
            return s.filter(p -> p.toString().endsWith(".json")).sorted(Comparator.comparing(Path::toString).reversed()).toList();
        } catch (Exception e) { return List.of(); }
    }

    public static Replay load(Path p) {
        try { return GSON.fromJson(Files.readString(p), Replay.class); }
        catch (Exception e) { return null; }
    }

    private static void prune(Path dir) {
        List<Path> all = list();
        for (int i = KEEP; i < all.size(); i++) {
            try { Files.deleteIfExists(all.get(i)); } catch (Exception ignored) {}
        }
    }
}
