package dev.nexopvp.movement;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.ai.Loadout;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

/**
 * Elytra + firework travel. Only runs when an elytra is already worn and rockets are in the inventory.
 * Chases a far-away target, or flees when asked to. Hands control back when the target is within ~10 blocks.
 */
public final class AirController {
    private int boostCd, jumpPhase;

    public boolean tick(AiController ai, Loadout kit, PlayerEntity t, boolean escape) {
        var cfg = dev.nexopvp.config.ConfigManager.get();
        ClientPlayerEntity p = ai.mc.player;
        if (!cfg.useElytra || p == null || t == null || !kit.elytraWorn || kit.fireworks <= 0) { jumpPhase = 0; return false; }
        if (boostCd > 0) boostCd--;
        double dist = p.distanceTo(t);
        boolean gliding = p.isGliding();
        boolean want = escape ? dist < 14 : dist > (gliding ? 10 : 18) && dist < 120;
        if (!want) { jumpPhase = 0; return false; } // arrived or out of danger: fight/heal on the ground
        if (p.isTouchingWater() || p.isInLava()) return false;

        if (!gliding) {
            if (p.isOnGround()) { Controls.jump = jumpPhase != 1; jumpPhase = Controls.jump ? 1 : 0; return true; } // retry until airborne
            Vec3d v = p.getVelocity();
            if (v.y < -0.08 && jumpPhase != 2) { Controls.jump = true; jumpPhase = 2; }
            return true;
        }
        jumpPhase = 0;
        Vec3d to = escape ? p.getEntityPos().subtract(t.getEntityPos()) : t.getEntityPos().subtract(p.getEntityPos());
        float yaw = Aim.yawTo(Vec3d.ZERO, new Vec3d(to.x, 0, to.z));
        double speed = p.getVelocity().length();
        float pitch = (float) Math.max(-40, Math.min(30, -Math.toDegrees(Math.atan2(to.y, Math.hypot(to.x, to.z)))));
        if (speed < 0.7) pitch = Math.min(pitch, -12f); // keep the nose up while slow so we do not stall into the ground
        Aim.stepTo(p, yaw, pitch, 25f);
        if (boostCd == 0 && speed < 1.0) {
            int slot = Inv.bring(ai.mc, s -> Inv.is(s, "firework_rocket"), s -> 0);
            if (slot >= 0) {
                Inv.select(p, slot);
                ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                boostCd = 22;
            }
        }
        return true;
    }
}
