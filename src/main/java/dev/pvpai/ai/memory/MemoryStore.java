package dev.pvpai.ai.memory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.pvpai.client.PvpAiClient;
import dev.pvpai.config.ConfigManager;
import dev.pvpai.utils.FileUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Persistent learning database (JSON in config/pvpai/memory.json). */
public final class MemoryStore {
    public static final class Data {
        public Map<String, OpponentProfile> profiles = new HashMap<>();
        public Map<String, StrategyStat> global = new HashMap<>();
        public List<Encounter> history = new ArrayList<>();
        public int total, wins, losses;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_HISTORY = 300;
    private static Data data = new Data();
    /** Profiles used while "opponent memory" is off: live for the session only, never written to disk. */
    private static final Map<String, OpponentProfile> session = new HashMap<>();
    private static boolean dirty;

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
            PvpAiClient.LOG.warn("Memory unreadable, backing up and starting fresh: {}", e.toString());
            try { Files.move(f, f.resolveSibling("memory.json.corrupt"), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
            data = new Data();
        }
        if (data.profiles == null) data.profiles = new HashMap<>();
        if (data.global == null) data.global = new HashMap<>();
        if (data.history == null) data.history = new ArrayList<>();
    }

    public static void saveIfDirty() { if (dirty) save(); }

    public static void save() {
        try {
            FileUtil.writeAtomic(ConfigManager.dir().resolve("memory.json"), GSON.toJson(data));
            dirty = false;
        } catch (Exception e) {
            PvpAiClient.LOG.error("Failed to save memory", e);
        }
    }

    public static OpponentProfile profile(String name) {
        String key = name.toLowerCase(Locale.ROOT);
        if (ConfigManager.get().opponentMemory) {
            return data.profiles.computeIfAbsent(key, k -> new OpponentProfile(name));
        }
        return session.computeIfAbsent(key, k -> new OpponentProfile(name));
    }

    public static StrategyStat global(String style) { return data.global.computeIfAbsent(style, k -> new StrategyStat()); }

    public static void addEncounter(Encounter e) {
        data.history.add(e);
        while (data.history.size() > MAX_HISTORY) data.history.remove(0);
        data.total++;
        if (e.outcome == Encounter.Outcome.WIN) data.wins++;
        else if (e.outcome == Encounter.Outcome.LOSS) data.losses++;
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
