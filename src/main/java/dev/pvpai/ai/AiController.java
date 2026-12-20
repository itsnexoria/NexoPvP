package dev.pvpai.ai;

import dev.pvpai.ai.decision.DecisionEngine;
import dev.pvpai.ai.decision.Situation;
import dev.pvpai.ai.learning.EncounterTracker;
import dev.pvpai.ai.learning.LearningEngine;
import dev.pvpai.ai.memory.MemoryStore;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.client.PvpAiClient;
import dev.pvpai.combat.CombatContext;
import dev.pvpai.combat.CombatManager;
import dev.pvpai.combat.CombatStyle;
import dev.pvpai.config.AiConfig;
import dev.pvpai.config.ConfigManager;
import dev.pvpai.gui.AiScreen;
import dev.pvpai.movement.MovementController;
import dev.pvpai.survival.SurvivalManager;
import dev.pvpai.targeting.MotionTracker;
import dev.pvpai.targeting.TargetSelector;
import dev.pvpai.utils.Aim;
import dev.pvpai.utils.Controls;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;

/**
 * Main AI loop. Per client tick:
 *   - every N ticks (config): re-select target, rebuild the Situation, decide state + combat style
 *   - every tick: survival -> (combat strategy | retreat) -> movement -> apply key state
 * Any exception is caught, logged, and controls are released; 5 errors within 10s auto-disable the AI
 * rather than letting it run blind.
 */
public final class AiController {
    public final MinecraftClient mc = MinecraftClient.getInstance();
    public final TargetSelector selector = new TargetSelector();
    public final MotionTracker motion = new MotionTracker();
    public final DecisionEngine decision = new DecisionEngine();
    public final CombatManager combat = new CombatManager();
    public final MovementController move = new MovementController();
    public final SurvivalManager survival = new SurvivalManager();
    public final EncounterTracker tracker = new EncounterTracker();
    public final LearningEngine learning = new LearningEngine();

    public AiState state = AiState.IDLE;
    public PlayerEntity target;
    public OpponentProfile profile;
    public Situation sit;
    public int tick;

    private Object lastWorld;
    private boolean wasActive;
    private int errors, errorWindowStart;
    private boolean restyle;
    private int lastSave, retreatTicks;

    // ---- public API for GUI / events ----
    public boolean isEnabled() { return ConfigManager.get().aiEnabled; }

    public void setEnabled(boolean on) {
        ConfigManager.get().aiEnabled = on;
        if (!on) deactivate();
        ConfigManager.save();
        if (mc.player != null) mc.player.sendMessage(Text.literal("PvP AI " + (on ? "ENABLED" : "DISABLED")), true);
    }

    public void toggle() { setEnabled(!isEnabled()); }
    public CombatStyle style() { return combat.active; }
    public void requestRestyle() { restyle = true; }

    // ---- lifecycle ----

    /** Stop acting: release keys, close any open encounter. Safe to call repeatedly. */
    public void deactivate() {
        if (wasActive) tracker.flush(learning);
        wasActive = false;
        state = AiState.IDLE;
        target = null; sit = null; profile = null;
        survival.reset();
        motion.reset();
        Controls.release();
    }

    /** Called on JOIN: a fresh world must not inherit targets, encounters or held keys. */
    public void deactivateForWorldChange() {
        tracker.flush(learning);
        onWorldChange();
        lastWorld = null;
    }

    public void onDisconnect() {
        deactivate();
        MemoryStore.save();
        ConfigManager.save();
    }

    private void onWorldChange() {
        tracker.abort();
        target = null; sit = null; profile = null;
        survival.reset(); motion.reset();
        Controls.release();
    }

    // ---- main tick ----

    public void tick() {
        try {
            tickInner();
        } catch (Throwable t) {
            PvpAiClient.LOG.error("AI tick failed", t);
            Controls.release();
            if (tick - errorWindowStart > 200) { errorWindowStart = tick; errors = 0; }
            if (++errors >= 5) {
                PvpAiClient.LOG.error("Too many AI errors, disabling");
                setEnabled(false);
                errors = 0;
            }
        }
    }

