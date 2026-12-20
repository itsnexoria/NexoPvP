package dev.nexopvp.targeting;

import dev.nexopvp.config.AiConfig;
import dev.nexopvp.utils.Inv;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;

import java.util.Locale;

/** Opponent detection and selection with stickiness so the target doesn't flicker between players. */
public final class TargetSelector {

    /** Shared eligibility rules (also used to count the other enemies around us). */
    public static boolean eligible(ClientPlayerEntity me, PlayerEntity o, AiConfig cfg) {
        if (o == me || o.isSpectator() || !o.isAlive() || o.isRemoved()) return false;
        if (cfg.skipCreative && o.isCreative()) return false;
        if (cfg.skipTeammates && me.isTeammate(o)) return false;
        if (ignored(cfg, o)) return false;
        if (cfg.practiceMode && !isPartner(cfg, o)) return false; // sparring: partners only (empty list = nobody)
        return true;
    }

    public PlayerEntity select(ClientPlayerEntity me, ClientWorld w, AiConfig cfg, PlayerEntity current) {
        PlayerEntity best = null;
        double bestScore = -1e9;
        int nearby = 0;
        for (AbstractClientPlayerEntity o : w.getPlayers()) {
            if (eligible(me, o, cfg) && me.distanceTo(o) < 12) nearby++;
        }
        for (AbstractClientPlayerEntity o : w.getPlayers()) {
            if (!eligible(me, o, cfg)) continue;
            double d = me.distanceTo(o);
            if (d > cfg.maxTargetRange) continue;

            double hpFrac = (o.getHealth() + o.getAbsorptionAmount()) / Math.max(1.0, o.getMaxHealth());
            double score = switch (cfg.targetPreference) {
                case "LOWEST_HEALTH" -> -(o.getHealth() + o.getAbsorptionAmount()) * 2 - d * 0.3;
                case "HIGHEST_THREAT" -> threat(o) * 10 - d * 0.2;
                case "LAST_ATTACKER" -> (isRecentAttacker(me, o) ? 50 : 0) - d;
                default -> -d;
            };
            // With several enemies around, finishing a weakened one removes a threat sooner.
            if (cfg.crowdAware && nearby > 1) score += (1 - hpFrac) * 6;
            if (o == current) score += 4; // stickiness
            if (score > bestScore) { bestScore = score; best = o; }
        }
        return best;
    }

    private static boolean isPartner(AiConfig cfg, PlayerEntity o) {
        String n = o.getName().getString();
        for (String s : cfg.practicePartners) if (s.equalsIgnoreCase(n)) return true;
        return false;
    }

    private static boolean ignored(AiConfig cfg, PlayerEntity o) {
        String n = o.getName().getString().toLowerCase(Locale.ROOT);
        for (String s : cfg.ignoredNames) if (s.equalsIgnoreCase(n)) return true;
        return false;
    }

    private static boolean isRecentAttacker(ClientPlayerEntity me, PlayerEntity o) {
        LivingEntity a = me.getAttacker();
        return a == o && me.age - me.getLastAttackedTime() < 200;
    }

    /** Rough 0..1 threat of a candidate: weapon class + armor + health. */
    public static double threat(PlayerEntity o) {
        var s = o.getMainHandStack();
        double w = Inv.mace(s) ? 0.9 : Inv.axe(s) ? 0.75 : Inv.spear(s) ? 0.7 : Inv.sword(s) ? 0.6 : 0.3;
        return Math.min(1, w * 0.5 + (o.getArmor() / 20.0) * 0.3 + ((o.getHealth() + o.getAbsorptionAmount()) / 40.0) * 0.2);
    }

    public static String nameOf(PlayerEntity p) { return p.getName().getString(); }
}
