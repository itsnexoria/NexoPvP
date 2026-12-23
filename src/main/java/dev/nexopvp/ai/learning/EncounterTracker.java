package dev.nexopvp.ai.learning;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.ai.memory.Encounter;
import dev.nexopvp.ai.memory.MemoryStore;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.targeting.MotionTracker;
import dev.nexopvp.targeting.TargetSelector;
import dev.nexopvp.utils.Inv;
import dev.nexopvp.utils.Rules;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Turns the live fight into an Encounter record and feeds observed opponent behaviour into the profile.
 *
 * Lifecycle: starts when a target is within 12 blocks; ends on target death (WIN), own death (LOSS),
 * or losing contact for 15s / target switch (DRAW). Damage is measured from health deltas.
 */
public final class EncounterTracker {
    public final LinearQ.Trajectory traj = new LinearQ.Trajectory();
    private String lastRecStyle = "";
    private int lastRecTick = -1000;
    private Encounter cur;
    private OpponentProfile prof;
    private PlayerEntity tgt;
    private double lastMyHp, lastTHp;
    private int lostContact, strafeCount, blockCount, closeTicks;
    private int farTicks;

    public boolean active() { return cur != null; }
    public Encounter current() { return cur; }

    public void noteAttack() { if (cur != null) cur.attacks++; }
    public void noteHeal(int items) { if (cur != null) { cur.heals++; } }
    public void notePearl() { if (cur != null) cur.pearls++; }

    /** Called every AI tick while the AI is enabled and alive. */
    public void update(AiController ai, ClientPlayerEntity me, PlayerEntity target, MotionTracker mt, CombatStyle style, LearningEngine learn) {
        if (target == null || !target.isAlive() || target.isRemoved()) {
            if (cur != null) {
                // isAlive() is also false when they merely leave render distance or log out, so check health.
                if (tgt != null && Rules.killed(tgt.getHealth())) end(Encounter.Outcome.WIN, learn);
                else if (++lostContact > 300) end(Encounter.Outcome.DRAW, learn);
            }
            return;
        }
        lostContact = 0;

        double dist = me.distanceTo(target);
        if (cur != null && dist > 30) { if (++farTicks > 100) { end(Encounter.Outcome.DRAW, learn); farTicks = 0; return; } } else farTicks = 0; // they left: close the fight
        if (cur == null) {
            if (dist > 12) return;
            start(ai, me, target);
        } else if (target != tgt) {
            // The selector can switch away on the very tick the old target dies.
            end(Rules.killed(tgt.getHealth()) ? Encounter.Outcome.WIN : Encounter.Outcome.DRAW, learn);
            start(ai, me, target);
        }

        cur.ticks++;
        cur.styleTicks.merge(style.name(), 1, Integer::sum);

        double myHp = me.getHealth() + me.getAbsorptionAmount();
        double tHp = target.getHealth() + target.getAbsorptionAmount();
        if (myHp < lastMyHp) {
            cur.taken += lastMyHp - myHp;
            if (ai.survival.isBusy()) cur.hitsWhileHealing++; // eating or drinking, not blocking or instant splashes
        }
        if (tHp < lastTHp) cur.dealt += lastTHp - tHp;
        lastMyHp = myHp; lastTHp = tHp;
        cur.minHpFrac = Math.min(cur.minHpFrac, myHp / Math.max(1, me.getMaxHealth()));

        observe(me, target, mt, dist);
    }

    private void start(AiController ai, ClientPlayerEntity me, PlayerEntity target) {
        cur = new Encounter();
        cur.opponent = TargetSelector.nameOf(target);
        cur.startedAt = System.currentTimeMillis();
        cur.practice = ConfigManager.get().practiceMode;
        cur.healItemsAtStart = ai.survival.healItemCount(me);
        tgt = target;
        prof = MemoryStore.profile(cur.opponent);
        lastMyHp = me.getHealth() + me.getAbsorptionAmount();
        lastTHp = target.getHealth() + target.getAbsorptionAmount();
        lostContact = 0;
        traj.clear();
        ai.clearShare();
        dev.nexopvp.tools.Replay.discard();
        lastRecStyle = "";
        lastRecTick = -1000;
    }

    /** Record a decision for reinforcement learning (throttled: on style change or every second). */
    public void recordDecision(double[] phi, String style, int tick) {
        if (cur == null) return;
        if (style.equals(lastRecStyle) && tick - lastRecTick < 20) return;
        traj.record(phi, style, cur.dealt, cur.taken);
        lastRecStyle = style; lastRecTick = tick;
    }

    /** Update the opponent's behaviour model (slow EMAs so one odd moment doesn't dominate). */
    private void observe(ClientPlayerEntity me, PlayerEntity t, MotionTracker mt, double dist) {
        if (prof == null || dist > 8 || !ConfigManager.get().adaptiveLearning) return;
        prof.observations++;
        double a = 0.01;
        prof.blockRate = OpponentProfile.ema(prof.blockRate, t.isBlocking() ? 1 : 0, a);
        prof.strafeRate = OpponentProfile.ema(prof.strafeRate, Math.abs(mt.lateralSpeed) > 0.08 ? 1 : 0, a);
        prof.flipPeriod = OpponentProfile.ema(prof.flipPeriod, mt.flipPeriod, 0.02);
        prof.airRate = OpponentProfile.ema(prof.airRate, t.isOnGround() ? 0 : 1, a);
        prof.maceRate = OpponentProfile.ema(prof.maceRate, Inv.mace(t.getMainHandStack()) ? 1 : 0, a);
        prof.healRate = OpponentProfile.ema(prof.healRate, t.isUsingItem() && t.getActiveItem().contains(net.minecraft.component.DataComponentTypes.FOOD) ? 1 : 0, a);
        prof.pearlRate = OpponentProfile.ema(prof.pearlRate, Inv.is(t.getMainHandStack(), "ender_pearl") ? 1 : 0, a);
        prof.crystalRate = OpponentProfile.ema(prof.crystalRate, Inv.is(t.getMainHandStack(), "end_crystal") ? 1 : 0, a);
        prof.cps = OpponentProfile.ema(prof.cps, mt.swings20 * 1.0, 0.01); // swings per second (20-tick window)
        if (mt.swungThisTick) prof.preferredDist = OpponentProfile.ema(prof.preferredDist, dist, 0.05);
        MemoryStore.markDirty();
    }

    public void onSelfDeath(LearningEngine learn) {
        if (cur == null) return;
        cur.taken += lastMyHp; // the killing blow lands after the last update
        cur.minHpFrac = 0;
        end(Encounter.Outcome.LOSS, learn);
    }
    public void abort() { cur = null; tgt = null; prof = null; traj.clear(); }

    private void end(Encounter.Outcome o, LearningEngine learn) {
        if (cur == null) return;
        cur.outcome = o;
        if (o == Encounter.Outcome.WIN) cur.dealt += lastTHp;
        if (prof != null) learn.finish(cur, prof, traj);
        cur = null; tgt = null; prof = null;
    }

    /** Flush in-progress encounter as a draw (disconnect, world change, AI disabled). */
    public void flush(LearningEngine learn) { if (cur != null) end(Encounter.Outcome.DRAW, learn); }
}
