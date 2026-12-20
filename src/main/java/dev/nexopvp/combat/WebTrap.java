package dev.nexopvp.combat;

import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Drops a cobweb at the target's feet from a few blocks away, then fights them while they are slowed. */
public final class WebTrap {
    private int cd;

    public boolean tick(CombatContext c) {
        if (cd > 0) { cd--; return false; }
        if (!c.cfg.useCobwebs || c.s.dist < 3.0 || c.s.dist > 5.0 || !c.s.tOnGround || c.s.myHpFrac < 0.3) return false;
        var w = c.mc.world;
        if (w == null || !Inv.has(c.me, s -> Inv.is(s, "cobweb"))) return false;
        BlockPos feet = c.target.getBlockPos();
        BlockPos floor = feet.down();
        if (!w.getBlockState(feet).isAir() || w.getBlockState(floor).isAir()) { cd = 10; return false; }
        Vec3d face = new Vec3d(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
        if (c.me.getEyePos().distanceTo(face) > 4.5) return false;
        int slot = Inv.bring(c.mc, s -> Inv.is(s, "cobweb"), s -> 0);
        if (slot < 0) return false;
        Inv.select(c.me, slot);
        Aim.toward(c.me, face, 180f);
        c.mc.interactionManager.interactBlock(c.me, Hand.MAIN_HAND, new BlockHitResult(face, Direction.UP, floor, false));
        cd = 160;
        return true;
    }
}
