package dev.nexopvp.combat;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Controls;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.CrossbowItem;
import net.minecraft.util.math.Vec3d;

/** Shoots a bow at a target that is far away, instead of just running at it. Needs a bow and arrows. */
public final class RangedHarass {
    private boolean drawing;
    private int cd;

    private static boolean arrow(net.minecraft.item.ItemStack s) {
        String i = Inv.id(s);
        return i.equals("arrow") || i.equals("tipped_arrow") || i.equals("spectral_arrow");
    }

    /** @return true if it is using a bow or crossbow this tick (melee strategies should stand down). */
    public boolean tick(CombatContext c) {
        ClientPlayerEntity p = c.me;
        if (cd > 0) cd--;
        if (drawing && !Inv.bowItem(p.getMainHandStack())) drawing = false; // something else took the hand: re-equip first
        double d = c.s.dist;
        boolean ok = c.cfg.rangedHarass && d > 12 && d < 40 && p.canSee(c.target) && c.s.myHpFrac > 0.35 && c.s.nearestOther > 10
                && (Inv.has(p, CrossbowItem::isCharged) || (Inv.has(p, Inv::bowItem) && Inv.has(p, RangedHarass::arrow)));
        if (!ok) { drawing = false; return false; }
        if (!drawing) {
            if (cd > 0) return false;
            // A loaded crossbow first, then a bow, then an empty crossbow.
            int slot = Inv.bring(c.mc, Inv::bowItem, s -> CrossbowItem.isCharged(s) ? 2 : Inv.is(s, "bow") ? 1 : 0);
            if (slot < 0) return false;
            Inv.select(p, slot);
            drawing = true;
        }
        var held = p.getMainHandStack();
        Vec3d aim = c.aimPoint().add(0, 0.0028 * d * d, 0); // arrow drop at full draw
        Aim.toward(p, aim, 40f);
        boolean onTarget = Aim.error(p, aim) < 3.5;
        if (Inv.is(held, "crossbow")) {
            if (CrossbowItem.isCharged(held)) {
                Controls.use = onTarget; // a press fires
                if (onTarget) { drawing = false; cd = 12; }
            } else {
                Controls.use = p.getItemUseTime() < 27; // hold to load, release to finish
            }
        } else if (p.getItemUseTime() >= 20 && onTarget) {
            Controls.use = false; // release: fires
            drawing = false;
            cd = 12;
        } else {
            Controls.use = true;
        }
        return true;
    }
}
