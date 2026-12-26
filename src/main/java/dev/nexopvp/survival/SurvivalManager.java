package dev.nexopvp.survival;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.ai.decision.Situation;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Autonomous survival. Priority each tick:
 *   0. finish any eat/drink in progress (holds the use key; aborts if it drags on)
 *   1. totem in off-hand, shield in off-hand when no totem is needed
 *   2. emergency heal: instant potion > golden apple (ordering from config, resource-saving aware)
 *   3. escape pearl when low and pressured; chase pearl when a healthy fleeing target gets far away
 *   4. extinguish fire, equip missing armor, eat food when hungry and safe
 * Healing at close range is deferred (returns false) so AiController retreats first; eating while
 * a melee fighter is on top of you is the classic way to lose.
 */
public final class SurvivalManager {
    private int healCd, pearlCd, upkeepCd, usingTicks, fireCd, armorCd, buffCd, potionCd, clutchCd;
    private int pickupTimer, waterWanted;

    /** Remember to get the water back: stop once we hold as many water buckets as before we placed it. */
    public void startPickup(ClientPlayerEntity p) {
        if (pickupTimer == 0) waterWanted = Inv.count(p, st -> Inv.is(st, "water_bucket"));
        pickupTimer = 200;
    }

    /** Scoop the nearest placed water source back into the bucket, as soon as it is safe to stand there. */
    private boolean pickupTick(AiController ai, ClientPlayerEntity p, Situation s) {
        if (pickupTimer <= 0) return false;
        pickupTimer--;
        if (Inv.count(p, st -> Inv.is(st, "water_bucket")) >= waterWanted && Inv.count(p, st -> Inv.is(st, "water_bucket")) > 0 && pickupTimer < 190) { pickupTimer = 0; return false; }
        if (p.isOnFire() || (!p.isOnGround() && !p.isTouchingWater()) || (s != null && s.dist < 3.5)) return false;
        var w = ai.mc.world;
        if (w == null) return false;
        BlockPos best = null;
        double bd = 1e9;
        BlockPos o = p.getBlockPos();
        for (int x = -3; x <= 3; x++) for (int y = -2; y <= 2; y++) for (int z = -3; z <= 3; z++) {
            BlockPos q = o.add(x, y, z);
            var fs = w.getFluidState(q);
            if (fs.isEmpty() || !fs.isStill() || !fs.isIn(FluidTags.WATER)) continue;
            double d = p.getEntityPos().squaredDistanceTo(Vec3d.ofCenter(q));
            if (d < bd) { bd = d; best = q; }
        }
        if (best == null) { if (pickupTimer < 170) pickupTimer = 0; return false; } // flowed away or never placed
        int b = Inv.bring(ai.mc, st -> Inv.is(st, "bucket"), st -> 0);
        if (b < 0) { pickupTimer = 0; return false; }
        Inv.select(p, b);
        Aim.toward(p, Vec3d.ofCenter(best), 180f);
        ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
        return true;
    }
    private String using = "";

    public boolean isBusy() { return !using.isEmpty(); }

    public int healItemCount(ClientPlayerEntity p) {
        return Inv.count(p, s -> Inv.is(s, "golden_apple") || Inv.is(s, "enchanted_golden_apple") || Inv.healPotion(s));
    }

    public double healThreshold(AiController ai) {
        AiConfig cfg = ConfigManager.get();
        return cfg.healBelowPercent / 100.0 + (ai.profile != null && cfg.strategyAdaptation ? ai.profile.healBonus / 100.0 : 0)
                + (ai.llm.advice() != null ? ai.llm.advice().heal / 100.0 : 0);
    }

    /** True when the only healing we have takes time to use, so it needs distance first. */
    public boolean needsRoomToHeal(ClientPlayerEntity p) { return !Inv.has(p, Inv::healPotion) && healItemCount(p) > 0; }

    /** Could we start healing right now without being punished for it? */
    public boolean canHealSafely(Situation s) {
        return s != null && s.healItems > 0 && (s.dist > 5.0 || hasInstant() || budgetOk());
    }

    // ---- damage budget: how hard are we being hit RIGHT NOW? ----
    private final java.util.ArrayDeque<double[]> dmgLog = new java.util.ArrayDeque<>(); // {tick, amount}
    private int clock;
    private float lastHp = -1;

    private void trackDamage(ClientPlayerEntity p) {
        clock++;
        float hp = p.getHealth();
        if (lastHp >= 0 && hp < lastHp - 0.01f) dmgLog.addLast(new double[]{clock, lastHp - hp});
        lastHp = hp;
        while (!dmgLog.isEmpty() && clock - dmgLog.peekFirst()[0] > 80) dmgLog.removeFirst();
    }

