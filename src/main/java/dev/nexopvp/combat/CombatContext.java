package dev.nexopvp.combat;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.movement.MovementController;
import dev.nexopvp.targeting.MotionTracker;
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
    private static int hits;

    public CombatContext(AiController ai, Situation s, OpponentProfile prof) {
        this.ai = ai;
        this.mc = ai.mc;
        this.me = ai.mc.player;
        this.target = ai.target;
        this.s = s;
        this.cfg = dev.nexopvp.config.ConfigManager.get();
        this.prof = prof;
        this.move = ai.move;
        this.motion = ai.motion;
        this.tick = ai.tick;
    }

    /** Where to aim: body centre led by the target's (pattern-predicted) velocity. */
    public Vec3d aimPoint() {
        Vec3d c = target.getBoundingBox().getCenter();
        Vec3d v = motion.predictedVelocity(me, target);
        double lead = Math.min(3.5, 1.0 + s.dist * 0.08 + pingTicks()); // farther and laggier = more lead
        return c.add(v.x * lead, Math.max(-0.2, Math.min(0.2, v.y)) * lead, v.z * lead);
    }

    /** One-way latency in ticks (half the round trip), capped; the target is where they'll be by the time our hit lands. */
    private double pingTicks() {
        var h = mc.getNetworkHandler();
        if (h == null) return 0;
        var e = h.getPlayerListEntry(me.getUuid());
        return e == null ? 0 : Math.min(2.0, e.getLatency() / 100.0);
    }

    public boolean ready(double threshold) { return me.getAttackCooldownProgress(0.5f) >= threshold; }

    public MovementController.Intent defaultIntent() {
        return cfg.movementBehavior.equals("KITING") ? MovementController.Intent.HOLD_RANGE : MovementController.Intent.CLOSE;
    }

    public void attack() {
        ai.lastAttackTick = tick;
        ai.lastAttackWasAxe = dev.nexopvp.utils.Inv.axe(me.getMainHandStack());
        ai.lastAttackHitShield = s.tBlocking && s.tHasShield;
        mc.interactionManager.attackEntity(me, target);
        me.swingHand(Hand.MAIN_HAND);
        if (cfg.sTap && (++hits % 3 == 0)) move.stap(); else move.wtap();
        ai.tracker.noteAttack();
    }
}
