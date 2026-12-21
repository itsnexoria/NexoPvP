package dev.nexopvp.movement;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.utils.Aim;
import dev.nexopvp.utils.Inv;
import net.minecraft.block.Blocks;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** If we are standing in a cobweb, cut it with the best tool instead of struggling through it. */
public final class WebEscape {
    private int waterCd;
    public boolean tick(AiController ai) {
        ClientPlayerEntity p = ai.mc.player;
        var w = ai.mc.world;
        if (p == null || w == null || ai.mc.interactionManager == null) return false;
        BlockPos feet = p.getBlockPos(), head = feet.up();
        BlockPos web = w.getBlockState(feet).isOf(Blocks.COBWEB) ? feet : w.getBlockState(head).isOf(Blocks.COBWEB) ? head : null;
        if (web == null) return false;
        if (ai.sit != null && ai.sit.dist < 2.8) return false; // already in a melee: keep fighting
        if (waterCd > 0) waterCd--;
        // Water destroys cobwebs instantly: place it (then the survival code scoops it back up).
        if (waterCd == 0 && Inv.has(p, s -> Inv.is(s, "water_bucket"))) {
            int wb = Inv.bring(ai.mc, s -> Inv.is(s, "water_bucket"), s -> 0);
            if (wb >= 0) {
                Inv.select(p, wb);
                if (web.equals(feet)) p.setPitch(90f); else Aim.toward(p, Vec3d.ofCenter(web), 180f);
                ai.survival.startPickup(p);
                ai.mc.interactionManager.interactItem(p, Hand.MAIN_HAND);
                waterCd = 30;
                return true;
            }
        }
        int slot = Inv.bring(ai.mc, s -> Inv.sword(s) || Inv.is(s, "shears"), Inv::tier);
        if (slot >= 0) Inv.select(p, slot);
        Aim.toward(p, Vec3d.ofCenter(web), 180f);
        ai.mc.interactionManager.updateBlockBreakingProgress(web, Direction.UP);
        p.swingHand(Hand.MAIN_HAND);
        return true;
    }
}
