package dev.nexopvp.utils;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;

import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Inventory helpers. Item types are matched by registry path (e.g. "netherite_sword", "mace") rather
 * than Items.* constants, so new 1.21.x items (copper tools, spears) work without version-specific fields.
 */
public final class Inv {
    private Inv() {}

    /** Hotbar slot used as the swap-in slot when a needed item sits in the main inventory. */
    public static final int SPARE = 8;
    private static final Set<String> BAD_FOOD = Set.of("rotten_flesh", "spider_eye", "pufferfish", "poisonous_potato",
            "chorus_fruit", "suspicious_stew", "raw_chicken", "golden_apple", "enchanted_golden_apple", "glow_berries", "sweet_berries");

    public static String id(ItemStack s) { return s == null || s.isEmpty() ? "" : Registries.ITEM.getId(s.getItem()).getPath(); }
    public static boolean is(ItemStack s, String id) { return id(s).equals(id); }
    public static boolean sword(ItemStack s) { return id(s).endsWith("_sword"); }
    public static boolean axe(ItemStack s) { return id(s).endsWith("_axe"); }
    public static boolean spear(ItemStack s) { return id(s).endsWith("_spear"); }
    /** Level of an enchantment (matched by the end of its id, e.g. "lunge") on a stack; 0 if absent. */
    public static int enchantLevel(ItemStack s, String idSuffix) {
        if (s.isEmpty()) return 0;
        var ench = s.getEnchantments();
        for (var e : ench.getEnchantments()) if (e.getIdAsString().endsWith(idSuffix)) return ench.getLevel(e);
        return 0;
    }

    /** Feather Falling level on the worn boots (0 if none). Each level cuts fall damage by about 12%. */
    public static int featherFalling(net.minecraft.entity.player.PlayerEntity p) {
        var boots = p.getEquippedStack(net.minecraft.entity.EquipmentSlot.FEET);
        if (boots.isEmpty()) return 0;
        var ench = boots.getEnchantments();
        for (var e : ench.getEnchantments()) if (e.getIdAsString().endsWith("feather_falling")) return ench.getLevel(e);
        return 0;
    }

    /** Multiplier on fall damage from the worn boots. */
    public static double fallFactor(net.minecraft.entity.player.PlayerEntity p) { return 1.0 - Math.min(0.8, 0.12 * featherFalling(p)); }

    public static boolean bowItem(ItemStack s) { return is(s, "bow") || is(s, "crossbow"); }
    public static boolean mace(ItemStack s) { return is(s, "mace"); }
    public static boolean meleeWeapon(ItemStack s) { return sword(s) || axe(s) || mace(s) || spear(s); }
    public static boolean swordOrAxe(ItemStack s) { return sword(s) || axe(s); }
    public static boolean healPotion(ItemStack s) {
        String i = id(s);
        if (!i.equals("splash_potion") && !i.equals("potion")) return false;
        PotionContentsComponent pc = s.get(DataComponentTypes.POTION_CONTENTS);
        if (pc == null) return false;
        for (StatusEffectInstance e : pc.getEffects()) {
            if (e.getEffectType().value() == StatusEffects.INSTANT_HEALTH.value()) return true;
        }
        return false;
    }
    /** Does this (drinkable or splash) potion carry the given effect? */
    public static boolean potionHas(ItemStack s, net.minecraft.registry.entry.RegistryEntry<net.minecraft.entity.effect.StatusEffect> effect) {
        String i = id(s);
        if (!i.equals("splash_potion") && !i.equals("potion")) return false;
        PotionContentsComponent pc = s.get(DataComponentTypes.POTION_CONTENTS);
        if (pc == null) return false;
        for (StatusEffectInstance e : pc.getEffects()) if (e.getEffectType().value() == effect.value()) return true;
        return false;
    }

