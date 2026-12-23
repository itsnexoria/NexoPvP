package dev.nexopvp.combat;

import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Calc;
import dev.nexopvp.utils.Inv;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Respawn-anchor and bed explosions (power 5). One click per step: place, charge (anchor), detonate.
 * The next step is read from the world each time, so a failed click is simply retried.
 */
public final class BombTrick {
    private int cd;

    public boolean tick(CombatContext c) {
        if (cd > 0) { cd--; return false; }
        var w = c.mc.world;
        if (w == null || c.s.dist < 3.0 || c.s.dist > 6.0) return false;
        var dim = w.getRegistryKey();
        boolean anchor = c.cfg.anchorBombs && dim != World.NETHER
                && (Inv.has(c.me, s -> Inv.is(s, "respawn_anchor")) && Inv.has(c.me, s -> Inv.is(s, "glowstone")));
        boolean bed = !anchor && c.cfg.bedBombs && (dim == World.NETHER || dim == World.END) && Inv.has(c.me, BombTrick::bedItem);
        if (!anchor && !bed) return false;

        BlockPos tb = c.target.getBlockPos();
        BlockPos placed = null, floor = null;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -1; dy <= 1; dy++) {
            BlockPos q = tb.add(dx, dy, dz);
            if (!reachable(c, Vec3d.ofCenter(q)) || !worthIt(c, Vec3d.ofCenter(q))) continue;
            String id = Registries.BLOCK.getId(w.getBlockState(q).getBlock()).getPath();
            if (anchor ? id.equals("respawn_anchor") : id.endsWith("_bed")) placed = q;
            else if (floor == null && dy == 0 && (dx != 0 || dz != 0) && w.getBlockState(q).isAir()
                    && !w.getBlockState(q.down()).getCollisionShape(w, q.down()).isEmpty()) floor = q.down();
        }

        if (placed != null) {
            if (anchor && w.getBlockState(placed).get(RespawnAnchorBlock.CHARGES) == 0) {
                return click(c, s -> Inv.is(s, "glowstone"), s -> 0, placed, Vec3d.ofCenter(placed), 4);
            }
            // Detonate. Anything but glowstone sets an anchor off; a weapon doubles as the follow-up.
            return click(c, s -> !Inv.is(s, "glowstone"), s -> Inv.meleeWeapon(s) ? 1 : 0, placed, Vec3d.ofCenter(placed), 100);
        }
        if (floor == null) return false;
        Vec3d top = new Vec3d(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
        return click(c, anchor ? s -> Inv.is(s, "respawn_anchor") : BombTrick::bedItem, s -> 0, floor, top, 6);
    }

    private static boolean bedItem(ItemStack s) { return Inv.id(s).endsWith("_bed"); }

    private static boolean reachable(CombatContext c, Vec3d at) { return c.me.getEyePos().distanceTo(at) <= 4.5; }

    /** It must hurt them more than us, and we must survive it with a margin. */
    private static boolean worthIt(CombatContext c, Vec3d at) {
        double mine = Calc.explosionDamageAt(at, c.me.getEntityPos(), c.me, 5);
        double theirs = Calc.explosionDamageAt(at, c.target.getEntityPos(), c.target, 5);
        double budget = c.s.myHp - 5 + (c.me.getOffHandStack().isOf(net.minecraft.item.Items.TOTEM_OF_UNDYING) ? 12 : 0);
        return mine < budget && theirs >= 6 && theirs > mine;
    }

    private boolean click(CombatContext c, java.util.function.Predicate<ItemStack> item,
                          java.util.function.ToIntFunction<ItemStack> score, BlockPos pos, Vec3d face, int wait) {
        int slot = Inv.bring(c.mc, item, score);
        if (slot < 0) return false;
        Inv.select(c.me, slot);
        Aim.toward(c.me, face, 180f);
        c.mc.interactionManager.interactBlock(c.me, Hand.MAIN_HAND, new BlockHitResult(face, Direction.UP, pos, false));
        c.me.swingHand(Hand.MAIN_HAND);
        cd = wait;
        return true;
    }
}