    private void tickInner() {
        ClientPlayerEntity p = mc.player;
        AiConfig cfg = ConfigManager.get();
        if (!cfg.aiEnabled || p == null || mc.world == null) {
            if (wasActive) deactivate();
            return;
        }
        wasActive = true;
        tick++;

        if (mc.world != lastWorld) { lastWorld = mc.world; onWorldChange(); }

        // Death: close the encounter as a loss and respawn.
        if (p.isDead() || p.getHealth() <= 0) {
            if (state != AiState.DEAD) { tracker.onSelfDeath(learning); MemoryStore.saveIfDirty(); }
            state = AiState.DEAD;
            Controls.release();
            if (mc.currentScreen instanceof DeathScreen) p.requestRespawn();
            return;
        }
        if (state == AiState.DEAD) { state = AiState.IDLE; target = null; survival.reset(); motion.reset(); }

        // Pause while the human is using another screen (chat, inventory...). Our own panel keeps it live.
        if (mc.currentScreen != null && !(mc.currentScreen instanceof AiScreen)) { Controls.release(); return; }

        Controls.reset();

        // Autosave learning data roughly every 5 minutes.
        if (tick - lastSave > 6000) { lastSave = tick; MemoryStore.saveIfDirty(); ConfigManager.save(); }

        int interval = cfg.lowPerformance ? Math.max(cfg.decisionIntervalTicks, 8) : cfg.decisionIntervalTicks;
        boolean decide = tick % interval == 0 || target == null || restyle;

        if (decide) {
            PlayerEntity best = selector.select(p, mc.world, cfg, target);
            if (best != target) { target = best; motion.reset(); combat.dwell = 999; retreatTicks = 0; } // new target: allow an immediate style pick
            profile = target != null ? MemoryStore.profile(TargetSelector.nameOf(target)) : null;
        }

        if (target == null || !target.isAlive()) {
            target = null; sit = null;
            state = AiState.SEARCHING;
            tracker.update(this, p, null, motion, combat.active, learning);
            survival.tick(this);        // upkeep (hunger, armor) still runs
            move.tick(p, null, cfg, motion, null, null);
            Controls.apply(mc.options);
            return;
        }

        motion.update(p, target, tick);
        if (sit != null) sit.refresh(p, target, motion);

        if (decide || sit == null) {
            sit = Situation.build(p, target, motion, survival.healItemCount(p), move.cornered, move.hazardNear);
            // Retreat threshold shifts with defensiveness and what we've learned about this opponent.
            double retreatFrac = cfg.retreatHealthPercent / 100.0 + (cfg.defensiveness - 50) / 500.0
                    + (profile != null ? (profile.retreatBias - profile.aggressionBias / 5.0) / 100.0 : 0);
            boolean canHeal = survival.canHealSafely(sit);
            boolean wantRetreat = sit.myHpFrac < retreatFrac && (!canHeal || sit.dist < 5);
            retreatTicks = wantRetreat ? retreatTicks + interval : 0;
            // Running is not always right: finish a nearly-dead enemy, fight when cornered, and make a
            // last stand if fleeing has failed for ~6s and they are still on top of us (otherwise the
            // AI can be chased forever without ever hitting back).
            boolean finishing = sit.tHp <= 6 && sit.dist < 5 && sit.myHpFrac > 0.15;
            boolean cornered = move.cornered && sit.dist < 4;
            boolean lastStand = retreatTicks > 120 && sit.dist < 4;
            if (survival.isBusy()) state = AiState.HEALING;
            else if (wantRetreat && !finishing && !cornered && !lastStand) state = AiState.RETREATING;
            else state = AiState.ENGAGING;

            if (state == AiState.ENGAGING || restyle) {
                CombatStyle chosen = decision.choose(mc, sit, profile, cfg, combat, learning);
                combat.setActive(chosen);
                restyle = false;
            }
        } else if (survival.isBusy()) {
            state = AiState.HEALING;
        }

        tracker.update(this, p, target, motion, combat.active, learning);

        // Survival first; if it is mid-action combat stands down but movement keeps evading.
        boolean busy = survival.tick(this);
        CombatContext ctx = new CombatContext(this, sit, profile);

        if (busy) {
            state = AiState.HEALING;
            Aim.toward(p, ctx.aimPoint(), 30f);
            move.want(MovementController.Intent.RETREAT, 6);
        } else if (state == AiState.RETREATING) {
            move.want(MovementController.Intent.RETREAT, 8);
        } else if (state == AiState.ENGAGING && cfg.autonomousCombat) {
            combat.tick(ctx);
            // Pursue a fleeing target instead of standing still when it opens a gap.
            if (cfg.pursueFleeing && sit.dist > 6 && sit.closing < -0.1) move.want(MovementController.Intent.PURSUE, 3);
        }

        move.tick(p, target, cfg, motion, profile, sit);
        Controls.apply(mc.options);

        if (cfg.debug && tick % 10 == 0) {
            p.sendMessage(Text.literal(String.format("[AI] %s %s tgt=%s hp=%.0f%% | %s", state, combat.active,
                    TargetSelector.nameOf(target), sit.myHpFrac * 100, decision.lastReason)), true);
        }
    }
}
