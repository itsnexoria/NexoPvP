package dev.nexopvp.tools;

import dev.nexopvp.ai.memory.Encounter;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.client.NexoPvPClient;
import dev.nexopvp.config.ConfigManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;

/** Playtest tooling: one CSV row per finished fight and a diagnostics dump. Never contains the API key. */
public final class FightLogger {
    private FightLogger() {}

    private static String csv(String s) { return "\"" + (s == null ? "" : s.replace("\"", "'")) + "\""; }

    public static void fight(Encounter e, OpponentProfile p, String share) {
        if (!ConfigManager.get().logFights) return;
        try {
            Path dir = ConfigManager.dir().resolve("logs");
            Files.createDirectories(dir);
            Path f = dir.resolve("fights.csv");
            StringBuilder sb = new StringBuilder();
            if (Files.exists(f)) { // older logs lack the timeShare column: fix the header so columns line up
                String all = Files.readString(f);
                int nl = all.indexOf('\n');
                if (nl > 0 && !all.substring(0, nl).contains("timeShare")) {
                    Files.writeString(f, all.substring(0, nl).trim() + ",timeShare" + all.substring(nl));
                }
            }
            if (!Files.exists(f)) sb.append("time,opponent,outcome,style,seconds,dealt,taken,minHpPct,heals,pearls,attacks,practice,reward,mistakes,timeShare\n");
            sb.append(Instant.now()).append(',').append(csv(e.opponent)).append(',').append(e.outcome).append(',')
              .append(e.dominantStyle).append(',').append(e.ticks / 20).append(',')
              .append(String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.0f", e.dealt, e.taken, e.minHpFrac * 100)).append(',')
              .append(e.heals).append(',').append(e.pearls).append(',').append(e.attacks).append(',')
              .append(e.practice).append(',').append(String.format(java.util.Locale.ROOT, "%.2f", e.reward)).append(',')
              .append(csv(String.join("; ", e.mistakes))).append(',').append(csv(share)).append('\n');
            Files.writeString(f, sb.toString(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ex) {
            NexoPvPClient.LOG.warn("Fight log failed: {}", ex.toString());
        }
    }

    /** Writes recent decisions and the loadout to logs/diagnostics.txt. @return the path, or null on failure. */
    public static Path diagnostics(ArrayDeque<String> decisions, String loadout, String extra) {
        try {
            Path dir = ConfigManager.dir().resolve("logs");
            Files.createDirectories(dir);
            Path f = dir.resolve("diagnostics.txt");
            StringBuilder sb = new StringBuilder("NexoPvP diagnostics ").append(Instant.now()).append("\n\n")
                    .append("Loadout: ").append(loadout).append("\n").append(extra).append("\n\nRecent decisions:\n");
            for (String d : List.copyOf(decisions)) sb.append(d).append('\n');
            Files.writeString(f, sb.toString());
            return f;
        } catch (Exception ex) {
            NexoPvPClient.LOG.warn("Diagnostics export failed: {}", ex.toString());
            return null;
        }
    }
}
