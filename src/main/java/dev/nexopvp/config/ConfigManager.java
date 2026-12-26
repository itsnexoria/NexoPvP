package dev.nexopvp.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.nexopvp.client.NexoPvPClient;
import dev.nexopvp.utils.FileUtil;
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
    public static final List<String> CORNERS = Arrays.asList("TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT");
    public static final List<String> PROVIDERS = Arrays.asList("ANTHROPIC", "OPENAI", "GROQ", "GEMINI", "CUSTOM");
    public static final List<String> ACCENTS = Arrays.asList("TEAL", "BLUE", "PURPLE", "ORANGE", "RED", "GREEN");

    public static String defaultModel(String provider) {
        return switch (provider) { case "OPENAI" -> "gpt-4o-mini"; case "GROQ" -> "llama-3.3-70b-versatile"; case "GEMINI" -> "gemini-3.8-flash"; case "CUSTOM" -> "llama3.1"; default -> "claude-haiku-5-5"; };
    }

    private ConfigManager() {}

    public static AiConfig get() { return cfg; }

    public static Path dir() { return FabricLoader.getInstance().getConfigDir().resolve("nexopvp"); }

    /** One-time copy of data from the pre-rename config/pvpai folder so existing settings, key and learning survive. */
    private static void migrateOldData() {
        try {
            Path nd = dir();
            Path od = FabricLoader.getInstance().getConfigDir().resolve("pvpai");
            if (!Files.exists(nd) && Files.isDirectory(od)) {
                Files.createDirectories(nd);
                for (String f : new String[]{"config.json", "memory.json", "secrets.json"}) {
                    Path src = od.resolve(f);
                    if (Files.exists(src)) Files.copy(src, nd.resolve(f));
                }
                NexoPvPClient.LOG.info("Migrated data from config/pvpai to config/nexopvp");
            }
        } catch (Exception e) {
            NexoPvPClient.LOG.warn("Migration from config/pvpai failed: {}", e.toString());
        }
    }

    public static void load() {
        migrateOldData();
        Path f = dir().resolve("config.json");
        try {
            if (Files.exists(f)) {
                AiConfig c = GSON.fromJson(Files.readString(f), AiConfig.class);
                if (c != null) cfg = c;
            }
        } catch (Exception e) {
            NexoPvPClient.LOG.warn("Config unreadable, keeping a backup and using defaults: {}", e.toString());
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
            NexoPvPClient.LOG.error("Failed to save config", e);
        }
    }

    public static boolean exportConfig() {
        try { FileUtil.writeAtomic(dir().resolve("config_export.json"), GSON.toJson(cfg)); return true; }
        catch (Exception e) { NexoPvPClient.LOG.error("Export failed", e); return false; }
    }

    public static boolean importConfig() {
        try {
            Path f = dir().resolve("config_export.json");
            if (!Files.exists(f)) return false;
            AiConfig c = GSON.fromJson(Files.readString(f), AiConfig.class);
            if (c == null) return false;
            boolean en = cfg.aiEnabled;
            keepEndpoint(c);
            cfg = c; cfg.aiEnabled = en;
            sanitize(); save();
            return true;
        } catch (Exception e) { NexoPvPClient.LOG.error("Import failed", e); return false; }
    }

    /** Replace all settings with another config (profiles/presets), keeping the on/off state. */
    public static void replaceWith(AiConfig c) {
        boolean en = cfg.aiEnabled;
        keepEndpoint(c);
        cfg = c;
        cfg.aiEnabled = en;
        sanitize();
        save();
    }

    /** A shared profile must not be able to send your API key to someone else's server. */
    private static void keepEndpoint(AiConfig c) {
        c.llmProvider = cfg.llmProvider;
        c.llmBaseUrl = cfg.llmBaseUrl;
        c.llmModel = cfg.llmModel;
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
        cfg.aimSpeed = clamp(cfg.aimSpeed, 10, 90);
        cfg.pearlWindDelay = clamp(cfg.pearlWindDelay, 0, 5);
        cfg.wtapMaxTicks = clamp(cfg.wtapMaxTicks, 2, 12);
        cfg.crystalDelay = clamp(cfg.crystalDelay, 1, 10);
        cfg.obsidianDelay = clamp(cfg.obsidianDelay, 2, 20);
        cfg.anchorDelay = clamp(cfg.anchorDelay, 1, 10);
        cfg.spearCooldown = clamp(cfg.spearCooldown, 10, 100);
        cfg.healDelay = clamp(cfg.healDelay, 2, 40);
        cfg.slowFallCooldownSec = clamp(cfg.slowFallCooldownSec, 5, 30);
        if (!CORNERS.contains(cfg.hudCorner)) cfg.hudCorner = "TOP_LEFT";
        cfg.pathNodeBudget = clamp(cfg.pathNodeBudget, 100, 2000);
        cfg.practicePauseSec = clamp(cfg.practicePauseSec, 0, 30);
        if (cfg.practicePartners == null) cfg.practicePartners = new java.util.ArrayList<>();
        if (!ACCENTS.contains(cfg.uiAccent)) cfg.uiAccent = "TEAL";
        if (!PROVIDERS.contains(cfg.llmProvider)) cfg.llmProvider = "ANTHROPIC";
        if (cfg.llmModel == null || cfg.llmModel.isBlank()) cfg.llmModel = defaultModel(cfg.llmProvider);
        if (cfg.llmProvider.equals("GEMINI") && cfg.llmModel.equals("gemini-2.5-flash")) cfg.llmModel = defaultModel("GEMINI"); // old default
        if (cfg.llmBaseUrl == null) cfg.llmBaseUrl = "";
        cfg.llmIntervalSec = clamp(cfg.llmIntervalSec, 4, 60);
        cfg.llmMaxCallsPerHour = clamp(cfg.llmMaxCallsPerHour, 5, 1000);
        cfg.llmTimeoutSec = clamp(cfg.llmTimeoutSec, 4, 40);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
