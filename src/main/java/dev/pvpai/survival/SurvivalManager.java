package dev.pvpai.survival;

import dev.pvpai.ai.AiController;
import dev.pvpai.ai.decision.Situation;
import dev.pvpai.ai.memory.OpponentProfile;
import dev.pvpai.config.AiConfig;
import dev.pvpai.config.ConfigManager;
import dev.pvpai.utils.Aim;
import dev.pvpai.utils.Controls;
import dev.pvpai.utils.Inv;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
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
    private int healCd, pearlCd, upkeepCd, usingTicks, fireCd;
    private String using = "";

    public boolean isBusy() { return !using.isEmpty(); }

    public int healItemCount(ClientPlayerEntity p) {
        return Inv.count(p, s -> Inv.is(s, "golden_apple") || Inv.is(s, "enchanted_golden_apple") || Inv.healPotion(s));
    }

    /** Could we start healing right now without being punished for it? */
    public boolean canHealSafely(Situation s) {
        return s != null && s.healItems > 0 && (s.dist > 5.0 || hasInstant());
    }

    private boolean hasInstant() {
        var p = MinecraftClient.getInstance().player;
        return p != null && Inv.has(p, Inv::healPotion);
    }

    public void reset() { using = ""; usingTicks = 0; }

    /** @return true if survival is executing an action this tick (combat should not act). */
    public boolean tick(AiController ai) {
        AiConfig cfg = ConfigManager.get();
        MinecraftClient mc = ai.mc;
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return false;
        if (healCd > 0) healCd--;
        if (pearlCd > 0) pearlCd--;
        if (upkeepCd > 0) upkeepCd--;
        if (fireCd > 0) fireCd--;

        // 0. Eating / drinking in progress.
        if (!using.isEmpty()) {
            usingTicks++;
            boolean done = usingTicks > 3 && !p.isUsingItem();
            if (done || usingTicks > 70) { using = ""; usingTicks = 0; healCd = 8; Controls.use = false; return false; }
            Controls.use = true;
            return true;
        }

        Situation s = ai.sit;
        PlayerEntity t = ai.target;
        OpponentProfile prof = ai.profile;

        // 1. Off-hand management.
        if (upkeepCd == 0) {
            upkeepCd = 6;
            boolean hasTotemOff = p.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING);
            if (cfg.autoTotem && !hasTotemOff && !p.isUsingItem()) {
                int idx = Inv.find(p, st -> st.isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING));
                if (idx >= 0) { Inv.swapOffhand(mc, idx); return false; }
            }
            if (cfg.autoShield && !hasTotemOff && !p.getOffHandStack().isOf(net.minecraft.item.Items.SHIELD) && !p.isUsingItem()) {
                int idx = Inv.find(p, st -> st.isOf(net.minecraft.item.Items.SHIELD));
                if (idx >= 0) { Inv.swapOffhand(mc, idx); return false; }
            }
        }

        // 2/3. Combat-time decisions need a target.
        if (t != null && s != null) {
            double frac = s.myHpFrac;
            double threshold = cfg.healBelowPercent / 100.0 + (prof != null ? prof.healBonus / 100.0 : 0);

            if (cfg.autoHeal && frac < threshold && healCd == 0) {
                boolean urgent = frac < 0.35;
                boolean instant = Inv.has(p, Inv::healPotion);
                // Slow healing (apples) only when out of melee range; instant potions any time.
                if (instant && (urgent || s.dist < 5.5 || cfg.healPriority.equals("POTION_FIRST"))) {
                    if (throwHealPotion(ai, p)) return true;
                }
                // Never start a 1.6s apple while they are sprinting at us (closing is blocks/tick; sprint ~0.28).
                if ((s.dist > 5.0 && (s.closing < 0.2 || s.dist > 9)) || (urgent && s.dist > 3.5 && s.closing < 0.05)) {
                    if (startEating(ai, p, cfg, frac, urgent)) return true;
                }
            }

            if (cfg.autoPearl && pearlCd == 0 && Inv.has(p, st -> Inv.is(st, "ender_pearl"))) {
                // Escape: low HP, enemy close, nothing instant to heal with.
                if (frac < 0.30 && s.dist < 7 && !Inv.has(p, Inv::healPotion)) {
                    if (throwPearlAway(ai, p, t)) return true;
                }
                // Chase: healthy and the target is running far away.
                if (cfg.pursueFleeing && frac > 0.6 && s.dist > 14 && s.dist < 30 && s.closing < -0.15 && !cfg.resourceSaving) {
                    if (throwPearlAt(ai, p, t)) return true;
                }
            }
        }

        // 4. Upkeep (rate-limited).
        if (fireCd == 0 && p.isOnFire() && !p.isTouchingWater() && Inv.has(p, st -> Inv.is(st, "water_bucket"))) {
            int w = Inv.bring(mc, st -> Inv.is(st, "water_bucket"), st -> 0);
            if (w >= 0) {
                Inv.select(p, w); p.setPitch(90f);
                mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                fireCd = 100;
                return true;
            }
        }
        if (upkeepCd == 3 && cfg.autoArmor) equipMissingArmor(mc, p);
        boolean safe = t == null || s == null || s.dist > 12;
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

    private boolean throwPearlAway(AiController ai, ClientPlayerEntity p, PlayerEntity t) {
        int slot = Inv.bring(ai.mc, st -> Inv.is(st, "ender_pearl"), st -> 0);
        if (slot < 0) return false;
        Inv.select(p, slot);
        float yaw = Aim.yawTo(p.getEntityPos(), t.getEntityPos()) + 180f;
        p.setYaw(yaw); p.setPitch(-32f);
        ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
        pearlCd = 160; healCd = 10;
        ai.tracker.notePearl();
        return true;
    }

    private boolean throwPearlAt(AiController ai, ClientPlayerEntity p, PlayerEntity t) {
        int slot = Inv.bring(ai.mc, st -> Inv.is(st, "ender_pearl"), st -> 0);
        if (slot < 0) return false;
        Inv.select(p, slot);
        double d = p.distanceTo(t);
        Vec3d aim = t.getEntityPos().add(0, t.getHeight() + d * 0.12, 0); // lob: aim above to compensate for gravity
        Aim.stepTo(p, Aim.yawTo(p.getEyePos(), aim), Aim.pitchTo(p.getEyePos(), aim), 180f);
        ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
        pearlCd = 200;
        ai.tracker.notePearl();
        return true;
    }

    /** Shift-click spare armor into any empty armor slot. (Replacing worn-out pieces is not implemented.) */
    private void equipMissingArmor(MinecraftClient mc, ClientPlayerEntity p) {
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        String[] suffix = {"_helmet", "_chestplate", "_leggings", "_boots"};
        for (int i = 0; i < 4; i++) {
            if (!p.getEquippedStack(slots[i]).isEmpty()) continue;
            final String suf = suffix[i];
            int idx = Inv.find(p, st -> Inv.id(st).endsWith(suf));
            if (idx >= 0) { Inv.quickMove(mc, idx); return; }
        }
    }
}
