package dev.nexopvp.ai.memory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.nexopvp.client.NexoPvPClient;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.utils.FileUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Persistent learning database (JSON in config/nexopvp/memory.json). */
public final class MemoryStore {
    public static final class Data {
        public Map<String, OpponentProfile> profiles = new HashMap<>();
        public Map<String, StrategyStat> global = new HashMap<>();
        public List<Encounter> history = new ArrayList<>();
        public int total, wins, losses;
        public int practiceTotal, practiceWins, practiceLosses;
        /** Online settings tuner state (null until auto-tune is first used). */
        public dev.nexopvp.ai.learning.ParamTuner.State tuner;
        /** Linear-Q weights per combat style (reinforcement learning). */
        public Map<String, double[]> rl = new HashMap<>();
        /** Weak warm-start priors from the self-play simulator, keyed "ARCHETYPE:STYLE". */
        public Map<String, Double> simPriors = new HashMap<>();
    }

    private static final Gson GSON = new GsonBuilder().create(); // compact: this file gets large and is saved on the game thread
    private static final int MAX_HISTORY = 300;
    private static Data data = new Data();
    /** Profiles used while "opponent memory" is off: live for the session only, never written to disk. */
    private static final Map<String, OpponentProfile> session = new HashMap<>();
    private static volatile boolean dirty;
    private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "nexopvp-save");
        t.setDaemon(true);
        return t;
    });

    private MemoryStore() {}

    public static Data data() { return data; }

    public static void load() {
        Path f = ConfigManager.dir().resolve("memory.json");
        try {
            if (Files.exists(f)) {
                Data d = GSON.fromJson(Files.readString(f), Data.class);
                if (d != null) data = d;
            }
        } catch (Exception e) {
            NexoPvPClient.LOG.warn("Memory unreadable, backing up and starting fresh: {}", e.toString());
            try { Files.move(f, f.resolveSibling("memory.json.corrupt"), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
            data = new Data();
        }
        if (data.profiles == null) data.profiles = new HashMap<>();
        if (data.global == null) data.global = new HashMap<>();
        if (data.history == null) data.history = new ArrayList<>();
        if (data.rl == null) data.rl = new HashMap<>();
        if (data.simPriors == null) data.simPriors = new HashMap<>();
    }

    public static void saveIfDirty() { if (dirty) save(); }

    public static void save() {
        try {
            Path f = ConfigManager.dir().resolve("memory.json");
            String json = GSON.toJson(data); // snapshot on the game thread; only the disk write moves off it
            dirty = false;
            IO.execute(() -> {
                try { FileUtil.writeAtomic(f, json); }
                catch (Exception e) { dirty = true; NexoPvPClient.LOG.error("Failed to write memory", e); }
            });
        } catch (Exception e) {
            NexoPvPClient.LOG.error("Failed to save memory", e);
        }
    }

    /** Wait for queued writes (game shutdown). */
    public static void flush() {
        try { IO.submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS); }
        catch (Exception e) { NexoPvPClient.LOG.warn("Memory write did not finish: {}", e.toString()); }
    }

    public static OpponentProfile profile(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (ConfigManager.get().opponentMemory) {
            OpponentProfile hit = data.profiles.get(key);
            if (hit != null) return hit;
            if (data.profiles.size() >= 250) { // cap growth: drop the least-met opponent
                data.profiles.values().stream().min(java.util.Comparator.comparingInt(o -> o.encounters))
                        .ifPresent(o -> data.profiles.values().remove(o));
            }
            OpponentProfile np = new OpponentProfile(name);
            data.profiles.put(key, np);
            return np;
        }
        return session.computeIfAbsent(key, k -> new OpponentProfile(name));
    }

    public static StrategyStat global(String style) { return data.global.computeIfAbsent(style, k -> new StrategyStat()); }

    public static void addEncounter(Encounter e) {
        data.history.add(e);
        while (data.history.size() > MAX_HISTORY) data.history.remove(0);
        if (e.practice) {
            data.practiceTotal++;
            if (e.outcome == Encounter.Outcome.WIN) data.practiceWins++;
            else if (e.outcome == Encounter.Outcome.LOSS) data.practiceLosses++;
        } else {
            data.total++;
            if (e.outcome == Encounter.Outcome.WIN) data.wins++;
            else if (e.outcome == Encounter.Outcome.LOSS) data.losses++;
        }
        dirty = true;
    }

    public static void markDirty() { dirty = true; }

    public static List<OpponentProfile> topOpponents(int n) {
        List<OpponentProfile> l = new ArrayList<>(data.profiles.values());
        l.sort((a, b) -> Integer.compare(b.encounters, a.encounters));
        return l.subList(0, Math.min(n, l.size()));
    }

    public static List<Encounter> recent(int n) {
        int s = Math.max(0, data.history.size() - n);
        List<Encounter> l = new ArrayList<>(data.history.subList(s, data.history.size()));
        Collections.reverse(l);
        return l;
    }

    public static void clearOpponents() { data.profiles.clear(); session.clear(); dirty = true; save(); }
    public static void clearAll() { data = new Data(); session.clear(); dirty = true; save(); }
}
