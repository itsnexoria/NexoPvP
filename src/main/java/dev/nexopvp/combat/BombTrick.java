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
    private int cd, pendingTicks;
    private BlockPos pending; // placed but not yet detonated: we own the tick until it is

    public boolean tick(CombatContext c) {
        if (pending != null && ++pendingTicks > 30) pending = null;
        if (cd > 0) { cd--; return pending != null; }
        var w = c.mc.world;
        if (w == null || pending == null && (c.s.dist < 3.0 || c.s.dist > 6.0)) return false;
        var dim = w.getRegistryKey();
        boolean anchor = c.cfg.anchorBombs && dim != World.NETHER
                && (Inv.has(c.me, s -> Inv.is(s, "respawn_anchor")) && Inv.has(c.me, s -> Inv.is(s, "glowstone")));
        boolean bed = !anchor && c.cfg.bedBombs && (dim == World.NETHER || dim == World.END) && Inv.has(c.me, BombTrick::bedItem);
        if (!anchor && !bed) { pending = null; return false; }
        if (pending != null) {
            String id = Registries.BLOCK.getId(w.getBlockState(pending).getBlock()).getPath();
            if (anchor ? !id.equals("respawn_anchor") : !id.endsWith("_bed")) return true; // server has not confirmed it yet
            if (!reachable(c, Vec3d.ofCenter(pending)) || !worthIt(c, Vec3d.ofCenter(pending))) { pending = null; return false; }
            return detonate(c, anchor, pending);
        }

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

        if (placed != null) return detonate(c, anchor, placed);
        if (floor == null) return false;
        Vec3d top = new Vec3d(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
        if (!click(c, anchor ? s -> Inv.is(s, "respawn_anchor") : BombTrick::bedItem, s -> 0, floor, top, c.cfg.anchorDelay)) return false;
        pending = floor.up(); pendingTicks = 0;
        return true;
    }

    /** Charge an empty anchor first; then set it (or the bed) off. */
    private boolean detonate(CombatContext c, boolean anchor, BlockPos at) {
        pending = at;
        if (anchor && c.mc.world.getBlockState(at).get(RespawnAnchorBlock.CHARGES) == 0) {
            pendingTicks = 0;
            return click(c, s -> Inv.is(s, "glowstone"), s -> 0, at, Vec3d.ofCenter(at), c.cfg.anchorDelay);
        }
        // Anything but glowstone sets an anchor off; a weapon doubles as the follow-up.
        boolean done = click(c, s -> !Inv.is(s, "glowstone"), s -> Inv.meleeWeapon(s) ? 1 : 0, at, Vec3d.ofCenter(at), 60);
        if (done) pending = null;
        return done;
    }

    private static boolean bedItem(ItemStack s) { return Inv.id(s).endsWith("_bed"); }

    private static boolean reachable(CombatContext c, Vec3d at) { return c.me.getEyePos().distanceTo(at) <= 4.5; }

    /** It must hurt them more than us, and we must survive it with a margin. */
    private static boolean worthIt(CombatContext c, Vec3d at) {
        double mine = Calc.explosionDamageAt(at, c.me.getEntityPos(), c.me, 5);
        double theirs = Calc.explosionDamageAt(at, c.target.getEntityPos(), c.target, 5);
        double budget = Math.min(8.0, c.s.myHp - 5);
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
