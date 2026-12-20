package dev.nexopvp.ai.decision;

import dev.nexopvp.targeting.MotionTracker;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/** Immutable-ish snapshot of the fight, rebuilt every decision tick. Everything strategies score against. */
public final class Situation {
    public double dist, reach;
    public double myHp, myMax, myHpFrac, tHp, tHpFrac;
    public double myArmor, tArmor, myArmorDur;
    public double closing, tSpeed;
    public boolean tBlocking, tHasTotem, tOnGround, tHasShield, tInWater, meOnGround, tUsingItem;
    public String tWeapon = "none";
    public int healItems, nearbyCrystals;
    public boolean cornered, hazard;
    /** Multi-opponent awareness: other enemies within 14 blocks and the distance to the nearest of them. */
    public int others;
    public double nearestOther = 99;
    /** Predicted next opponent action (SequenceModel), 0..1. */
    public double pSwing, pBlock, pHeal, pRetreat, pApproach;
    /** The opponent's shield is knocked out (we axed it recently), so blocking cannot protect them. */
    public boolean tShieldDown;
    /** Their totem just popped: they are fragile, press the attack. */
    public boolean tPopped;
    /** Loadout summary used by features/LLM. */
    public double crystalSupply, maceSupply;
    /** 0..1: how dangerous this opponent is to me right now. */
    public double threat;
    /** 0..1: overall risk of continuing to fight (threat x my vulnerability). */
    public double risk;

    public static Situation build(ClientPlayerEntity me, PlayerEntity t, MotionTracker mt, int healItems, boolean cornered, boolean hazard) {
        Situation s = new Situation();
        s.dist = me.distanceTo(t);
        s.reach = Aim.reach(me, t);
        s.myHp = me.getHealth() + me.getAbsorptionAmount();
        s.myMax = Math.max(1, me.getMaxHealth());
        s.myHpFrac = Math.min(1.0, s.myHp / s.myMax);
        s.tHp = t.getHealth() + t.getAbsorptionAmount();
        s.tHpFrac = Math.min(1.0, s.tHp / Math.max(1, t.getMaxHealth()));
        s.myArmor = me.getArmor();
        s.tArmor = t.getArmor();
        s.myArmorDur = armorDurability(me);
        s.closing = mt.closingSpeed;
        s.tSpeed = mt.velocity().horizontalLength();
        s.tBlocking = t.isBlocking();
        s.tHasTotem = t.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING) || t.getMainHandStack().isOf(Items.TOTEM_OF_UNDYING);
        s.tHasShield = t.getOffHandStack().isOf(Items.SHIELD) || t.getMainHandStack().isOf(Items.SHIELD);
        s.tOnGround = t.isOnGround();
        s.tInWater = t.isTouchingWater();
        s.meOnGround = me.isOnGround();
        s.tUsingItem = t.isUsingItem() && !s.tBlocking;
        s.healItems = healItems;
        s.cornered = cornered;
        s.hazard = hazard;

        ItemStack main = t.getMainHandStack();
        s.tWeapon = Inv.mace(main) ? "mace" : Inv.axe(main) ? "axe" : Inv.spear(main) ? "spear" : Inv.sword(main) ? "sword"
                : Inv.is(main, "end_crystal") ? "crystal" : "other";
        s.nearbyCrystals = net.minecraft.client.MinecraftClient.getInstance().world.getEntitiesByClass(EndCrystalEntity.class, t.getBoundingBox().expand(8), e -> true).size();

        double w = switch (s.tWeapon) { case "mace" -> 0.85; case "axe" -> 0.75; case "spear" -> 0.7; case "sword" -> 0.6; case "crystal" -> 0.8; default -> 0.3; };
        s.threat = clamp(w * 0.4 + (s.tArmor / 20.0) * 0.15 + (1 - s.myHpFrac) * 0.2 + clamp(s.closing * 3, 0, 1) * 0.05
                + (s.tHasTotem ? 0.05 : 0) + Math.min(0.15, s.nearbyCrystals * 0.05) + Math.max(0, s.tHpFrac - s.myHpFrac) * 0.15);
        double vuln = (1 - s.myHpFrac) * 0.6 + (1 - s.myArmorDur) * 0.15 + (s.healItems == 0 ? 0.25 : 0);
        s.risk = clamp(s.threat * 0.5 + vuln * 0.5);
        return s;
    }

    /**
     * Cheap per-tick refresh of fast-changing fields. Full rebuilds only happen every N decision ticks,
     * so without this attack timing and heal checks would run on data up to N ticks old.
     */
    public void refresh(ClientPlayerEntity me, PlayerEntity t, MotionTracker mt) {
        dist = me.distanceTo(t);
        reach = Aim.reach(me, t);
        myHp = me.getHealth() + me.getAbsorptionAmount();
        myHpFrac = Math.min(1.0, myHp / myMax);
        tHp = t.getHealth() + t.getAbsorptionAmount();
        tHpFrac = Math.min(1.0, tHp / Math.max(1, t.getMaxHealth()));
        closing = mt.closingSpeed;
        tBlocking = t.isBlocking();
        meOnGround = me.isOnGround();
        tOnGround = t.isOnGround();
    }

    private static double armorDurability(ClientPlayerEntity p) {
        double sum = 0; int n = 0;
        for (EquipmentSlot sl : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack st = p.getEquippedStack(sl);
            if (st.isEmpty() || st.getMaxDamage() <= 0) continue;
            sum += 1.0 - st.getDamage() / (double) st.getMaxDamage();
            n++;
        }
        return n == 0 ? 0 : sum / n;
    }

    private static double clamp(double v) { return clamp(v, 0, 1); }
    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
}
