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

    public static void apply(GameOptions o) {
        o.forwardKey.setPressed(forward);
        o.backKey.setPressed(back);
        o.leftKey.setPressed(left);
        o.rightKey.setPressed(right);
        o.jumpKey.setPressed(jump);
        o.sprintKey.setPressed(sprint);
        o.sneakKey.setPressed(sneak);
        o.useKey.setPressed(use);
        if (attackOnce) { // a real click: the game processes it (a jab with the held item) at the start of the next tick
            KeyBinding.onKeyPressed(net.minecraft.client.util.InputUtil.fromTranslationKey(o.attackKey.getBoundKeyTranslationKey()));
            o.attackKey.setPressed(true);
        } else {
            o.attackKey.setPressed(attackHold);
        }
    }

    /** Hand control back to the human: clear everything and unpress all physical bindings. */
    public static void release() {
        reset();
        KeyBinding.unpressAll();
    }
}
