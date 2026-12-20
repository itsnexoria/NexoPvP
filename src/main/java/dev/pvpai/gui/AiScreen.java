package dev.pvpai.gui;

import dev.pvpai.ai.AiController;
import dev.pvpai.ai.AiState;
import dev.pvpai.ai.memory.Encounter;
import dev.pvpai.ai.memory.MemoryStore;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.ai.memory.StrategyStat;
import dev.pvpai.config.AiConfig;
import dev.pvpai.config.ConfigManager;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * F6 control panel. Six tabs; every widget reads from and writes to AiConfig directly, and the
 * config is saved when the panel closes. The dashboard and intelligence tabs are live read-outs.
 */
public final class AiScreen extends Screen {
    private static final String[] TABS = {"Dashboard", "Combat", "Movement", "Survival", "Intelligence", "Advanced"};
    private static int selectedTab = 0;

    private static final int PANEL = 0xE0101418, EDGE = 0xFF2A3440, ACCENT = 0xFF3FB6A8, TEXT = 0xFFE6EDF3, DIM = 0xFF8B98A5;
    private static final int GOOD = 0xFF4CD27A, BAD = 0xFFE5534B, WARN = 0xFFE3B341;

    private final AiController ai;
    private int left, top, pw, ph, colW, slot;
    private String status = "";
    private boolean confirmWipe;
    private TextFieldWidget ignoreField;

    public AiScreen(AiController ai) {
        super(Text.literal("PvP AI Control Panel"));
        this.ai = ai;
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    protected void init() {
        pw = Math.min(420, width - 16);
        ph = Math.min(290, height - 16);
        left = (width - pw) / 2;
        top = (height - ph) / 2;
        colW = (pw - 32) / 2;
        slot = 0;
        confirmWipe = false;

        int tw = (pw - 16) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            ButtonWidget b = ButtonWidget.builder(Text.literal(TABS[i]), btn -> { selectedTab = idx; status = ""; clearAndInit(); })
                    .dimensions(left + 8 + i * tw, top + 8, tw - 2, 18).build();
            b.active = i != selectedTab;
            addDrawableChild(b);
        }

        switch (selectedTab) {
            case 0 -> buildDashboard();
            case 1 -> buildCombat();
            case 2 -> buildMovement();
            case 3 -> buildSurvival();
            case 4 -> buildIntelligence();
            case 5 -> buildAdvanced();
        }
    }

    @Override
    public void removed() {
        ConfigManager.save();
        MemoryStore.saveIfDirty();
    }

    // ---------- layout helpers ----------

    private int cx() { return left + 12 + (slot % 2) * (colW + 8); }
    private int cy() { return top + 38 + (slot / 2) * 24; }
    private void nextRow() { if (slot % 2 == 1) slot++; }

    private void toggle(String label, BooleanSupplier get, Consumer<Boolean> set) {
        int x = cx(), y = cy(); slot++;
        addDrawableChild(ButtonWidget.builder(txtToggle(label, get.getAsBoolean()), b -> {
            set.accept(!get.getAsBoolean());
            b.setMessage(txtToggle(label, get.getAsBoolean()));
        }).dimensions(x, y, colW, 20).build());
    }

    private Text txtToggle(String label, boolean on) { return Text.literal(label + ": " + (on ? "ON" : "OFF")); }

    private void cycle(String label, List<String> options, Supplier<String> get, Consumer<String> set) {
        int x = cx(), y = cy(); slot++;
        addDrawableChild(ButtonWidget.builder(Text.literal(label + ": " + get.get()), b -> {
            int i = (options.indexOf(get.get()) + 1) % options.size();
            set.accept(options.get(i));
            b.setMessage(Text.literal(label + ": " + get.get()));
        }).dimensions(x, y, colW, 20).build());
    }

    private void slider(String label, String unit, double min, double max, double step, double cur, Consumer<Double> set) {
        int x = cx(), y = cy(); slot++;
        addDrawableChild(new ConfigSlider(x, y, colW, 20, label, unit, min, max, step, cur, set));
    }