    public static boolean arrow(ItemStack s) {
        String i = id(s);
        return i.equals("arrow") || i.equals("tipped_arrow") || i.equals("spectral_arrow");
    }
    public static boolean slowFallingArrow(ItemStack s) {
        if (!is(s, "tipped_arrow")) return false;
        PotionContentsComponent pc = s.get(DataComponentTypes.POTION_CONTENTS);
        if (pc == null) return false;
        for (StatusEffectInstance e : pc.getEffects()) if (e.getEffectType().value() == StatusEffects.SLOW_FALLING.value()) return true;
        return false;
    }

    /** Swap an inventory stack with a hotbar slot. */
    public static void swapHotbar(MinecraftClient mc, int invIdx, int hotbar) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, handler(invIdx), hotbar, SlotActionType.SWAP, p);
    }

    /** Drop a whole stack (ctrl-drop). */
    public static void dropStack(MinecraftClient mc, int invIdx) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, handler(invIdx), 1, SlotActionType.THROW, p);
    }

    public static boolean safeFood(ItemStack s) {
        return !s.isEmpty() && s.contains(DataComponentTypes.FOOD) && !BAD_FOOD.contains(id(s));
    }

    /** Material tier for choosing the best weapon/armor of a kind. */
    public static int tier(ItemStack s) {
        String i = id(s);
        if (i.startsWith("netherite")) return 6;
        if (i.startsWith("diamond")) return 5;
        if (i.startsWith("iron")) return 4;
        if (i.startsWith("copper") || i.startsWith("stone")) return 3;
        if (i.startsWith("golden")) return 2;
        if (i.startsWith("wooden")) return 1;
        return 0;
    }

    /** Player-inventory index (0-8 hotbar, 9-35 main) to PlayerScreenHandler slot id. */
    public static int handler(int invIdx) { return invIdx < 9 ? 36 + invIdx : invIdx; }

    public static int count(ClientPlayerEntity p, Predicate<ItemStack> f) {
        int n = 0;
        for (int i = 0; i < 36; i++) { ItemStack s = p.getInventory().getStack(i); if (!s.isEmpty() && f.test(s)) n += s.getCount(); }
        ItemStack off = p.getOffHandStack();
        if (!off.isEmpty() && f.test(off)) n += off.getCount();
        return n;
    }

    public static boolean has(ClientPlayerEntity p, Predicate<ItemStack> f) { return count(p, f) > 0; }

    /** First matching inventory index (0..35) or -1. */
    public static int find(ClientPlayerEntity p, Predicate<ItemStack> f) {
        for (int i = 0; i < 36; i++) { ItemStack s = p.getInventory().getStack(i); if (!s.isEmpty() && f.test(s)) return i; }
        return -1;
    }

    public static void select(ClientPlayerEntity p, int hotbar) {
        if (hotbar >= 0 && hotbar < 9 && p.getInventory().getSelectedSlot() != hotbar) p.getInventory().setSelectedSlot(hotbar);
    }

    /**
     * Ensure the best matching item is on the hotbar and return its hotbar slot (or -1 if none exists).
     * If it only exists in the main inventory it is swapped into SPARE with a SWAP click.
     */
    public static int bring(MinecraftClient mc, Predicate<ItemStack> f, ToIntFunction<ItemStack> score) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return -1;
        int best = -1, bs = Integer.MIN_VALUE;
        for (int i = 0; i < 36; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isEmpty() || !f.test(s)) continue;
            int sc = score.applyAsInt(s) * 2 + (i < 9 ? 1 : 0);
            if (sc > bs) { bs = sc; best = i; }
        }
        if (best < 0) return -1;
        if (best < 9) return best;
        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, handler(best), SPARE, SlotActionType.SWAP, p);
        return SPARE;
    }

    /** Swap an inventory stack with the off-hand (button 40 = off-hand swap). */
    public static void swapOffhand(MinecraftClient mc, int invIdx) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, handler(invIdx), 40, SlotActionType.SWAP, p);
    }

    /** Shift-click an inventory stack: equips armor into an empty armor slot. */
    public static void quickMove(MinecraftClient mc, int invIdx) {
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, handler(invIdx), 0, SlotActionType.QUICK_MOVE, p);
    }
}
