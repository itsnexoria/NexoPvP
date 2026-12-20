package dev.nexopvp.ai;

import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/**
 * What the AI is actually carrying. Rescanned about once a second (and when the inventory changes), it
 * makes decisions depend on the real kit instead of a fixed idea of the fight:
 *  - supply(style) scales how attractive each combat style is (24 crystals and obsidian vs 2 crystals)
 *  - aggressionShift() makes the AI bolder with totems and plenty of healing, and more careful when empty-handed
 *  - the dashboard, HUD and LLM snapshot all show this kit
 */
public final class Loadout {
    public int swordTier, axeTier, maceTier, spearTier;
    public int crystals, obsidian, windCharges, pearls, gapples, egapples, healPotions, totems, fireworks, shields, buffPotions, splashDebuffs, waterBuckets;
    public boolean elytraWorn, shieldOffhand, totemOffhand;
    public double armorScore;          // 0..1, enchant-agnostic: tier and durability of worn armor
    private int scannedAt = -1000;

    public boolean stale(int tick) { return tick - scannedAt >= 20; }

    public void scan(ClientPlayerEntity p, int tick) {
        scannedAt = tick;
        swordTier = axeTier = maceTier = spearTier = 0;
        crystals = obsidian = windCharges = pearls = gapples = egapples = healPotions = totems = fireworks = shields = buffPotions = splashDebuffs = waterBuckets = 0;
        for (int i = 0; i < 37; i++) {
            ItemStack s = i < 36 ? p.getInventory().getStack(i) : p.getOffHandStack();
            if (s.isEmpty()) continue;
            String id = Inv.id(s);
            int n = s.getCount();
            if (Inv.sword(s)) swordTier = Math.max(swordTier, Inv.tier(s));
            else if (Inv.axe(s)) axeTier = Math.max(axeTier, Inv.tier(s));
            else if (Inv.mace(s)) maceTier = Math.max(maceTier, Math.max(1, Inv.tier(s)) + 4);
            else if (Inv.spear(s)) spearTier = Math.max(spearTier, Inv.tier(s));
            switch (id) {
                case "end_crystal" -> crystals += n;
                case "obsidian" -> obsidian += n;
                case "wind_charge" -> windCharges += n;
                case "ender_pearl" -> pearls += n;
                case "golden_apple" -> gapples += n;
                case "enchanted_golden_apple" -> egapples += n;
                case "totem_of_undying" -> totems += n;
                case "firework_rocket" -> fireworks += n;
                case "shield" -> shields += n;
                case "water_bucket" -> waterBuckets += n;
                default -> {}
            }
            if (Inv.healPotion(s)) healPotions += n;
        }
        shieldOffhand = p.getOffHandStack().isOf(Items.SHIELD);
        totemOffhand = p.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING);
        elytraWorn = Inv.is(p.getEquippedStack(EquipmentSlot.CHEST), "elytra");

        double sum = 0;
        for (EquipmentSlot sl : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack a = p.getEquippedStack(sl);
            if (a.isEmpty()) continue;
            double dur = a.getMaxDamage() > 0 ? 1.0 - a.getDamage() / (double) a.getMaxDamage() : 1.0;
            sum += Inv.tier(a) / 6.0 * (0.5 + 0.5 * dur);
        }
        armorScore = sum / 4.0;
    }

    public int healing() { return gapples + egapples * 2 + healPotions; }

    /** 0..1: how well stocked we are for a style (0 = cannot, 1 = fully equipped). */
    public double supply(CombatStyle s) {
        return switch (s) {
            case SWORD -> swordTier / 6.0;
            case AXE -> axeTier / 6.0;
            case MACE -> maceTier > 0 ? Math.min(1.0, 0.45 + Math.min(windCharges, 6) / 12.0 + (maceTier - 4) / 20.0) : 0;
            case SPEAR -> spearTier / 6.0;
            case CRIT -> Math.max(swordTier, axeTier) / 6.0;
            case SHIELD -> shields > 0 || shieldOffhand ? 0.6 : 0;
            case CRYSTAL -> crystals > 0 && obsidian > 0 ? Math.min(crystals, 16) / 16.0 * 0.7 + Math.min(obsidian, 8) / 8.0 * 0.3 : 0;
        };
    }

    /** Percentage points added to the aggression setting based on how well kitted-out we are. */
    public int aggressionShift() {
        int shift = 0;
        if (totems > 0 || totemOffhand) shift += 6;
        if (healing() >= 4) shift += 4;
        if (healing() == 0 && totems == 0) shift -= 12;
        if (armorScore < 0.35) shift -= 6;
        if (armorScore > 0.75) shift += 3;
        return shift;
    }

    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append("Weapons:");
        if (swordTier > 0) sb.append(" sword");
        if (axeTier > 0) sb.append(" axe");
        if (maceTier > 0) sb.append(" mace");
        if (spearTier > 0) sb.append(" spear");
        if (swordTier + axeTier + maceTier + spearTier == 0) sb.append(" none");
        sb.append("  Healing: ").append(gapples).append(" gapple, ").append(egapples).append(" egapple, ").append(healPotions).append(" potion");
        sb.append("  Totems ").append(totems).append("  Pearls ").append(pearls);
        if (crystals > 0) sb.append("  Crystals ").append(crystals).append(" / obsidian ").append(obsidian);
        if (windCharges > 0) sb.append("  Wind charges ").append(windCharges);
        if (waterBuckets > 0) sb.append("  Water bucket");
        if (elytraWorn) sb.append("  Elytra").append(fireworks > 0 ? " + " + fireworks + " rockets" : "");
        sb.append("  Armor ").append(Math.round(armorScore * 100)).append("%");
        return sb.toString();
    }
}
