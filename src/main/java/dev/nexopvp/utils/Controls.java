package dev.nexopvp.utils;

import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;

/**
 * The AI's desired input state for this tick. Subsystems write to these flags during the tick;
 * AiController resets them at the start of the tick and applies them to the key bindings once at the end.
 */
public final class Controls {
    private Controls() {}

    public static boolean forward, back, left, right, jump, sprint, sneak, use, attackOnce, attackHold;

    public static void reset() { forward = back = left = right = jump = sprint = sneak = use = attackOnce = attackHold = false; }

    private static int manualTicks;

    public static void apply(GameOptions o) {
        if (dev.nexopvp.config.ConfigManager.get().manualOverride && userMoving(o)) manualTicks = 10;
        boolean manual = manualTicks > 0;
        if (manual) { // the human has the legs: mirror the physical keys (aim and attacks stay with the AI)
            manualTicks--;
            forward = held(o.forwardKey); back = held(o.backKey); left = held(o.leftKey); right = held(o.rightKey);
            jump = held(o.jumpKey); sneak = held(o.sneakKey); sprint = held(o.sprintKey) || (sprint && forward);
        }
        o.forwardKey.setPressed(forward);
        o.backKey.setPressed(back);
        o.leftKey.setPressed(left);
        o.rightKey.setPressed(right);
        o.jumpKey.setPressed(jump);
        // While you steer, leave your own toggle-mode latches alone.
        if (!(manual && o.getSprintToggled().getValue())) set(o.sprintKey, sprint, o.getSprintToggled().getValue());
        if (!(manual && o.getSneakToggled().getValue())) set(o.sneakKey, sneak, o.getSneakToggled().getValue());
        o.useKey.setPressed(use);
        if (attackOnce) { // a real click: the game processes it (a jab with the held item) at the start of the next tick
            KeyBinding.onKeyPressed(net.minecraft.client.util.InputUtil.fromTranslationKey(o.attackKey.getBoundKeyTranslationKey()));
            o.attackKey.setPressed(true);
        } else {
            o.attackKey.setPressed(attackHold);
        }
    }

    private static void set(KeyBinding k, boolean want, boolean toggled) {
        if (!toggled) k.setPressed(want);
        else if (Rules.toggleNeedsPress(k.isPressed(), want)) k.setPressed(true);
    }

    private static boolean held(KeyBinding k) {
        var key = net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper.getBoundKeyOf(k);
        return key.getCategory() == net.minecraft.client.util.InputUtil.Type.KEYSYM
                && net.minecraft.client.util.InputUtil.isKeyPressed(net.minecraft.client.MinecraftClient.getInstance().getWindow(), key.getCode());
    }

    private static boolean userMoving(GameOptions o) {
        return net.minecraft.client.MinecraftClient.getInstance().currentScreen == null // typing in our panel is not walking
                && (held(o.forwardKey) || held(o.backKey) || held(o.leftKey) || held(o.rightKey) || held(o.jumpKey));
    }

    /** Hand control back to the human: clear everything and unpress all physical bindings. */
    public static void release() {
        reset();
        manualTicks = 0;
        var mc = net.minecraft.client.MinecraftClient.getInstance();
        if (mc.options != null) { // toggle-mode keys stay latched unless pressed again
            if (mc.options.getSprintToggled().getValue()) set(mc.options.sprintKey, false, true);
            if (mc.options.getSneakToggled().getValue()) set(mc.options.sneakKey, false, true);
        }
        KeyBinding.unpressAll();
    }
}
