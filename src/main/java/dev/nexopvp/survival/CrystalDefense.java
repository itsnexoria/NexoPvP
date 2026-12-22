package dev.nexopvp.survival;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Calc;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.Box;

/** Detonates a nearby end crystal on our terms when the blast hurts the opponent at least as much as us. */
public final class CrystalDefense {
    private int cd;

    public boolean tick(AiController ai) {
        if (cd > 0) { cd--; return false; }
        ClientPlayerEntity p = ai.mc.player;
        if (p == null || ai.mc.world == null) return false;
        // Hitting a crystal detonates it right next to us, so it is only worth it as a trade: the blast must cost them at
        // least as much as us, we must survive it comfortably, and it must be a real hit (not a tiny scratch).
        var tgt = ai.target;
        if (tgt == null) return false;
        double hp = p.getHealth() + p.getAbsorptionAmount();
        EndCrystalEntity worst = null;
        double worstGain = 0;
        for (EndCrystalEntity c : ai.mc.world.getEntitiesByClass(EndCrystalEntity.class, new Box(p.getBlockPos()).expand(7), e -> true)) {
            if (p.distanceTo(c) > 4.5) continue;
            double mine = Calc.crystalDamageAt(c.getEntityPos(), p.getEntityPos(), p);
            double theirs = Calc.crystalDamageAt(c.getEntityPos(), tgt.getEntityPos(), tgt);
            if (mine < 3 || mine > hp - 5 || theirs < mine) continue;
            if (theirs - mine > worstGain) { worst = c; worstGain = theirs - mine; }
        }
        if (worst == null) return false;
        Aim.toward(p, worst.getBoundingBox().getCenter(), 90f);
        ai.mc.interactionManager.attackEntity(p, worst);
        p.swingHand(Hand.MAIN_HAND);
        cd = 2;
        return true;
    }
}
