package dev.pvpai.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.pvpai.client.PvpAiClient;
import dev.pvpai.utils.FileUtil;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static AiConfig cfg = new AiConfig();

    public static final List<String> STYLES = Arrays.asList("AUTO", "SWORD", "AXE", "MACE", "SPEAR", "CRIT", "SHIELD", "CRYSTAL");
    public static final List<String> TARGET_PREFS = Arrays.asList("NEAREST", "LOWEST_HEALTH", "HIGHEST_THREAT", "LAST_ATTACKER");
    public static final List<String> MOVEMENT = Arrays.asList("ADAPTIVE", "AGGRESSIVE", "KITING");
    public static final List<String> HEAL_PRIO = Arrays.asList("GAPPLE_FIRST", "POTION_FIRST", "EGAPPLE_FIRST");

    private ConfigManager() {}

    public static AiConfig get() { return cfg; }

    public static Path dir() { return FabricLoader.getInstance().getConfigDir().resolve("pvpai"); }

    public static void load() {
        Path f = dir().resolve("config.json");
        try {
            if (Files.exists(f)) {
                AiConfig c = GSON.fromJson(Files.readString(f), AiConfig.class);
                if (c != null) cfg = c;
            }
        } catch (Exception e) {
            PvpAiClient.LOG.warn("Config unreadable, keeping a backup and using defaults: {}", e.toString());
            try { Files.move(f, f.resolveSibling("config.json.corrupt"), java.nio.file.StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
            cfg = new AiConfig();
        }
        sanitize();
        cfg.aiEnabled = false; // never auto-start the bot on game launch
    }

    public static void save() {
        try {
            sanitize();
            FileUtil.writeAtomic(dir().resolve("config.json"), GSON.toJson(cfg));
        } catch (Exception e) {
            PvpAiClient.LOG.error("Failed to save config", e);
        }
    }

    public static boolean exportConfig() {
        try { FileUtil.writeAtomic(dir().resolve("config_export.json"), GSON.toJson(cfg)); return true; }
        catch (Exception e) { PvpAiClient.LOG.error("Export failed", e); return false; }
    }

    public static boolean importConfig() {
        try {
            Path f = dir().resolve("config_export.json");
            if (!Files.exists(f)) return false;
            AiConfig c = GSON.fromJson(Files.readString(f), AiConfig.class);
            if (c == null) return false;
            boolean en = cfg.aiEnabled;
            cfg = c; cfg.aiEnabled = en;
            sanitize(); save();
            return true;
        } catch (Exception e) { PvpAiClient.LOG.error("Import failed", e); return false; }
    }

    public static void reset() {
        boolean en = cfg.aiEnabled;
        cfg = new AiConfig();
        cfg.aiEnabled = en;
        save();
    }

    /** Clamp numbers and validate enum-like strings so a hand-edited file can't crash the AI. */
    private static void sanitize() {
        if (!STYLES.contains(cfg.combatStyle)) cfg.combatStyle = "AUTO";
        if (!TARGET_PREFS.contains(cfg.targetPreference)) cfg.targetPreference = "NEAREST";
        if (!MOVEMENT.contains(cfg.movementBehavior)) cfg.movementBehavior = "ADAPTIVE";
        if (!HEAL_PRIO.contains(cfg.healPriority)) cfg.healPriority = "GAPPLE_FIRST";
        cfg.aggression = clamp(cfg.aggression, 0, 100);
        cfg.defensiveness = clamp(cfg.defensiveness, 0, 100);
        cfg.strafeIntensity = clamp(cfg.strafeIntensity, 0, 100);
        cfg.retreatHealthPercent = clamp(cfg.retreatHealthPercent, 5, 80);
        cfg.healBelowPercent = clamp(cfg.healBelowPercent, 10, 95);
        cfg.decisionIntervalTicks = clamp(cfg.decisionIntervalTicks, 1, 20);
        cfg.preferredRange = Math.max(1.5, Math.min(4.5, cfg.preferredRange));
        cfg.maxTargetRange = Math.max(8, Math.min(96, cfg.maxTargetRange));
        if (cfg.ignoredNames == null) cfg.ignoredNames = new java.util.ArrayList<>();
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
