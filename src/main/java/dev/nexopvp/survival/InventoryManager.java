package dev.nexopvp.survival;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * While calm, arranges the hotbar into a stable layout (weapons first, then healing, buffs, pearls, utility) so
 * every item is always in the same slot. Slot 9 stays free as the swap buffer. One click per ~10 ticks.
 * Only categories you actually carry take a slot, in a fixed priority order. Optional junk dropping.
 */
public final class InventoryManager {
    private int cd = 40;

    private record Cat(String name, Predicate<ItemStack> test) {}

    private static boolean id(ItemStack s, String n) { return Inv.is(s, n); }

    private static boolean buff(ItemStack s) {
        String i = Inv.id(s);
        if (!i.equals("potion") && !i.equals("splash_potion")) return false;
        return Inv.potionHas(s, net.minecraft.entity.effect.StatusEffects.STRENGTH) || Inv.potionHas(s, net.minecraft.entity.effect.StatusEffects.SPEED)
                || Inv.potionHas(s, net.minecraft.entity.effect.StatusEffects.RESISTANCE);
    }

    /** Fixed priority order; the first 8 categories that exist in the inventory get hotbar slots 1..8. */
    private static List<Cat> layout(boolean elytra) {
        List<Cat> l = new ArrayList<>();
        l.add(new Cat("sword", Inv::sword));
        l.add(new Cat("axe", Inv::axe));
        l.add(new Cat("mace", Inv::mace));
        l.add(new Cat("spear", Inv::spear));
        l.add(new Cat("crystal", s -> id(s, "end_crystal")));
        l.add(new Cat("obsidian", s -> id(s, "obsidian")));
        l.add(new Cat("egap", s -> id(s, "enchanted_golden_apple")));
        l.add(new Cat("gap", s -> id(s, "golden_apple")));
        l.add(new Cat("heal", s -> Inv.healPotion(s) && !buff(s)));
        l.add(new Cat("buff", InventoryManager::buff));
        l.add(new Cat("pearl", s -> id(s, "ender_pearl")));
        l.add(new Cat("wind", s -> id(s, "wind_charge")));
        l.add(new Cat("water", s -> id(s, "water_bucket")));
        if (elytra) l.add(new Cat("rocket", s -> id(s, "firework_rocket")));
        l.add(new Cat("web", s -> id(s, "cobweb")));
        l.add(new Cat("bow", Inv::bowItem));
        l.add(new Cat("rod", s -> id(s, "fishing_rod")));
        l.add(new Cat("food", Inv::safeFood));
        return l;
    }

    private static boolean junk(ItemStack s) {
        return switch (Inv.id(s)) { case "rotten_flesh", "spider_eye", "poisonous_potato", "pufferfish" -> true; default -> false; };
    }

    /** @return true if it clicked something this tick */
    public boolean tick(AiController ai, boolean calm) {
        AiConfig cfg = dev.nexopvp.config.ConfigManager.get();
        ClientPlayerEntity p = ai.mc.player;
        if (!cfg.smartInventory || p == null || !calm || p.isUsingItem()) return false;
        if (--cd > 0) return false;
        cd = 10;
        if (cfg.dropJunk) {
            for (int i = 9; i < 36; i++) if (junk(p.getInventory().getStack(i))) { Inv.dropStack(ai.mc, i); return true; }
        }
        boolean elytra = Inv.is(p.getEquippedStack(net.minecraft.entity.EquipmentSlot.CHEST), "elytra");

        // Assign slots 0..7 to the categories present, in priority order.
        int slot = 0;
        for (Cat c : layout(elytra)) {
            if (slot >= Inv.SPARE) break;
            int src = -1;
            boolean already = c.test().test(p.getInventory().getStack(slot));
            if (!already) {
                // Prefer a main-inventory source; otherwise a hotbar slot that is not already in place for itself.
                for (int i = 9; i < 36 && src < 0; i++) if (c.test().test(p.getInventory().getStack(i))) src = i;
                if (src < 0) {
                    for (int h = slot + 1; h < Inv.SPARE + 1 && src < 0; h++) if (c.test().test(p.getInventory().getStack(h))) src = h;
                }
                if (src < 0) continue;            // category not carried: it takes no slot
                Inv.swapHotbar(ai.mc, src, slot); // inventory/hotbar slot <-> target hotbar slot
                return true;
            }
            slot++;
        }
        return false;
    }
}
