package dev.nexopvp.ai;

import dev.nexopvp.ai.decision.DecisionEngine;
import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.learning.EncounterTracker;
import dev.nexopvp.ai.learning.LearningEngine;
import dev.nexopvp.ai.learning.Features;
import dev.nexopvp.ai.learning.SequenceModel;
import dev.nexopvp.movement.AirController;
import dev.nexopvp.survival.CrystalDefense;
import dev.nexopvp.survival.InventoryManager;
import dev.nexopvp.targeting.ActionObserver;
import dev.nexopvp.tools.FightLogger;
import dev.nexopvp.ai.memory.MemoryStore;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.client.NexoPvPClient;
import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.combat.CombatManager;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.gui.AiScreen;
import dev.nexopvp.movement.MovementController;
import dev.nexopvp.survival.SurvivalManager;
import dev.nexopvp.targeting.MotionTracker;
import dev.nexopvp.targeting.TargetSelector;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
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
    public final dev.nexopvp.ai.llm.LlmAdvisor llm = new dev.nexopvp.ai.llm.LlmAdvisor();

    public final Loadout loadout = new Loadout();
    public final ActionObserver observer = new ActionObserver();
    public final dev.nexopvp.movement.WebEscape webEscape = new dev.nexopvp.movement.WebEscape();
    public final AirController air = new AirController();
    public final dev.nexopvp.movement.ElytraMace elytraMace = new dev.nexopvp.movement.ElytraMace();
    public final CrystalDefense crystalDef = new CrystalDefense();
    public final InventoryManager invMgr = new InventoryManager();
    public SequenceModel seqModel;
    private OpponentProfile seqProfile;
    /** Set by CombatContext.attack() for shield-break detection. */
    public int lastAttackTick = -100, shieldDownUntil;
    public boolean lastAttackWasAxe, lastAttackHitShield;
    private int dodgeUntil, dodgeDir = 1, poppedUntil;
    private boolean targetHadTotem;
    public final dev.nexopvp.combat.RodTrick rod = new dev.nexopvp.combat.RodTrick();
    public final dev.nexopvp.combat.WebTrap web = new dev.nexopvp.combat.WebTrap();
    private final dev.nexopvp.combat.SlowFallCombo slowFall = new dev.nexopvp.combat.SlowFallCombo();
    private final dev.nexopvp.combat.LavaTrick lava = new dev.nexopvp.combat.LavaTrick();
    public final dev.nexopvp.combat.BombTrick bombs = new dev.nexopvp.combat.BombTrick();
    public final dev.nexopvp.combat.RangedHarass ranged = new dev.nexopvp.combat.RangedHarass();

    public AiController() {
        LearningEngine.afterFinish = (e, p) -> { llm.review(e, p); FightLogger.fight(e, p, shareAndReset()); dev.nexopvp.tools.Replay.finish(e); tune(e); };
    }

    public AiState state = AiState.IDLE;
    public PlayerEntity target;
    public OpponentProfile profile;
    public Situation sit;
    public int tick;

    private Object lastWorld;
    private boolean wasActive;
    private int errors, errorWindowStart;
    private boolean restyle;
    private int lastSave, retreatTicks, pauseUntil;
    public boolean cantShake; // trying to make room to heal, but they are still on us
    private boolean wasInEncounter;

    // ---- public API for GUI / events ----
    public boolean isEnabled() { return ConfigManager.get().aiEnabled; }

    public void setEnabled(boolean on) {
        ConfigManager.get().aiEnabled = on;
        if (!on) deactivate();
        ConfigManager.save();
        if (mc.player != null) mc.player.sendMessage(Text.literal("NexoPvP " + (on ? "ENABLED" : "DISABLED")), true);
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
        resetActions();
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
        resetActions();
        Controls.release();
    }

    // ---- main tick ----

    public void tick() {
        llm.drain(); // apply finished LLM calls even while the AI is off (reviews, connection tests)
        try {
            tickInner();
        } catch (Throwable t) {
            NexoPvPClient.LOG.error("AI tick failed", t);
            Controls.release();
            if (tick - errorWindowStart > 200) { errorWindowStart = tick; errors = 0; }
            if (++errors >= 5) {
                NexoPvPClient.LOG.error("Too many AI errors, disabling");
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
        if (state == AiState.DEAD) { state = AiState.IDLE; target = null; resetActions(); }

        // Pause while the human is using another screen (chat, inventory...). Our own panel keeps it live.
        if (mc.currentScreen != null && !(mc.currentScreen instanceof AiScreen)) { Controls.release(); return; }

        Controls.reset();
        if (loadout.stale(tick)) loadout.scan(p, tick);

        // Autosave learning data roughly every 5 minutes.
        if (tick - lastSave > 6000) { lastSave = tick; MemoryStore.saveIfDirty(); ConfigManager.save(); }

        int interval = cfg.lowPerformance ? Math.max(cfg.decisionIntervalTicks, 8) : cfg.decisionIntervalTicks;
        boolean decide = tick % interval == 0 || target == null || restyle;

        if (decide) {
            PlayerEntity best = selector.select(p, mc.world, cfg, target);
            if (best != target) { target = best; motion.reset(); combat.dwell = 999; retreatTicks = 0; cantShake = false; shieldDownUntil = poppedUntil = 0; targetHadTotem = false; lastAttackHitShield = false; } // new target: allow an immediate style pick
            profile = target != null ? MemoryStore.profile(TargetSelector.nameOf(target)) : null;
            if (profile != null && cfg.adaptiveLearning) {
                String kit = armorKit(target);
                if (!profile.lastKit.isEmpty() && !profile.lastKit.equals(kit)) {
                    for (var st : profile.styles.values()) st.pulls *= 0.6; // new gear: re-explore a bit
                    MemoryStore.markDirty();
                }
                profile.lastKit = kit;
            }
            if (profile != seqProfile) {
                seqProfile = profile;
                seqModel = profile != null ? new SequenceModel(profile.seq) : null;
                observer.reset();
            }
        }

        if (target == null || !target.isAlive()) {
            target = null; sit = null;
            state = AiState.SEARCHING;
            tracker.update(this, p, null, motion, combat.active, learning);
            survival.tick(this);        // upkeep (hunger, armor) still runs
            invMgr.tick(this, true);
            move.tick(p, null, cfg, motion, null, null);
            Controls.apply(mc.options);
            return;
        }

        motion.update(p, target, tick);
        if (cfg.sequencePrediction && seqModel != null) observer.update(target, motion, seqModel);
        if (lastAttackHitShield && tick >= lastAttackTick + 3) {
            if (lastAttackWasAxe && !target.isBlocking()) shieldDownUntil = tick + 100; // axe disabled the shield
            lastAttackHitShield = false;
        }
        boolean totemNow = target.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING) || target.getMainHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING);
        if (cfg.exploitTotemPop && targetHadTotem && !totemNow && tracker.active()) poppedUntil = tick + 80;
        targetHadTotem = totemNow;
        if (sit != null) { sit.refresh(p, target, motion); sit.tShieldDown = tick < shieldDownUntil; sit.tPopped = tick < poppedUntil; }

        if (decide || sit == null) {
            sit = Situation.build(p, target, motion, survival.healItemCount(p), move.cornered, move.hazardNear);
            fillExtras(p, cfg);
            // Retreat threshold shifts with defensiveness and what we've learned about this opponent.
            double retreatFrac = cfg.retreatHealthPercent / 100.0 + (cfg.defensiveness - 50) / 500.0
                    + (profile != null && cfg.strategyAdaptation ? (profile.retreatBias - profile.aggressionBias / 5.0) / 100.0 : 0)
                    + (llm.advice() != null ? llm.advice().retreat / 100.0 : 0)
                    + (cfg.crowdAware ? 0.04 * Math.min(sit.others, 3) : 0);
            boolean canHeal = survival.canHealSafely(sit);
            boolean disengage = cfg.autoHeal && sit.dist < 9 && survival.needsRoomToHeal(p)
                    && dev.nexopvp.utils.Rules.shouldDisengage(sit.myHpFrac, survival.healThreshold(this),
                            (target.getHealth() + target.getAbsorptionAmount()) / target.getMaxHealth());
            boolean wantRetreat = (disengage || sit.myHpFrac < retreatFrac && (!canHeal || sit.dist < 5))
                    && !(tick < poppedUntil && sit.myHpFrac > 0.3);
            retreatTicks = wantRetreat ? retreatTicks + interval : 0;
            // Running is not always right: finish a nearly-dead enemy, fight when cornered, and make a
            // last stand if fleeing has failed for ~6s and they are still on top of us (otherwise the
            // AI can be chased forever without ever hitting back).
            boolean finishing = sit.tHp <= 6 && sit.dist < 5 && sit.myHpFrac > 0.15;
            boolean cornered = move.cornered && sit.dist < 4;
            boolean lastStand = retreatTicks > 120 && sit.dist < 4;
            cantShake = disengage && retreatTicks > 40 && sit.dist < 5;
            if (survival.isBusy()) state = AiState.HEALING;
            else if (wantRetreat && !finishing && !cornered && !lastStand) state = AiState.RETREATING;
            else state = AiState.ENGAGING;

            if ((state == AiState.ENGAGING || restyle) && !combat.busy()) {
                CombatStyle chosen = decision.choose(mc, sit, profile, cfg, combat, learning, llm.advice(), loadout, tick);
                combat.setActive(chosen);
                if (cfg.rlEnabled) tracker.recordDecision(Features.of(sit), chosen.name(), tick);
                restyle = false;
            }
        } else if (survival.isBusy()) {
            state = AiState.HEALING;
        }

        tracker.update(this, p, target, motion, combat.active, learning);
        if (tracker.active() && sit != null && target != null) {
            int b;
            if (state == AiState.HEALING || state == AiState.RETREATING) b = 0;
            else if (tick - lastAttackTick == 1) b = 4; // last tick: combat runs after this. Checked first: attacking resets the cooldown
            else if (sit.reach > 6.0) b = 1;
            else if (sit.reach > 3.0) b = 2;
            else b = p.getAttackCooldownProgress(0.5f) < 0.9f ? 3 : 5;
            buckets[b]++;
        }
        if (cfg.recordReplays && tick % dev.nexopvp.tools.Replay.EVERY == 0 && target != null && tracker.active()) {
            var f = new dev.nexopvp.tools.Replay.Frame();
            f.t = tick; f.me = p.getHealth(); f.tg = target.getHealth();
            f.mx = (float) p.getX(); f.mz = (float) p.getZ(); f.tx = (float) target.getX(); f.tz = (float) target.getZ();
            f.myaw = p.getYaw(); f.tyaw = target.getYaw(); f.style = combat.active.name(); f.state = state.name();
            dev.nexopvp.tools.Replay.add(f);
        }
        llm.tick(this); // rate-limited, async; never blocks the tick

        // Practice: breathe between rounds (heal, eat, re-equip) before engaging the partner again.
        boolean inFight = tracker.active();
        if (cfg.practiceMode && wasInEncounter && !inFight) pauseUntil = tick + cfg.practicePauseSec * 20;
        wasInEncounter = inFight;
        if (cfg.practiceMode && tick < pauseUntil) {
            state = AiState.IDLE;
            survival.tick(this);
            move.tick(p, target, cfg, motion, profile, sit);
            Controls.apply(mc.options);
            return;
        }

        if (webEscape.tick(this)) { survival.offhand(this); Controls.apply(mc.options); return; }

        // Elytra travel (only when worn and rockets are available).
        if (elytraMace.tick(this, loadout, target) || air.tick(this, loadout, target, state == AiState.RETREATING)) {
            state = AiState.MOVING_AIR;
            survival.offhand(this); // totem/shield upkeep must not stop while flying
            Controls.apply(mc.options);
            return;
        }

        // Survival first; if it is mid-action combat stands down but movement keeps evading.
        boolean busy = survival.tick(this);
        CombatContext ctx = new CombatContext(this, sit, profile);

        if (busy) {
            state = AiState.HEALING;
            Aim.toward(p, ctx.aimPoint(), 30f);
            move.want(MovementController.Intent.RETREAT, 6);
        } else if (cfg.crystalDefense && crystalDef.tick(this)) {
            // breaking a dangerous end crystal takes priority over everything else
        } else if (state == AiState.RETREATING) {
            move.want(MovementController.Intent.RETREAT, 8);
            web.tick(ctx); // running web: slow the chaser
        } else if (state == AiState.ENGAGING && cfg.autonomousCombat) {
            if (combat.busy() || !slowFall.tick(ctx) && !rod.tick(ctx) && !bombs.tick(ctx) && !web.tick(ctx) && !lava.tick(ctx) && !ranged.tick(ctx)) combat.tick(ctx);
            // Pursue a fleeing target instead of standing still when it opens a gap.
            if (cfg.pursueFleeing && sit.dist > 6 && sit.closing < -0.1) move.want(MovementController.Intent.PURSUE, 3);
        }

        move.threatPoint = threatCentroid(p, cfg);
        move.tick(p, target, cfg, motion, profile, sit);
        applyDodge(p, cfg);
        if (cfg.jumpReset && p.hurtTime >= 8 && p.isOnGround() && !p.isUsingItem()) Controls.jump = true; // jump-reset
        invMgr.tick(this, sit.dist > 9 && !survival.isBusy());
        Controls.apply(mc.options);

        if (cfg.debug && tick % 10 == 0) {
            p.sendMessage(Text.literal(String.format(java.util.Locale.ROOT, "[AI] %s %s tgt=%s hp=%.0f%% | %s | pearl boost: %s", state, combat.active,
                    TargetSelector.nameOf(target), sit.myHpFrac * 100, decision.lastReason, dev.nexopvp.movement.PearlBoost.status)), true);
        }
    }

    // ---- helpers ----

    /** Armor without the chest slot (elytra swaps) and without hands, so normal item switching does not count as new gear. */
    private static String armorKit(PlayerEntity t) {
        return Inv.id(t.getEquippedStack(net.minecraft.entity.EquipmentSlot.HEAD)) + "/"
                + Inv.id(t.getEquippedStack(net.minecraft.entity.EquipmentSlot.LEGS)) + "/"
                + Inv.id(t.getEquippedStack(net.minecraft.entity.EquipmentSlot.FEET));
    }

    /** Drop per-fight state so nothing (charge, combo, dive) resumes in a new life or world. */
    private void resetActions() {
        survival.reset(); motion.reset(); elytraMace.reset();
        combat.strategies.values().forEach(dev.nexopvp.combat.strategies.CombatStrategy::reset);
        shieldDownUntil = poppedUntil = dodgeUntil = 0;
        targetHadTotem = lastAttackHitShield = false;
    }

    /** Prediction, crowd and loadout fields of the Situation. */
    private void fillExtras(ClientPlayerEntity p, AiConfig cfg) {
        if (cfg.sequencePrediction) {
            sit.pSwing = observer.pSwing; sit.pBlock = observer.pBlock; sit.pHeal = observer.pHeal;
            sit.pRetreat = observer.pRetreat; sit.pApproach = observer.pApproach;
        }
        sit.others = 0; sit.nearestOther = 99;
        for (PlayerEntity o : mc.world.getPlayers()) {
            if (o == target || !TargetSelector.eligible(p, o, cfg)) continue;
            double d = p.distanceTo(o);
            if (d < 12) sit.others++;
            sit.nearestOther = Math.min(sit.nearestOther, d);
        }
        if (cfg.crowdAware) sit.risk = Math.min(1.0, sit.risk + 0.12 * Math.min(sit.others, 3));
        sit.tShieldDown = tick < shieldDownUntil;
        sit.crystalSupply = loadout.supply(CombatStyle.CRYSTAL);
        sit.maceSupply = loadout.supply(CombatStyle.MACE);
    }

    /** Point to flee from: centroid of the target and every other enemy within 12 blocks. */
    private net.minecraft.util.math.Vec3d threatCentroid(ClientPlayerEntity p, AiConfig cfg) {
        if (!cfg.crowdAware || sit == null || sit.others == 0) return null;
        net.minecraft.util.math.Vec3d sum = target.getEntityPos();
        int n = 1;
        for (PlayerEntity o : mc.world.getPlayers()) {
            if (o == target || !TargetSelector.eligible(p, o, cfg) || p.distanceTo(o) >= 12) continue;
            sum = sum.add(o.getEntityPos()); n++;
        }
        return sum.multiply(1.0 / n);
    }

    /** Sidestep a mace diver that is plummeing onto us: the smash only lands if we stay under it. */
    private void applyDodge(ClientPlayerEntity p, AiConfig cfg) {
        if (cfg.dodgeProjectiles && tick >= dodgeUntil) {
            for (var a : mc.world.getEntitiesByClass(net.minecraft.entity.projectile.PersistentProjectileEntity.class,
                    p.getBoundingBox().expand(12), e -> e.getOwner() != p && e.getVelocity().lengthSquared() > 0.25)) {
                net.minecraft.util.math.Vec3d rel = p.getEntityPos().add(0, 0.9, 0).subtract(a.getEntityPos());
                net.minecraft.util.math.Vec3d v = a.getVelocity();
                double speed = v.length();
                double along = rel.dotProduct(v) / speed;           // distance until closest approach
                if (along <= 0 || along / speed > 8) continue;      // moving away or too far to matter
                net.minecraft.util.math.Vec3d miss = rel.subtract(v.multiply(along / speed));
                if (miss.length() > 1.3) continue;                  // will not hit us
                dodgeUntil = tick + 8;
                dodgeDir = (rel.x * v.z - rel.z * v.x) > 0 ? 1 : -1; // step to the side the arrow is not heading
                break;
            }
        }
        if (sit == null || target == null) { applyDodgeKeys(); return; }
        double hd = Math.hypot(target.getX() - p.getX(), target.getZ() - p.getZ());
        if (tick >= dodgeUntil && sit.tWeapon.equals("mace") && !target.isOnGround() && motion.velocity().y < -0.15
                && target.getY() - p.getY() > 2 && hd < 7) {
            dodgeUntil = tick + 14;
            dodgeDir = Math.random() < 0.5 ? -1 : 1;
        }
        applyDodgeKeys();
    }

    private void applyDodgeKeys() {
        if (tick < dodgeUntil) {
            Controls.forward = false; Controls.back = false;
            if (ConfigManager.get().avoidHazards && !move.safeStrafe(mc.player, dodgeDir)) dodgeDir = -dodgeDir;
            boolean safe = !ConfigManager.get().avoidHazards || move.safeStrafe(mc.player, dodgeDir);
            Controls.left = safe && dodgeDir < 0; Controls.right = safe && dodgeDir > 0;
            Controls.sprint = !mc.player.isUsingItem();
        }
    }

    /** Where fight time goes: 0 healing/retreating, 1 out of reach, 2 cooldown charging, 3 attacking, 4 ready but held back. */
    private final int[] buckets = new int[6];

    public void clearShare() { java.util.Arrays.fill(buckets, 0); }

    private String shareAndReset() {
        int sum = 0;
        for (int b : buckets) sum += b;
        String s = sum == 0 ? "" : String.format(java.util.Locale.ROOT, "heal/retreat %d%% far %d%% just-out-of-reach %d%% charging %d%% attacking %d%% held-back %d%%",
                100 * buckets[0] / sum, 100 * buckets[1] / sum, 100 * buckets[2] / sum, 100 * buckets[3] / sum, 100 * buckets[4] / sum, 100 * buckets[5] / sum);
        java.util.Arrays.fill(buckets, 0);
        return s;
    }

    private final java.util.Random tuneRnd = new java.util.Random();

    /** Feed a finished fight to the settings tuner and apply whatever it wants tested next. */
    private void tune(dev.nexopvp.ai.memory.Encounter e) {
        AiConfig cfg = ConfigManager.get();
        if (!cfg.autoTune) return;
        var d = MemoryStore.data();
        if (!dev.nexopvp.ai.learning.ParamTuner.valid(d.tuner)) d.tuner = dev.nexopvp.ai.learning.ParamTuner.init(dev.nexopvp.ai.learning.ParamTuner.readFrom(cfg));
        if (dev.nexopvp.ai.learning.ParamTuner.report(d.tuner, e.reward, tuneRnd)) {
            dev.nexopvp.ai.learning.ParamTuner.applyTo(cfg, dev.nexopvp.ai.learning.ParamTuner.active(d.tuner));
            ConfigManager.save();
        }
    }
}
