package dev.nexopvp.combat;

import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Mid-combo lava: after a hit, pour lava at their feet, then scoop it back up. */
public final class LavaTrick {
    private int cd, scoopIn;
    private BlockPos placed;

    public boolean tick(CombatContext c) {
        var w = c.mc.world;
        if (w == null) return false;
        if (cd > 0) cd--;
        if (placed != null) {
            if (--scoopIn > 0) return false;
            Vec3d at = Vec3d.ofCenter(placed);
            placed = null;
            return c.me.getEyePos().distanceTo(at) <= 4.5 && use(c, "bucket", at);
        }
        if (!c.cfg.useLava || cd > 0 || c.tick - c.ai.lastAttackTick > 8 || c.s.dist < 2.5 || c.s.dist > 4.2
                || !c.s.tOnGround || c.s.tInWater || c.s.myHpFrac < 0.5) return false;
        BlockPos feet = c.target.getBlockPos();
        Vec3d face = new Vec3d(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
        if (!w.getBlockState(feet).isAir() || w.getBlockState(feet.down()).isAir()
                || c.me.getEyePos().distanceTo(face) > 4.5 || !use(c, "lava_bucket", face)) return false;
        placed = feet; scoopIn = 14; cd = 200;
        return true;
    }

    private static boolean use(CombatContext c, String item, Vec3d at) {
        int slot = Inv.bring(c.mc, s -> Inv.is(s, item), s -> 0);
        if (slot < 0) return false;
        Inv.select(c.me, slot);
        Aim.toward(c.me, at, 180f);
        c.mc.interactionManager.interactItem(c.me, Hand.MAIN_HAND);
        return true;
    }
}
