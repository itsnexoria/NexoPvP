package dev.nexopvp.targeting;

import dev.nexopvp.ai.learning.SequenceModel;
import dev.nexopvp.utils.Inv;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Watches the target, turns what it is doing into one of ten symbols every 4 ticks, feeds the opponent's
 * SequenceModel, and exposes the predicted probabilities of its NEXT action.
 */
public final class ActionObserver {
    public double pSwing, pBlock, pHeal, pRetreat, pApproach;
    private int sinceSample;
    private boolean swungSince;

    public void reset() { sinceSample = 0; swungSince = false; pSwing = pBlock = pHeal = pRetreat = pApproach = 0; }

    public void update(PlayerEntity t, MotionTracker mt, SequenceModel model) {
        if (mt.swungThisTick) swungSince = true;
        if (++sinceSample < 4) return;
        sinceSample = 0;
        model.observe(classify(t, mt));
        swungSince = false;
        double[] d = model.predict();
        pSwing = d[SequenceModel.SWING];
        pBlock = d[SequenceModel.BLOCK];
        pHeal = d[SequenceModel.HEAL];
        pRetreat = d[SequenceModel.RETREAT];
        pApproach = d[SequenceModel.APPROACH];
    }

    private int classify(PlayerEntity t, MotionTracker mt) {
        if (t.isUsingItem() && !t.isBlocking()) {
            var a = t.getActiveItem();
            if (a.contains(DataComponentTypes.FOOD) || Inv.id(a).contains("potion")) return SequenceModel.HEAL;
        }
        if (t.isBlocking()) return SequenceModel.BLOCK;
        if (swungSince) return Inv.is(t.getMainHandStack(), "ender_pearl") ? SequenceModel.PEARL : SequenceModel.SWING;
        if (!t.isOnGround() && mt.velocity().y > 0.1) return SequenceModel.JUMP;
        if (mt.closingSpeed > 0.1) return SequenceModel.APPROACH;
        if (mt.closingSpeed < -0.1) return SequenceModel.RETREAT;
        if (mt.lateralSpeed > 0.08) return SequenceModel.STRAFE_R;
        if (mt.lateralSpeed < -0.08) return SequenceModel.STRAFE_L;
        return SequenceModel.IDLE;
    }
}