    private void button(String label, Runnable action) {
        int x = cx(), y = cy(); slot++;
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run()).dimensions(x, y, colW, 20).build());
    }

    private AiConfig c() { return ConfigManager.get(); }

    // ---------- tabs ----------

    private void buildDashboard() {
        slot = 0;
        int y = top + ph - 30;
        addDrawableChild(ButtonWidget.builder(Text.literal(ai.isEnabled() ? "Disable AI" : "Enable AI"), b -> {
            ai.toggle();
            clearAndInit();
        }).dimensions(left + 12, y, pw - 24, 20).build());
    }

    private void buildCombat() {
        toggle("Autonomous combat", () -> c().autonomousCombat, v -> c().autonomousCombat = v);
        cycle("Style", ConfigManager.STYLES, () -> c().combatStyle, v -> c().combatStyle = v);
        cycle("Target", ConfigManager.TARGET_PREFS, () -> c().targetPreference, v -> c().targetPreference = v);
        toggle("Strategy switching", () -> c().strategySwitching, v -> c().strategySwitching = v);
        slider("Aggression", "", 0, 100, 1, c().aggression, v -> c().aggression = v.intValue());
        slider("Defensiveness", "", 0, 100, 1, c().defensiveness, v -> c().defensiveness = v.intValue());
        slider("Preferred range", " b", 1.5, 4.5, 0.1, c().preferredRange, v -> c().preferredRange = v);
        slider("Max target range", " b", 8, 96, 1, c().maxTargetRange, v -> c().maxTargetRange = v);
        toggle("Skip teammates", () -> c().skipTeammates, v -> c().skipTeammates = v);
        toggle("Skip creative", () -> c().skipCreative, v -> c().skipCreative = v);

        ignoreField = new TextFieldWidget(textRenderer, left + 12, cy() + 2, pw - 24, 18, Text.literal("Ignored players"));
        ignoreField.setMaxLength(200);
        ignoreField.setText(String.join(", ", c().ignoredNames));
        ignoreField.setChangedListener(s -> {
            List<String> l = new ArrayList<>();
            for (String n : s.split(",")) if (!n.trim().isEmpty()) l.add(n.trim());
            c().ignoredNames = l;
        });
        addDrawableChild(ignoreField);
    }

    private void buildMovement() {
        cycle("Behavior", ConfigManager.MOVEMENT, () -> c().movementBehavior, v -> c().movementBehavior = v);
        toggle("Strafing", () -> c().strafe, v -> c().strafe = v);
        slider("Strafe intensity", "", 0, 100, 1, c().strafeIntensity, v -> c().strafeIntensity = v.intValue());
        toggle("Bunny hop", () -> c().bunnyHop, v -> c().bunnyHop = v);
        toggle("Pursue fleeing", () -> c().pursueFleeing, v -> c().pursueFleeing = v);
        slider("Retreat below", "% HP", 5, 80, 1, c().retreatHealthPercent, v -> c().retreatHealthPercent = v.intValue());
        toggle("Avoid hazards", () -> c().avoidHazards, v -> c().avoidHazards = v);
    }

    private void buildSurvival() {
        toggle("Auto heal", () -> c().autoHeal, v -> c().autoHeal = v);
        slider("Heal below", "% HP", 10, 95, 1, c().healBelowPercent, v -> c().healBelowPercent = v.intValue());
        cycle("Heal priority", ConfigManager.HEAL_PRIO, () -> c().healPriority, v -> c().healPriority = v);
        toggle("Resource saving", () -> c().resourceSaving, v -> c().resourceSaving = v);
        toggle("Auto pearl", () -> c().autoPearl, v -> c().autoPearl = v);
        toggle("Auto totem", () -> c().autoTotem, v -> c().autoTotem = v);
        toggle("Auto shield", () -> c().autoShield, v -> c().autoShield = v);
        toggle("Auto armor", () -> c().autoArmor, v -> c().autoArmor = v);
        toggle("Auto eat", () -> c().autoEat, v -> c().autoEat = v);
    }

    private void buildIntelligence() {
        toggle("Adaptive learning", () -> c().adaptiveLearning, v -> c().adaptiveLearning = v);
        toggle("Opponent memory", () -> c().opponentMemory, v -> c().opponentMemory = v);
        toggle("Strategy adaptation", () -> c().strategyAdaptation, v -> c().strategyAdaptation = v);
        button("Clear opponent memory", () -> { MemoryStore.clearOpponents(); status = "Opponent profiles cleared"; });
        int y = top + ph - 30;
        addDrawableChild(ButtonWidget.builder(Text.literal(confirmWipe ? "Click again to WIPE ALL learning data" : "Reset all learning data"), b -> {
            if (!confirmWipe) { confirmWipe = true; b.setMessage(Text.literal("Click again to WIPE ALL learning data")); }
            else { MemoryStore.clearAll(); confirmWipe = false; status = "All learning data wiped"; clearAndInit(); }
        }).dimensions(left + 12, y, pw - 24, 20).build());
    }

    private void buildAdvanced() {
        slider("Decision interval", " ticks", 1, 20, 1, c().decisionIntervalTicks, v -> c().decisionIntervalTicks = v.intValue());
        toggle("Debug mode", () -> c().debug, v -> c().debug = v);
        toggle("Low performance", () -> c().lowPerformance, v -> c().lowPerformance = v);
        button("Export config", () -> status = ConfigManager.exportConfig() ? "Exported to config/pvpai/config_export.json" : "Export failed");
        button("Import config", () -> { status = ConfigManager.importConfig() ? "Imported from config_export.json" : "Import failed (file missing/invalid)"; clearAndInit(); });
        button("Reset settings", () -> { ConfigManager.reset(); status = "Settings reset to defaults"; clearAndInit(); });
    }

    // ---------- rendering ----------

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.renderBackground(ctx, mouseX, mouseY, delta);
        ctx.fill(left - 1, top - 1, left + pw + 1, top + ph + 1, EDGE);
        ctx.fill(left, top, left + pw, top + ph, PANEL);
        ctx.fill(left, top + 30, left + pw, top + 31, ACCENT);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        switch (selectedTab) {
            case 0 -> drawDashboard(ctx);
            case 4 -> drawIntelligence(ctx);
        }
        if (!status.isEmpty()) line(ctx, status, left + 12, top + ph - 12, WARN);
    }

    private void line(DrawContext ctx, String s, int x, int y, int color) {
        ctx.drawTextWithShadow(textRenderer, Text.literal(s), x, y, color);
    }

    private void drawDashboard(DrawContext ctx) {
        int x = left + 14, y = top + 40;
        var p = client.player;
        boolean on = ai.isEnabled();
        ctx.fill(x, y + 1, x + 8, y + 9, on ? GOOD : BAD);
        line(ctx, on ? "AI ENABLED" : "AI DISABLED", x + 14, y, on ? GOOD : BAD);
        y += 16;
        line(ctx, "State: " + ai.state + (ai.state == AiState.RETREATING ? "  (low health)" : ""), x, y, TEXT); y += 12;
        line(ctx, "Target: " + (ai.target != null ? ai.target.getName().getString() + String.format("  (%.1f blocks)", ai.target.distanceTo(p)) : "none"), x, y, TEXT); y += 12;
        line(ctx, "Combat mode: " + ai.style() + (ConfigManager.get().combatStyle.equals("AUTO") ? " (auto)" : " (forced)"), x, y, TEXT); y += 12;
        if (p != null) {
            double hp = p.getHealth() + p.getAbsorptionAmount();
            double frac = hp / Math.max(1, p.getMaxHealth());
            line(ctx, String.format("Health: %.1f / %.0f", hp, p.getMaxHealth()), x, y, TEXT);
            int bx = x + 110;
            ctx.fill(bx, y + 1, bx + 100, y + 8, 0xFF22282F);
            ctx.fill(bx, y + 1, bx + (int) (100 * Math.min(1, frac)), y + 8, frac > 0.5 ? GOOD : frac > 0.25 ? WARN : BAD);
        }
        y += 14;
        if (ai.sit != null) {
            line(ctx, String.format("Threat %.0f%%   Risk %.0f%%   Their HP %.0f%%", ai.sit.threat * 100, ai.sit.risk * 100, ai.sit.tHpFrac * 100), x, y, DIM); y += 12;
        }
        line(ctx, "Decision: " + ai.decision.lastReason, x, y, DIM); y += 16;

        var d = MemoryStore.data();
        double wr = d.total == 0 ? 0 : 100.0 * d.wins / d.total;
        line(ctx, "Combat statistics", x, y, ACCENT); y += 12;
        line(ctx, String.format("Encounters %d   Wins %d   Losses %d   Win rate %.0f%%", d.total, d.wins, d.losses, wr), x, y, TEXT); y += 12;
        var cfg = ConfigManager.get();
        String learn = !cfg.adaptiveLearning ? "OFF (not recording)" : !cfg.strategyAdaptation ? "recording only (adaptation OFF)"
                : "ACTIVE" + (ai.tracker.active() ? " - encounter in progress" : "");
        line(ctx, "Learning: " + learn, x, y, cfg.adaptiveLearning && cfg.strategyAdaptation ? GOOD : WARN); y += 12;
        line(ctx, "Opponents remembered: " + d.profiles.size(), x, y, TEXT);
    }

    private void drawIntelligence(DrawContext ctx) {
        int x = left + 14, y = top + 38 + 2 * 24 + 8; // below the two button rows
        var d = MemoryStore.data();
        double wr = d.total == 0 ? 0 : 100.0 * d.wins / d.total;
        line(ctx, String.format("Encounters %d  |  W %d  L %d  |  %.0f%%", d.total, d.wins, d.losses, wr), x, y, TEXT); y += 12;

        // Best global style so far.
        String bestStyle = "-"; double bestMean = -9;
        for (var e : d.global.entrySet()) {
            StrategyStat s = e.getValue();
            if (s.pulls >= 1 && s.meanReward > bestMean) { bestMean = s.meanReward; bestStyle = e.getKey(); }
        }
        line(ctx, "Best style overall: " + bestStyle + (bestMean > -9 ? String.format(" (avg reward %.2f)", bestMean) : ""), x, y, DIM); y += 12;

        line(ctx, "Top opponents", x, y, ACCENT); y += 11;
        for (OpponentProfile p : MemoryStore.topOpponents(3)) {
            String fav = "-"; double fm = -9;
            for (var e : p.styles.entrySet()) if (e.getValue().pulls >= 0.5 && e.getValue().meanReward > fm) { fm = e.getValue().meanReward; fav = e.getKey(); }
            line(ctx, String.format("%s: %dW/%dL, best vs them: %s, heal+%.0f aggr%+.0f", p.name, p.wins, p.losses, fav, p.healBonus, p.aggressionBias), x, y, TEXT);
            y += 10;
        }
        line(ctx, "Recent fights", x, y, ACCENT); y += 11;
        for (Encounter e : MemoryStore.recent(3)) {
            String m = e.mistakes.isEmpty() ? "" : "  ! " + e.mistakes.get(0);
            line(ctx, String.format("%s vs %s [%s] %.0f/%.0f dmg%s", e.outcome, e.opponent, e.dominantStyle, e.dealt, e.taken, m), x, y, e.outcome == Encounter.Outcome.WIN ? GOOD : e.outcome == Encounter.Outcome.LOSS ? BAD : DIM);
            y += 10;
        }
    }
}
