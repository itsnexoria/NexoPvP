package dev.pvpai.gui;

import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.function.Consumer;

/** Slider bound to a numeric config value; writes through on every change. */
public final class ConfigSlider extends SliderWidget {
    private final String label, unit;
    private final double min, max, step;
    private final Consumer<Double> onChange;
    private boolean ready;

    public ConfigSlider(int x, int y, int w, int h, String label, String unit, double min, double max, double step,
                        double current, Consumer<Double> onChange) {
        super(x, y, w, h, Text.empty(), (current - min) / (max - min));
        this.label = label; this.unit = unit; this.min = min; this.max = max; this.step = step; this.onChange = onChange;
        this.ready = true; // the super constructor calls updateMessage() before our fields exist
        updateMessage();
    }

    private double actual() {
        double v = min + value * (max - min);
        return Math.round(v / step) * step;
    }

    @Override
    protected void updateMessage() {
        if (!ready) return;
        double v = actual();
        String txt = step >= 1 ? String.valueOf((int) v) : String.format("%.1f", v);
        setMessage(Text.literal(label + ": " + txt + unit));
    }

    @Override
    protected void applyValue() {
        onChange.accept(actual());
    }
}
