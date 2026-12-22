package dev.nexopvp.gui;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.targeting.TargetSelector;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;

import java.util.ArrayList;
import java.util.List;

/** Small in-game status overlay (state, style, target, predictions, loadout). */
public final class Hud {
    private Hud() {}

    public static void render(AiController ai, DrawContext g, RenderTickCounter tc) {
        AiConfig cfg = ConfigManager.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!cfg.hudEnabled || !cfg.aiEnabled || mc.player == null || mc.options.hudHidden || mc.currentScreen != null) return;
        List<String> lines = new ArrayList<>();
        lines.add("NexoPvP  " + ai.state + " / " + ai.style());
        var s = ai.sit;
        if (ai.target != null && s != null) {
            lines.add(String.format(java.util.Locale.ROOT, "Target %s  %.1f m  %.0f/%.0f hp", TargetSelector.nameOf(ai.target), s.dist, s.tHp, ai.target.getMaxHealth()));
            if (cfg.sequencePrediction) lines.add(String.format(java.util.Locale.ROOT, "Predicts swing %.0f%%  block %.0f%%  heal %.0f%%", s.pSwing * 100, s.pBlock * 100, s.pHeal * 100));
            if (s.others > 0) lines.add("Enemies nearby: " + (s.others + 1));
            if (s.tShieldDown) lines.add("Their shield is down");
        }
        lines.add(ai.loadout.summary());
        int w = 0;
        for (String l : lines) w = Math.max(w, mc.textRenderer.getWidth(l));
        int h = lines.size() * 10 + 6;
        int sw = g.getScaledWindowWidth(), sh = g.getScaledWindowHeight();
        int x = cfg.hudCorner.endsWith("RIGHT") ? sw - w - 10 : 4;
        int y = cfg.hudCorner.startsWith("BOTTOM") ? sh - h - 30 : 4;
        g.fill(x - 3, y - 3, x + w + 3, y + h - 3, 0x90000000);
        for (int i = 0; i < lines.size(); i++) g.drawTextWithShadow(mc.textRenderer, lines.get(i), x, y + i * 10, i == 0 ? 0xFF55FFFF : 0xFFFFFFFF);
    }
}
