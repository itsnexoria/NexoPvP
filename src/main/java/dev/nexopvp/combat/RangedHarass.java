package dev.nexopvp.combat;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Shoots a bow at a target that is far away, instead of just running at it. Needs a bow and arrows. */
public final class RangedHarass {
    private boolean drawing;
    private int cd;

    private static boolean arrow(net.minecraft.item.ItemStack s) {
        String i = Inv.id(s);
        return i.equals("arrow") || i.equals("tipped_arrow") || i.equals("spectral_arrow");
    }

    /** @return true if it is using the bow this tick (melee strategies should stand down). */
    public boolean tick(CombatContext c) {
        ClientPlayerEntity p = c.me;
        if (cd > 0) cd--;
        if (drawing && !Inv.is(p.getMainHandStack(), "bow")) drawing = false; // something else took the hand: re-equip first
        double d = c.s.dist;
        boolean ok = c.cfg.rangedHarass && d > 12 && d < 40 && p.canSee(c.target) && c.s.myHpFrac > 0.35 && c.s.nearestOther > 10
                && Inv.has(p, s -> Inv.is(s, "bow")) && Inv.has(p, RangedHarass::arrow);
        if (!ok) { if (drawing) { drawing = false; } return false; }
        if (!drawing) {
            if (cd > 0) return false;
            int slot = Inv.bring(c.mc, s -> Inv.is(s, "bow"), s -> 0);
            if (slot < 0) return false;
            Inv.select(p, slot);
            drawing = true;
        }
        Vec3d aim = c.aimPoint().add(0, 0.0028 * d * d, 0); // arrow drop at full draw
        Aim.toward(p, aim, 40f);
        if (p.getItemUseTime() >= 20 && Aim.error(p, aim) < 3.5) {
            Controls.use = false; // release: fires
            drawing = false;
            cd = 12;
        } else {
            Controls.use = true;
        }
        return true;
    }
}
