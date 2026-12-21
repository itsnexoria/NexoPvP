package dev.nexopvp.survival;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;

/** While calm, keeps useful items on the hotbar (slot 8 stays free as a swap buffer) and optionally drops junk. */
public final class InventoryManager {
    private int cd = 40;

    private static boolean wanted(ItemStack s, boolean elytra) {
        if (s.isEmpty()) return false;
        if (Inv.meleeWeapon(s) || Inv.healPotion(s) || Inv.safeFood(s)) return true;
        return switch (Inv.id(s)) {
            case "golden_apple", "enchanted_golden_apple", "ender_pearl", "water_bucket", "end_crystal", "obsidian", "wind_charge", "cobweb", "fishing_rod" -> true;
            case "firework_rocket" -> elytra;
            default -> false;
        };
    }

    private static boolean junk(ItemStack s) {
        return switch (Inv.id(s)) { case "rotten_flesh", "spider_eye", "poisonous_potato", "pufferfish" -> true; default -> false; };
    }

    /** @return true if it clicked something this tick */
    public boolean tick(AiController ai, boolean calm) {
        AiConfig cfg = dev.nexopvp.config.ConfigManager.get();
        ClientPlayerEntity p = ai.mc.player;
        if (!cfg.smartInventory || p == null || !calm) return false;
        if (--cd > 0) return false;
        cd = 15;
        boolean elytra = Inv.is(p.getEquippedStack(net.minecraft.entity.EquipmentSlot.CHEST), "elytra");
        for (int i = 9; i < 36; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isEmpty()) continue;
            if (cfg.dropJunk && junk(s)) { Inv.dropStack(ai.mc, i); return true; }
            if (!wanted(s, elytra)) continue;
            String id = Inv.id(s);
            boolean onBar = false;
            int free = -1;
            for (int h = 0; h < Inv.SPARE; h++) {
                ItemStack hs = p.getInventory().getStack(h);
                if (Inv.id(hs).equals(id)) onBar = true;
                if (free < 0 && (hs.isEmpty() || !wanted(hs, elytra))) free = h;
            }
            if (onBar || free < 0) continue;
            Inv.swapHotbar(ai.mc, i, free);
            return true;
        }
        return false;
    }
}
