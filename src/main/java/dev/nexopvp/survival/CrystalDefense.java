package dev.nexopvp.survival;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Calc;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;

/** Breaks nearby end crystals that would hurt us badly before they can be detonated. */
public final class CrystalDefense {
    private int cd;

    public boolean tick(AiController ai) {
        if (cd > 0) { cd--; return false; }
        ClientPlayerEntity p = ai.mc.player;
        if (p == null || ai.mc.world == null) return false;
        double minDmg = Math.max(5.0, 0.25 * p.getHealth());
        EndCrystalEntity worst = null;
        double worstDmg = 0;
        for (EndCrystalEntity c : ai.mc.world.getEntitiesByClass(EndCrystalEntity.class, new Box(p.getBlockPos()).expand(7), e -> true)) {
            if (p.distanceTo(c) > 4.5) continue;
            double d = Calc.crystalDamageAt(c.getEntityPos(), p.getEntityPos(), p);
            if (d >= minDmg && d > worstDmg) { worst = c; worstDmg = d; }
        }
        if (worst == null) return false;
        Aim.toward(p, worst.getBoundingBox().getCenter(), 90f);
        ai.mc.interactionManager.attackEntity(p, worst);
        p.swingHand(Hand.MAIN_HAND);
        cd = 2;
        return true;
    }
}
