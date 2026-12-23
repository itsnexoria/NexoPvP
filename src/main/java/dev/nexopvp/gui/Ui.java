package dev.nexopvp.gui;

import dev.nexopvp.config.ConfigManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Theme + self-painting widgets. Every control draws itself in renderWidget, so the look is independent of
 * the player's resource pack and there is no overlay/ordering trickery. Click handling and narration come
 * from vanilla ButtonWidget, so input behaviour is the standard, well-tested path.
 */
public final class Ui {
    private Ui() {}

    public static final int PANEL = 0xFF11161D, SIDEBAR = 0xFF0E1218, CARD = 0xFF171D26, CARD_HOVER = 0xFF1B222C,
            EDGE = 0xFF2A3340, CTRL = 0xFF1F2733, TRACK = 0xFF2A3340, TEXT = 0xFFE6EDF3, DIM = 0xFF8B98A5,
            GOOD = 0xFF4ADE80, BAD = 0xFFF87171, WARN = 0xFFFBBF24;

    public static int accent() {
        return switch (ConfigManager.get().uiAccent) {
            case "BLUE" -> 0xFF4C8DFF;
            case "PURPLE" -> 0xFFA78BFA;
            case "ORANGE" -> 0xFFFB923C;
            case "RED" -> 0xFFF87171;
            case "GREEN" -> 0xFF4ADE80;
            default -> 0xFF2DD4BF;
        };
    }

    public static TextRenderer tr() { return MinecraftClient.getInstance().textRenderer; }

    public static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** Rectangle with chamfered corners. */
    public static void rrect(DrawContext g, int x, int y, int w, int h, int c) {
        g.fill(x + 1, y, x + w - 1, y + h, c);
        g.fill(x, y + 1, x + w, y + h - 1, c);
    }

    public static void card(DrawContext g, int x, int y, int w, int h, int fill) {
        rrect(g, x, y, w, h, EDGE);
        rrect(g, x + 1, y + 1, w - 2, h - 2, fill);
    }

    public static void text(DrawContext g, String s, int x, int y, int c) { g.drawTextWithShadow(tr(), Text.literal(s), x, y, c); }
    public static void textR(DrawContext g, String s, int xRight, int y, int c) { text(g, s, xRight - tr().getWidth(s), y, c); }
    public static void textC(DrawContext g, String s, int xCenter, int y, int c) { text(g, s, xCenter - tr().getWidth(s) / 2, y, c); }

    public static void bar(DrawContext g, int x, int y, int w, int h, double frac, int color) {
        g.fill(x, y, x + w, y + h, TRACK);
        int fw = (int) Math.round(w * Math.max(0, Math.min(1, frac)));
        if (fw > 0) g.fill(x, y, x + fw, y + h, color);
    }

    public static String pretty(String s) {
        if (s.isEmpty()) return s;
        String t = s.replace('_', ' ').toLowerCase();
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }

    // ------------------------------------------------------------------ widgets

    public abstract static class Base extends ButtonWidget {
        protected Base(ButtonWidget.PressAction act) { super(0, 0, 20, 18, net.minecraft.text.Text.literal(""), act, DEFAULT_NARRATION_SUPPLIER); }

        @Override
        public void drawIcon(DrawContext g, int mx, int my, float delta) { paint(g, isHovered()); }

        protected abstract void paint(DrawContext g, boolean hovered);
    }

    /** Pill switch with an animated knob. */
    public static final class Toggle extends Base {
        private final BooleanSupplier on;
        private float anim = -1;

        public Toggle(BooleanSupplier on, Runnable press) { super(b -> press.run()); this.on = on; }

        @Override
        protected void paint(DrawContext g, boolean hov) {
            float target = on.getAsBoolean() ? 1f : 0f;
            if (anim < 0) anim = target;
            anim += (target - anim) * 0.35f;
            int x = getX(), y = getY();
            rrect(g, x, y, 38, 18, mix(hov ? 0xFF354152 : TRACK, accent(), anim));
            rrect(g, x + 2 + Math.round(anim * 20), y + 2, 14, 14, 0xFFF1F5F9);
        }
    }

    /** Flat button. */
    public static final class Btn extends Base {
        private final Supplier<String> label;
        private final boolean danger;

        public Btn(Supplier<String> label, boolean danger, Runnable press) { super(b -> press.run()); this.label = label; this.danger = danger; }

        @Override
        protected void paint(DrawContext g, boolean hov) {
            int base = danger ? 0xFF4A1D1D : CTRL;
            int bg = hov ? mix(base, danger ? BAD : accent(), 0.35f) : base;
            rrect(g, getX(), getY(), getWidth(), getHeight(), bg);
            textC(g, tr().trimToWidth(label.get(), getWidth() - 8), getX() + getWidth() / 2, getY() + 5, TEXT);
        }
    }

    /** One option of a segmented selector. */
    public static final class Chip extends Base {
        private final String label;
        private final BooleanSupplier selected;

        public Chip(String label, BooleanSupplier selected, Runnable press) { super(b -> press.run()); this.label = label; this.selected = selected; }

        @Override
        protected void paint(DrawContext g, boolean hov) {
            boolean sel = selected.getAsBoolean();
            int bg = sel ? accent() : hov ? mix(CTRL, accent(), 0.3f) : CTRL;
            rrect(g, getX(), getY(), getWidth(), getHeight(), bg);
            textC(g, tr().trimToWidth(label, getWidth() - 6), getX() + getWidth() / 2, getY() + 5, sel ? 0xFF0B0F14 : TEXT);
        }
    }

    /** Sidebar tab. */
    public static final class TabBtn extends Base {
        private final String title;
        private final BooleanSupplier selected;

        public TabBtn(String title, BooleanSupplier selected, Runnable press) { super(b -> press.run()); this.title = title; this.selected = selected; }

        @Override
        protected void paint(DrawContext g, boolean hov) {
            boolean sel = selected.getAsBoolean();
            int bg = sel ? mix(CARD, accent(), 0.22f) : hov ? CARD_HOVER : SIDEBAR;
            rrect(g, getX(), getY(), getWidth(), getHeight(), bg);
            if (sel) g.fill(getX(), getY() + 4, getX() + 2, getY() + getHeight() - 4, accent());
            text(g, title, getX() + 10, getY() + (getHeight() - 8) / 2, sel ? TEXT : DIM);
        }
    }

    /** Header ON/OFF pill. */
    public static final class Pill extends Base {
        private final BooleanSupplier on;

        public Pill(BooleanSupplier on, Runnable press) { super(b -> press.run()); this.on = on; }

        @Override
        protected void paint(DrawContext g, boolean hov) {
            boolean s = on.getAsBoolean();
            rrect(g, getX(), getY(), getWidth(), getHeight(), mix(CTRL, s ? GOOD : BAD, hov ? 0.5f : 0.3f));
            g.fill(getX() + 8, getY() + 7, getX() + 14, getY() + 13, s ? GOOD : BAD);
            text(g, s ? "AI ENABLED" : "AI DISABLED", getX() + 20, getY() + 6, TEXT);
        }
    }

    /** Invisible area that only exists to carry a tooltip. Added after real controls so it never steals clicks. */
    public static final class Hover extends Base {
        public Hover() { super(b -> {}); }

        @Override protected void paint(DrawContext g, boolean hov) {}

        public void place(int x, int y, int w, int h, boolean visible) {
            setX(x); setY(y); setWidth(w); setHeight(h);
            this.visible = visible;
            this.active = visible;
        }
    }
}