    /** Damage per second over the last ~3 seconds. */
    private double recentDps() {
        double sum = 0;
        for (double[] d : dmgLog) if (clock - d[0] <= 60) sum += d[1];
        return sum / 3.0;
    }

    private boolean recentlyHit(int ticks) { return !dmgLog.isEmpty() && clock - dmgLog.peekLast()[0] <= ticks; }

    /**
     * Eating takes ~1.6 s with no way to fight back. If the damage we have been taking, extended over that window with
     * a safety margin, still leaves us comfortably alive, eating is fine even in melee range.
     */
    public boolean budgetOk() {
        var p = MinecraftClient.getInstance().player;
        if (p == null) return false;
        return dev.nexopvp.utils.Rules.canAffordToEat(p.getHealth() + p.getAbsorptionAmount(), recentDps(), recentlyHit(10));
    }

    private boolean hasInstant() {
        var p = MinecraftClient.getInstance().player;
        return p != null && Inv.has(p, Inv::healPotion);
    }

    public void reset() { using = ""; usingTicks = 0; }

    /** Totem first, otherwise shield, in the off-hand. @return true if it clicked. */
    public boolean offhand(AiController ai) {
        AiConfig cfg = ConfigManager.get();
        MinecraftClient mc = ai.mc;
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || upkeepCd > 0 && --upkeepCd > 0) return false;
        upkeepCd = ai.target != null ? 2 : 6; // re-equip a totem fast after a pop while fighting
        if (p.isUsingItem() || p.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING)) return false;
        if (cfg.autoTotem) {
            int idx = Inv.find(p, st -> st.isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING));
            if (idx >= 0) { Inv.swapOffhand(mc, idx); return true; }
        }
        if (cfg.autoShield && !p.getOffHandStack().isOf(net.minecraft.item.Items.SHIELD)) {
            int idx = Inv.find(p, st -> st.isOf(net.minecraft.item.Items.SHIELD));
            if (idx >= 0) { Inv.swapOffhand(mc, idx); return true; }
        }
        return false;
    }

    /** @return true if survival is executing an action this tick (combat should not act). */
    public boolean tick(AiController ai) {
        AiConfig cfg = ConfigManager.get();
        MinecraftClient mc = ai.mc;
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return false;
        trackDamage(p);
        if (healCd > 0) healCd--;
        if (pearlCd > 0) pearlCd--;
        if (fireCd > 0) fireCd--;
        if (buffCd > 0) buffCd--;
        if (potionCd > 0) potionCd--;
        if (clutchCd > 0) clutchCd--;

        if (cfg.waterClutch && using.isEmpty() && clutch(ai, p, ai.target != null && ai.combat.active == dev.nexopvp.combat.CombatStyle.MACE)) return true;

        // 0. Eating / drinking in progress.
        if (!using.isEmpty()) {
            usingTicks++;
            boolean done = usingTicks > 3 && !p.isUsingItem();
            if (done || usingTicks > 70) { using = ""; usingTicks = 0; healCd = cfg.healDelay; Controls.use = false; return false; }
            Controls.use = true;
            return true;
        }

        Situation s = ai.sit;
        PlayerEntity t = ai.target;
        OpponentProfile prof = ai.profile;

        // 1. Off-hand management.
        if (offhand(ai)) return false;

        // 2/3. Combat-time decisions need a target.
        if (t != null && s != null) {
            double frac = s.myHpFrac;
            double threshold = healThreshold(ai);

            double theirFrac = (t.getHealth() + t.getAbsorptionAmount()) / t.getMaxHealth();
            // Finish them instead of eating when they are nearly dead, or when we are clearly winning the damage race.
            boolean closeToKill = s.dist < 4 && ((t.getHealth() + t.getAbsorptionAmount() <= 5 && frac > 0.35)
                    || (frac > 0.25 && theirFrac + 0.12 < frac));
            if (cfg.autoHeal && frac < threshold && healCd == 0 && !closeToKill) {
                boolean urgent = frac < 0.35;
                boolean instant = Inv.has(p, Inv::healPotion);
                // Slow healing (apples) only when out of melee range; instant potions any time.
                if (instant && (urgent || s.dist < 5.5 || cfg.healPriority.equals("POTION_FIRST"))) {
                    if (throwHealPotion(ai, p)) return true;
                }
                // Never start a 1.6s apple while they are sprinting at us (closing is blocks/tick; sprint ~0.28).
                boolean oldRule = (s.dist > 5.0 && (s.closing < 0.2 || s.dist > 9)) || (urgent && s.dist > 3.5 && s.closing < 0.05);
                boolean budgetRule = s.dist > 4.0 && budgetOk() && !recentlyHit(30); // low recent damage: the apple will not get us killed
                if (oldRule || budgetRule) {
                    if (startEating(ai, p, cfg, frac, urgent)) return true;
                }
            }

            if (cfg.autoPearl && pearlCd == 0 && Inv.has(p, st -> Inv.is(st, "ender_pearl"))) {
                // Escape: low HP, enemy close, nothing instant to heal with.
                boolean trapped = ai.move.cornered && frac < 0.5 && s.dist < 5;   // cornered and losing: get out
                if (((frac < 0.38 && s.dist < 7 && !Inv.has(p, Inv::healPotion)) || trapped || (ai.cantShake && !Inv.has(p, Inv::healPotion))
                            || (s.others >= 2 && frac < 0.45 && s.dist < 8)) && pearlSafe(p)) {
                    if (throwPearlAway(ai, p, t)) return true;
                }
                // Chase: healthy and the target is running far away.
                if (cfg.pursueFleeing && pearlSafe(p) && frac > 0.6 && s.dist > 14 && s.dist < 30 && s.closing < -0.15 && !cfg.resourceSaving) {
                    if (throwPearlAt(ai, p, t)) return true;
                }
            }
        }

        if (pickupTick(ai, p, s)) return true;
        if (cfg.potionLogic && potionTick(ai, p, t, s, cfg)) return true;

        // 4. Upkeep (rate-limited).
        if (fireCd == 0 && p.isOnFire() && !p.isTouchingWater() && Inv.has(p, st -> Inv.is(st, "water_bucket"))) {
            int w = Inv.bring(mc, st -> Inv.is(st, "water_bucket"), st -> 0);
            if (w >= 0) {
                Inv.select(p, w); p.setPitch(90f);
                startPickup(p); // count buckets before this one is emptied
                mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                fireCd = 100;
                return true;
            }
        }
        boolean calm = t == null || s == null || s.dist > 9;
        if (armorCd > 0) armorCd--;
        if (armorCd == 0 && cfg.autoArmor && calm) { armorCd = 20; if (upgradeArmor(mc, p)) return false; }
        boolean safe = (t == null || s == null || s.dist > 12) && (s == null || s.nearestOther > 7);
        if (cfg.autoEat && safe && healCd == 0 && p.getHungerManager().getFoodLevel() <= 7) {
            int f = Inv.bring(mc, Inv::safeFood, st -> 0);
            if (f >= 0) { Inv.select(p, f); beginUse("food"); return true; }
        }
        return false;
    }

    private void beginUse(String what) { using = what; usingTicks = 0; Controls.use = true; }

    private boolean startEating(AiController ai, ClientPlayerEntity p, AiConfig cfg, double frac, boolean urgent) {
        List<Predicate<ItemStack>> order = new ArrayList<>();
        Predicate<ItemStack> gap = st -> Inv.is(st, "golden_apple");
        Predicate<ItemStack> egap = st -> Inv.is(st, "enchanted_golden_apple");
        // Resource saving: keep enchanted apples for real emergencies.
        boolean allowEgap = !cfg.resourceSaving || frac < 0.5 || urgent;
        switch (cfg.healPriority) {
            case "EGAPPLE_FIRST" -> { if (allowEgap) order.add(egap); order.add(gap); if (!allowEgap) order.add(egap); }
            default -> { if (urgent && allowEgap) order.add(egap); order.add(gap); if (allowEgap) order.add(egap); }
        }
        for (Predicate<ItemStack> pred : order) {
            if (Inv.has(p, pred)) {
                int slot = Inv.bring(ai.mc, pred, st -> 0);
                if (slot < 0) continue;
                Inv.select(p, slot);
                beginUse("apple");
                ai.tracker.noteHeal(1);
                return true;
            }
        }
        return false;
    }

    private boolean throwHealPotion(AiController ai, ClientPlayerEntity p) {
        int slot = Inv.bring(ai.mc, Inv::healPotion, st -> Inv.id(st).equals("splash_potion") ? 1 : 0);
        if (slot < 0) return false;
        ItemStack st = p.getInventory().getStack(slot);
        Inv.select(p, slot);
        if (Inv.id(st).equals("splash_potion")) {
            p.setPitch(90f); // splash at our own feet: full effect, instant
            ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
            healCd = 6;
            ai.tracker.noteHeal(1);
            return true;
        }
        beginUse("potion"); // drinkable
        ai.tracker.noteHeal(1);
        return true;
    }

    /** A pearl teleport costs 5 damage: only throw when that cannot kill us. */
    private boolean pearlSafe(ClientPlayerEntity p) {
        return p.getHealth() > 5.5 || p.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING);
    }

    private boolean throwPearl(AiController ai, ClientPlayerEntity p, PlayerEntity t, boolean escape) {
        if (ai.mc.world == null) return false;
        // A pearl flies for 1-2 seconds: aim where a chased target will be, not where it was.
        Vec3d aimAt = escape ? t.getEntityPos() : t.getEntityPos().add(ai.motion.velocity().multiply(18));
        PearlPlanner.Plan plan = PearlPlanner.plan(p, ai.mc.world, aimAt, escape);
        if (plan == null) return false; // no landing spot we trust: do not throw blind
        int slot = Inv.bring(ai.mc, st -> Inv.is(st, "ender_pearl"), st -> 0);
        if (slot < 0) return false;
        Inv.select(p, slot);
        p.setYaw(plan.yaw()); p.setPitch(plan.pitch());
        ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
        pearlCd = escape ? 160 : 200; if (escape) healCd = 10;
        ai.tracker.notePearl();
        return true;
    }

    /** Used by the mace combo: pearl straight at the target if it is safe to teleport. */
    public boolean pearlIn(AiController ai, ClientPlayerEntity p, PlayerEntity t) {
        if (pearlCd > 0 || !pearlSafe(p) || !Inv.has(p, st -> Inv.is(st, "ender_pearl"))) return false;
        return throwPearl(ai, p, t, false);
    }

    private boolean throwPearlAway(AiController ai, ClientPlayerEntity p, PlayerEntity t) { return throwPearl(ai, p, t, true); }

    private boolean throwPearlAt(AiController ai, ClientPlayerEntity p, PlayerEntity t) { return throwPearl(ai, p, t, false); }

    // ---- water-bucket clutch ----

    /** Height of free fall below us; 99 if far. {@code water[0]} is set if a non-lava fluid would catch us. */
    private static double groundDist(net.minecraft.client.world.ClientWorld w, ClientPlayerEntity p, boolean[] water) {
        for (int i = 0; i < 48; i++) {
            BlockPos b = p.getBlockPos().down(i);
            var fs = w.getFluidState(b);
            if (!fs.isEmpty() && !fs.isIn(FluidTags.LAVA)) { water[0] = true; return p.getY() - (b.getY() + 1); }
            var st = w.getBlockState(b);
            if (!st.isAir() && !st.getCollisionShape(w, b).isEmpty()) return p.getY() - (b.getY() + 1);
        }
        return 99;
    }

    /** Also used by the elytra dive, where a miss must still be caught. */
    public boolean clutch(AiController ai, ClientPlayerEntity p, boolean diving) {
        if (p.isOnGround() || p.isTouchingWater() || p.isGliding() || p.getAbilities().flying || ai.mc.world == null) return false;
        double vy = p.getVelocity().y;
        if (vy > -0.55) return false;
        boolean[] water = {false};
        double gh = groundDist(ai.mc.world, p, water);
        if (water[0] || gh > 40) return false;
        double dmg = Math.max(0, p.fallDistance + gh - 3) * Inv.fallFactor(p);
        if (diving ? dmg < p.getHealth() - 3 : (dmg < 4 && dmg < p.getHealth() - 2)) return false; // survivable: water would also waste a mace smash
        boolean bucket = Inv.has(p, st -> Inv.is(st, "water_bucket"));
        boolean wind = Inv.has(p, st -> Inv.is(st, "wind_charge"));
        double trigger = 2.0 + Math.abs(vy) * 1.5;
        if (bucket) {
            if (gh > 12) return false;
            int slot = Inv.bring(ai.mc, st -> Inv.is(st, "water_bucket"), st -> 0);
            if (slot < 0) return false;
            Inv.select(p, slot);
            p.setPitch(90f);
            if (gh <= trigger && clutchCd == 0) {
                startPickup(p);
                ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                clutchCd = 6;
            }
            return true;
        }
        if (wind && dmg >= p.getHealth() - 1 && gh <= 3.5 && clutchCd == 0) {
            int slot = Inv.bring(ai.mc, st -> Inv.is(st, "wind_charge"), st -> 0);
            if (slot < 0) return false;
            Inv.select(p, slot);
            p.setPitch(90f);
            ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
            clutchCd = 10;
            return true;
        }
        return false;
    }

    // ---- potions ----

    private static boolean drinkable(ItemStack st) { return Inv.id(st).equals("potion"); }

    private boolean potionTick(AiController ai, ClientPlayerEntity p, PlayerEntity t, Situation s, AiConfig cfg) {
        boolean far = t == null || s == null || s.dist > 4.6;   // splash radius is 4: keep the enemy outside it
        if (far && buffCd == 0 && !p.isUsingItem()) {
            buffCd = 30;
            List<RegistryEntry<StatusEffect>> want = new ArrayList<>(List.of(StatusEffects.STRENGTH, StatusEffects.SPEED, StatusEffects.RESISTANCE));
            if (p.getHealth() < p.getMaxHealth() * 0.8) want.add(StatusEffects.REGENERATION);
            if (p.isOnFire()) want.add(StatusEffects.FIRE_RESISTANCE);
            for (RegistryEntry<StatusEffect> e : want) {
                if (p.hasStatusEffect(e)) continue;
                // Splash potions work instantly at our own feet: preferred, it is how people buff in a duel.
                int sp = Inv.bring(ai.mc, st -> Inv.id(st).equals("splash_potion") && Inv.potionHas(st, e), st -> 0);
                if (sp >= 0) {
                    Inv.select(p, sp);
                    p.setPitch(90f);
                    ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                    buffCd = 12;
                    return true;
                }
                if (t == null || s == null || s.dist > 8) {
                    int slot = Inv.bring(ai.mc, st -> drinkable(st) && Inv.potionHas(st, e), st -> 0);
                    if (slot >= 0) { Inv.select(p, slot); beginUse("buff"); return true; }
                }
            }
        }
        if (cfg.offensivePotions && t != null && s != null && potionCd == 0 && s.dist > 3.5 && s.dist < 9 && s.myHpFrac > 0.35) {
            boolean finish = t.getHealth() <= 14;
            int slot = Inv.bring(ai.mc, st -> Inv.id(st).equals("splash_potion") && (
                    (finish && Inv.potionHas(st, StatusEffects.INSTANT_DAMAGE))
                    || Inv.potionHas(st, StatusEffects.SLOWNESS) || Inv.potionHas(st, StatusEffects.WEAKNESS)
                    || Inv.potionHas(st, StatusEffects.POISON)), st -> Inv.potionHas(st, StatusEffects.INSTANT_DAMAGE) ? 2 : 0);
            if (slot >= 0) {
                Inv.select(p, slot);
                Aim.toward(p, t.getEntityPos().add(0, 0.3, 0), 180f);
                ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                potionCd = 100;
                return true;
            }
            potionCd = 20;
        }
        return false;
    }

    /** Shift-click spare armor into any empty armor slot. (Replacing worn-out pieces is not implemented.) */
    private static double armorScore(ItemStack st) {
        if (st.isEmpty()) return -1;
        double dur = st.getMaxDamage() > 0 ? 1.0 - st.getDamage() / (double) st.getMaxDamage() : 1.0;
        return Inv.tier(st) * 100 + dur * 50;
    }

    /**
     * Fills empty armor slots and upgrades worn pieces: a higher tier, or a fresh piece replacing one under ~25%
     * durability. The swap uses a hotbar SWAP click on the armor slot (screen-handler slots 5..8 = head..feet);
     * pieces from the main inventory are first moved to the spare hotbar slot. Done only when no enemy is close.
     * @return true if it clicked something this tick
     */
    private boolean upgradeArmor(MinecraftClient mc, ClientPlayerEntity p) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        String[] suffix = {"_helmet", "_chestplate", "_leggings", "_boots"};
        for (int i = 0; i < 4; i++) {
            ItemStack worn = p.getEquippedStack(slots[i]);
            if (i == 1 && Inv.is(worn, "elytra")) continue; // elytra is worn on purpose
            final String suf = suffix[i];
            int bestIdx = -1;
            double bestScore = -1;
            for (int k = 0; k < 36; k++) {
                ItemStack st = p.getInventory().getStack(k);
                if (st.isEmpty() || !Inv.id(st).endsWith(suf)) continue;
                double sc = armorScore(st);
                if (sc > bestScore && dev.nexopvp.utils.Rules.armorUpgrade(worn.isEmpty(), armorScore(worn), sc)) { bestScore = sc; bestIdx = k; }
            }
            if (bestIdx < 0) continue;
            int sync = p.playerScreenHandler.syncId;
            int hot = bestIdx;
            if (bestIdx >= 9) {
                mc.interactionManager.clickSlot(sync, Inv.handler(bestIdx), Inv.SPARE, SlotActionType.SWAP, p);
                hot = Inv.SPARE;
            }
            mc.interactionManager.clickSlot(sync, 5 + i, hot, SlotActionType.SWAP, p);
            return true;
        }
        return false;
    }
}
