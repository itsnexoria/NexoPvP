package dev.nexopvp.gui;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.function.Consumer;

/** Slider bound to a numeric config value. Dragging/keyboard logic is vanilla; painting is ours. */
public final class ConfigSlider extends SliderWidget {
    private final String label, unit;
    private final double min, max, step;
    private final Consumer<Double> onChange;
    private boolean ready;

    public ConfigSlider(int x, int y, int w, int h, String label, String unit, double min, double max, double step,
                        double current, Consumer<Double> onChange) {
        super(x, y, w, h, Text.literal(""), (current - min) / (max - min));
        this.label = label; this.unit = unit; this.min = min; this.max = max; this.step = step; this.onChange = onChange;
        this.ready = true; // the super constructor calls updateMessage() before our fields exist
        updateMessage();
    }

    private double actual() {
        double v = min + value * (max - min);
        return Math.round(v / step) * step;
    }

    public String valueText() {
        double v = actual();
        return (step >= 1 ? String.valueOf((int) v) : String.format("%.1f", v)) + unit;
    }

    @Override
    public void renderWidget(DrawContext g, int mx, int my, float delta) {
        int x = getX(), y = getY(), w = getWidth();
        int acc = Ui.accent();
        int knob = x + (int) Math.round(w * value);
        g.fill(x, y + 8, x + w, y + 10, Ui.TRACK);
        g.fill(x, y + 8, knob, y + 10, acc);
        Ui.rrect(g, knob - 3, y + 2, 6, 14, isHovered() ? 0xFFFFFFFF : 0xFFE2E8F0);
        Ui.text(g, valueText(), x + w + 10, y + 5, Ui.TEXT);
    }

    @Override
    protected void updateMessage() {
        if (!ready) return;
        setMessage(Text.literal(label + ": " + valueText()));
    }

    @Override
    protected void applyValue() {
        onChange.accept(actual());
    }
}
