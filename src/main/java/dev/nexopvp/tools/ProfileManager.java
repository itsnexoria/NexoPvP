package dev.nexopvp.tools;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.utils.FileUtil;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Named config profiles (JSON in config/nexopvp/profiles). The API key is never part of a profile. */
public final class ProfileManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9 _-]{1,32}");
    public static final List<String> PRESETS = List.of("Sword duel", "Mace arena", "Crystal PvP", "Defensive tank", "Brutal");

    private ProfileManager() {}

    private static Path dir() { return ConfigManager.dir().resolve("profiles"); }
    public static boolean validName(String n) { return n != null && NAME.matcher(n.trim()).matches(); }

    public static List<String> list() {
        List<String> out = new ArrayList<>(PRESETS);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir(), "*.json")) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                n = n.substring(0, n.length() - 5);
                if (!out.contains(n)) out.add(n);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static boolean save(String name) {
        if (!validName(name) || PRESETS.stream().anyMatch(x -> x.equalsIgnoreCase(name.trim()))) return false; // presets would shadow it
        try {
            Files.createDirectories(dir());
            FileUtil.writeAtomic(dir().resolve(name.trim() + ".json"), GSON.toJson(ConfigManager.get()));
            return true;
        } catch (Exception e) { return false; }
    }

    public static boolean load(String name) {
        try {
            AiConfig c = preset(name);
            if (c == null && validName(name)) {
                Path f = dir().resolve(name.trim() + ".json");
                if (Files.exists(f)) c = GSON.fromJson(Files.readString(f), AiConfig.class);
            }
            if (c == null) return false;
            ConfigManager.replaceWith(c);
            return true;
        } catch (Exception e) { return false; }
    }

    /** Built-in presets: start from the current config so unrelated settings (UI, LLM, HUD) are kept. */
    static AiConfig preset(String name) {
        if (!PRESETS.contains(name)) return null;
        AiConfig c = GSON.fromJson(GSON.toJson(ConfigManager.get()), AiConfig.class);
        switch (name) {
            case "Sword duel" -> { c.combatStyle = "SWORD"; c.aggression = 60; c.movementBehavior = "ADAPTIVE"; c.autoShield = true; }
            case "Mace arena" -> { c.combatStyle = "MACE"; c.aggression = 75; c.movementBehavior = "AGGRESSIVE"; }
            case "Crystal PvP" -> { c.combatStyle = "CRYSTAL"; c.aggression = 70; c.autoTotem = true; }
            case "Defensive tank" -> { c.combatStyle = "AUTO"; c.aggression = 30; c.defensiveness = 80; c.healBelowPercent = 65; c.autoShield = true; c.movementBehavior = "KITING"; }
            case "Brutal" -> { c.combatStyle = "AUTO"; c.aggression = 90; c.defensiveness = 30; c.movementBehavior = "AGGRESSIVE"; c.autoHeal = true; }
            default -> {}
        }
        return c;
    }
}
