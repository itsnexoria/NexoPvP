package dev.nexopvp.gui;

import dev.nexopvp.tools.Replay;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

import java.nio.file.Path;
import java.util.List;

/** Top-down playback of a recorded fight: both players' paths, facing, health and the AI's style/state. */
public final class ReplayScreen extends Screen {
    private final Screen parent;
    private List<Path> files = List.of();
    private Replay rep;
    private double pos;                 // current frame (fractional)
    private boolean playing = true;
    private int speed = 1;              // 1x, 2x, 4x
    private long last;
    private int cx, cy, cs;             // canvas

    public ReplayScreen(Screen parent) {
        super(Text.literal("NexoPvP replay"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        files = Replay.list();
        int y = 10;
        for (int i = 0; i < Math.min(14, files.size()); i++) {
            Path f = files.get(i);
            String raw = f.getFileName().toString().replace(".json", "");
            final String n = raw.length() > 26 ? raw.substring(5) : raw;
            Ui.Btn b = addDrawableChild(new Ui.Btn(() -> trim(n), false, () -> { rep = Replay.load(f); pos = 0; playing = true; last = System.nanoTime(); }));
            b.setPosition(8, y); b.setWidth(170);
            y += 20;
        }
        cx = 190; cy = 24;
        cs = Math.max(120, Math.min(height - 80, width - cx - 10));
        int by = cy + cs + 28;
        btn(() -> playing ? "Pause" : "Play", cx, by, 60, () -> { playing = !playing; last = System.nanoTime(); });
        btn(() -> "-1", cx + 64, by, 30, () -> { playing = false; pos = Math.max(0, pos - 1); });
        btn(() -> "+1", cx + 98, by, 30, () -> { playing = false; if (rep != null) pos = Math.min(rep.frames.size() - 1, pos + 1); });
        btn(() -> speed + "x", cx + 132, by, 40, () -> speed = speed >= 4 ? 1 : speed * 2);
        btn(() -> "Restart", cx + 176, by, 56, () -> { pos = 0; playing = true; last = System.nanoTime(); });
        btn(() -> "Back", cx + 236, by, 50, this::close);
    }

    private String trim(String s) { return textRenderer.trimToWidth(s, 160); }

    private void btn(java.util.function.Supplier<String> l, int x, int y, int w, Runnable r) {
        Ui.Btn b = addDrawableChild(new Ui.Btn(l, false, r));
        b.setPosition(x, y); b.setWidth(w);
    }

    @Override public boolean shouldPause() { return false; }

    @Override
    public void close() { MinecraftClient.getInstance().setScreen(parent); }

    @Override
    public void render(DrawContext g, int mx, int my, float delta) {
        g.fill(0, 0, width, height, 0xF0101418);
        g.fill(cx, cy, cx + cs, cy + cs, 0xFF1A2027);
        if (files.isEmpty()) {
            g.drawTextWithShadow(textRenderer, "No replays yet. Fight with 'Record replays' on (Advanced tab).", cx, cy + 10, 0xFFFFFFFF);
        } else if (rep == null || rep.frames.isEmpty()) {
            g.drawTextWithShadow(textRenderer, "Pick a fight on the left.", cx, cy + 10, 0xFFFFFFFF);
        } else {
            draw(g);
        }
        super.render(g, mx, my, delta);
    }

    private void draw(DrawContext g) {
        List<Replay.Frame> fr = rep.frames;
        long now = System.nanoTime();
        if (playing) {
            pos += (now - last) / 1e9 * speed / (Replay.EVERY / 20.0);
            if (pos >= fr.size() - 1) { pos = fr.size() - 1; playing = false; }
        }
        last = now;
        int cur = (int) Math.max(0, Math.min(fr.size() - 1, pos));

        float minX = 1e9f, maxX = -1e9f, minZ = 1e9f, maxZ = -1e9f;
        for (Replay.Frame f : fr) {
            minX = Math.min(minX, Math.min(f.mx, f.tx)); maxX = Math.max(maxX, Math.max(f.mx, f.tx));
            minZ = Math.min(minZ, Math.min(f.mz, f.tz)); maxZ = Math.max(maxZ, Math.max(f.mz, f.tz));
        }
        float range = Math.max(8f, Math.max(maxX - minX, maxZ - minZ)) + 4f;
        float scale = (cs - 16) / range;
        float ox = (minX + maxX) / 2f, oz = (minZ + maxZ) / 2f;

        for (int i = 0; i <= cur; i++) {
            Replay.Frame f = fr.get(i);
            int a = 0x60 + (int) (0x9F * (i / (float) Math.max(1, cur)));
            dot(g, f.mx, f.mz, ox, oz, scale, 1, (a << 24) | 0x55D8E8);
            dot(g, f.tx, f.tz, ox, oz, scale, 1, (a << 24) | 0xE86A5A);
        }
        Replay.Frame f = fr.get(cur);
        facing(g, f.mx, f.mz, f.myaw, ox, oz, scale, 0xFF55D8E8);
        facing(g, f.tx, f.tz, f.tyaw, ox, oz, scale, 0xFFE86A5A);
        dot(g, f.mx, f.mz, ox, oz, scale, 3, 0xFF55D8E8);
        dot(g, f.tx, f.tz, ox, oz, scale, 3, 0xFFE86A5A);

        // health bars and labels
        int bw = cs / 2 - 12;
        g.fill(cx + 6, cy + 6, cx + 6 + bw, cy + 12, 0xFF2A3038);
        g.fill(cx + 6, cy + 6, cx + 6 + (int) (bw * Math.max(0, Math.min(1, f.me / 20f))), cy + 12, 0xFF55D8E8);
        g.fill(cx + cs - 6 - bw, cy + 6, cx + cs - 6, cy + 12, 0xFF2A3038);
        g.fill(cx + cs - 6 - bw, cy + 6, cx + cs - 6 - bw + (int) (bw * Math.max(0, Math.min(1, f.tg / 20f))), cy + 12, 0xFFE86A5A);
        g.drawTextWithShadow(textRenderer, String.format(java.util.Locale.ROOT, "AI %.1f", f.me), cx + 6, cy + 14, 0xFF55D8E8);
        String tl = String.format(java.util.Locale.ROOT, "%s %.1f", rep.opponent, f.tg);
        g.drawTextWithShadow(textRenderer, tl, cx + cs - 6 - textRenderer.getWidth(tl), cy + 14, 0xFFE86A5A);

        g.drawTextWithShadow(textRenderer, String.format(java.util.Locale.ROOT, "%s vs %s: %s   dealt %.0f  taken %.0f", "AI", rep.opponent, rep.outcome, rep.dealt, rep.taken), cx, 8, 0xFFFFFFFF);
        double dist = Math.hypot(f.mx - f.tx, f.mz - f.tz);
        g.drawTextWithShadow(textRenderer, String.format(java.util.Locale.ROOT, "t=%.1fs  style %s  state %s  dist %.1f", f.t / 20.0, f.style, f.state, dist), cx, cy + cs + 8, 0xFFB8C0CC);
    }

    private void dot(DrawContext g, float x, float z, float ox, float oz, float scale, int r, int color) {
        int px = cx + cs / 2 + Math.round((x - ox) * scale), py = cy + cs / 2 + Math.round((z - oz) * scale);
        g.fill(px - r, py - r, px + r, py + r, color);
    }

    private void facing(DrawContext g, float x, float z, float yawDeg, float ox, float oz, float scale, int color) {
        double yaw = Math.toRadians(yawDeg);
        for (int i = 1; i <= 5; i++) {
            float fx = x + (float) (-Math.sin(yaw) * i * 0.35), fz = z + (float) (Math.cos(yaw) * i * 0.35);
            dot(g, fx, fz, ox, oz, scale, 0, color);
        }
    }
}
