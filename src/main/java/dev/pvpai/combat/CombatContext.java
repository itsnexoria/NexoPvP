package dev.pvpai.combat;

import dev.pvpai.ai.AiController;
import dev.pvpai.ai.decision.Situation;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.config.AiConfig;
import dev.pvpai.movement.MovementController;
import dev.pvpai.targeting.MotionTracker;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

/** Everything a strategy needs for one tick, plus the shared attack primitive. */
public final class CombatContext {
    public final AiController ai;
    public final MinecraftClient mc;
    public final ClientPlayerEntity me;
    public final PlayerEntity target;
    public final Situation s;
    public final AiConfig cfg;
    public final OpponentProfile prof;
    public final MovementController move;
    public final MotionTracker motion;
    public final int tick;

    public CombatContext(AiController ai, Situation s, OpponentProfile prof) {
        this.ai = ai;
        this.mc = ai.mc;
        this.me = ai.mc.player;
        this.target = ai.target;
        this.s = s;
        this.cfg = dev.pvpai.config.ConfigManager.get();
        this.prof = prof;
        this.move = ai.move;
        this.motion = ai.motion;
        this.tick = ai.tick;
    }

    /** Where to aim: body centre led by the target's (pattern-predicted) velocity. */
    public Vec3d aimPoint() {
        Vec3d c = target.getBoundingBox().getCenter();
        Vec3d v = motion.predictedVelocity(me, target);
        double lead = Math.min(2.5, 1.0 + s.dist * 0.08); // farther = more lead
        return c.add(v.x * lead, Math.max(-0.2, Math.min(0.2, v.y)) * lead, v.z * lead);
    }

    public boolean ready(double threshold) { return me.getAttackCooldownProgress(0.5f) >= threshold; }

    public MovementController.Intent defaultIntent() {
        return cfg.movementBehavior.equals("KITING") ? MovementController.Intent.HOLD_RANGE : MovementController.Intent.CLOSE;
    }

    public void attack() {
        mc.interactionManager.attackEntity(me, target);
        me.swingHand(Hand.MAIN_HAND);
        move.wtap();
        ai.tracker.noteAttack();
    }
}
