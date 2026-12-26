package dev.nexopvp.movement;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.ai.Loadout;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Vec3d;

/**
 * Elytra-mace dive. Gliding resets fall distance, so the mace cannot smash while the elytra is on.
 * The trick: climb with fireworks, glide over the target, swap the elytra for a chestplate mid-air
 * (which ends the glide), and fall onto them with the mace.
 *
 * CLIMB -> GLIDE -> SWAP -> DIVE -> REARM (put the elytra back on after landing).
 * Needs: worn elytra, 2+ fireworks, a mace and a chestplate in the inventory.
 */
public final class ElytraMace {
    private enum S { IDLE, CLIMB, GLIDE, DIVE, STAB, REARM }
    private S st = S.IDLE;
    private int cd, boostCd, timer;

    public void reset() { st = S.IDLE; cd = boostCd = timer = 0; }

    private static boolean chestplate(ItemStack s) { return Inv.id(s).endsWith("_chestplate"); }
    private static boolean elytra(ItemStack s) { return Inv.is(s, "elytra"); }

    private static void swapChest(AiController ai, int hotbarSlot) {
        ClientPlayerEntity p = ai.mc.player;
        ai.mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, 6, hotbarSlot, SlotActionType.SWAP, p);
    }

    private void boost(AiController ai, ClientPlayerEntity p) {
        if (boostCd > 0) return;
        int slot = Inv.bring(ai.mc, s -> Inv.is(s, "firework_rocket"), s -> 0);
        if (slot < 0) return;
        Inv.select(p, slot);
        ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
        boostCd = 22;
    }

    private static float pitchTo(ClientPlayerEntity p, Vec3d to) {
        Vec3d d = to.subtract(p.getEyePos());
        return (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
    }

    /** @return true while it is flying the player. */
    public boolean tick(AiController ai, Loadout kit, PlayerEntity t) {
        var cfg = ConfigManager.get();
        ClientPlayerEntity p = ai.mc.player;
        if (p == null || t == null || !cfg.elytraMace) { st = S.IDLE; return false; }
        if (cd > 0) cd--;
        if (boostCd > 0) boostCd--;
        timer++;
        Vec3d tp = t.getEntityPos();
        double hd = Math.hypot(tp.x - p.getX(), tp.z - p.getZ());
        float yaw = Aim.yawTo(p.getEntityPos(), tp);

        boolean spear = ai.combat.active == dev.nexopvp.combat.CombatStyle.SPEAR && cfg.spearCharge && Inv.has(p, Inv::spear);

        switch (st) {
            case IDLE -> {
                if (cd == 0 && p.isGliding() && kit.elytraWorn && kit.fireworks >= 2 && p.getHealth() > 10
                        && hd < 70 && (spear || Inv.has(p, Inv::mace) && Inv.has(p, ElytraMace::chestplate))) {
                    st = S.CLIMB; timer = 0;
                }
                return false;
            }
            case CLIMB -> {
                if (!p.isGliding() || timer > 220) { st = S.IDLE; cd = 100; return false; }
                Aim.stepTo(p, yaw, -70f, 25f);
                if (p.getVelocity().length() < 1.2) boost(ai, p);
                if (p.getY() >= tp.y + 22) { st = S.GLIDE; timer = 0; }
                return true;
            }
            case GLIDE -> {
                if (!p.isGliding() || timer > 240) { st = S.IDLE; cd = 100; return false; }
                if (p.getY() < tp.y + 12) { st = S.CLIMB; timer = 0; return true; }
                Aim.stepTo(p, yaw, 4f, 25f);
                if (p.getVelocity().length() < 0.7) boost(ai, p);
                if (spear) { if (hd < 30) { st = S.STAB; timer = 0; } return true; }
                if (hd < 9) {
                    int slot = Inv.bring(ai.mc, ElytraMace::chestplate, s -> 0);
                    if (slot < 0) { st = S.IDLE; cd = 100; return false; }
                    swapChest(ai, slot);      // elytra off: the glide ends and we start to fall
                    st = S.DIVE; timer = 0;
                }
                return true;
            }
            case DIVE -> {
                if (p.isOnGround() || p.isTouchingWater() || timer > 120) { st = S.REARM; timer = 0; return false; }
                // Off target (or the mace not ready): catch the fall instead of betting on the smash.
                if (cfg.waterClutch && (hd > 3.0 || p.getAttackCooldownProgress(0.5f) < 0.8) && ai.survival.clutch(ai, p, false)) return true;
                int ms = Inv.bring(ai.mc, Inv::mace, Inv::tier);
                if (ms >= 0) Inv.select(p, ms);
                Aim.toward(p, t.getBoundingBox().getCenter(), 70f);
                Controls.forward = hd > 1.5;
                if (p.distanceTo(t) <= 3.4 && p.fallDistance >= 1.5 && p.getAttackCooldownProgress(0.5f) >= 0.8) {
                    ai.mc.interactionManager.attackEntity(p, t);
                    p.swingHand(Hand.MAIN_HAND);
                }
                return true;
            }
            case STAB -> {
                if (!p.isGliding()) { st = S.IDLE; cd = 100; return false; }
                int sp = Inv.bring(ai.mc, Inv::spear, Inv::tier);
                if (sp >= 0) Inv.select(p, sp);
                Aim.toward(p, t.getBoundingBox().getCenter(), 25f);
                // Pull out before we fly into the target or the ground, then climb for another pass.
                if (p.distanceTo(t) < 3.5 || timer > 60 || p.getY() - tp.y < 3 && hd > 4) { st = S.CLIMB; timer = 0; }
                else Controls.use = true;
                return true;
            }
            case REARM -> {
                if (!p.isOnGround()) { if (timer > 200) st = S.IDLE; return false; }
                if (Inv.has(p, ElytraMace::elytra) && ai.sit != null && ai.sit.dist > 6) {
                    int slot = Inv.bring(ai.mc, ElytraMace::elytra, s -> 0);
                    if (slot >= 0) swapChest(ai, slot);
                }
                st = S.IDLE; cd = 200;
                return false;
            }
        }
        return false;
    }
}
