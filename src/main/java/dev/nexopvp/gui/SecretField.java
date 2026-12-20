package dev.nexopvp.gui;

import dev.nexopvp.config.Secrets;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.function.Consumer;

/**
 * Text field for API keys. When not focused it shows only bullets plus the last 4 characters (so screenshots
 * and streams don't leak the key); when focused it shows the real text for pasting/editing. Masking works by
 * swapping the widget's own text, not by painting over it.
 */
public final class SecretField extends TextFieldWidget {
    private String real;
    private boolean internal;

    public SecretField(TextRenderer tr, int x, int y, int w, int h, Text label, String initial, Consumer<String> sink) {
        super(tr, x, y, w, h, label);
        this.real = initial == null ? "" : initial;
        setMaxLength(400);
        show();
        setChangedListener(s -> {
            if (internal) return;
            real = s;
            sink.accept(s);
        });
    }

    private void show() {
        internal = true;
        setText(isFocused() ? real : Secrets.mask(real));
        internal = false;
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        show();
    }

    public String real() { return real; }
}
