package dev.nexopvp.movement;

import dev.nexopvp.combat.CombatContext;
import dev.nexopvp.utils.Inv;
import net.minecraft.util.Hand;

/** Height for spear and mace: throw a pearl straight up, then wind charge it so it teleports us high. */
public final class PearlBoost {
    public static String status = "not tried"; // shown on the debug line
    private int ticks, windIn = -1, cd;

    public void reset() { ticks = 0; windIn = -1; }

    /** True from the throw until we have had time to teleport and come down. */
    public boolean active() { return ticks > 0; }

    /** @return true if it used the hand this tick (the strategy should do nothing else). */
    public boolean tick(CombatContext c) {
        var p = c.me;
        if (cd > 0) cd--;
        if (ticks > 0) ticks--;
        if (windIn >= 0 && ticks > 0) { // pearl is up: send the wind charge after it
            p.setPitch(-90f);
            if (windIn-- == 0) use(c, "wind_charge");
            return true;
        }
        if (!ready(c) || !use(c, "ender_pearl")) return false;
        windIn = c.cfg.pearlWindDelay; ticks = 80; cd = 300;
        return true;
    }

    /** Fire a throwable; the pearl goes straight up. */
    private static boolean use(CombatContext c, String id) {
        int slot = Inv.bring(c.mc, s -> Inv.is(s, id), s -> 0);
        if (slot < 0) return false;
        Inv.select(c.me, slot);
        if (id.equals("ender_pearl")) c.me.setPitch(-90f);
        c.mc.interactionManager.interactItem(c.me, Hand.MAIN_HAND);
        return true;
    }

    /** Only with open sky and a water bucket to land with. */
    private boolean ready(CombatContext c) {
        status = blocker(c);
        return status.equals("ready");
    }

    private String blocker(CombatContext c) {
        var p = c.me;
        var w = c.mc.world;
        if (w == null || !c.cfg.pearlWindBoost) return "off";
        if (!c.cfg.waterClutch) return "water clutch off";
        if (!Inv.has(p, s -> Inv.is(s, "water_bucket"))) return "no water bucket";
        if (!Inv.has(p, s -> Inv.is(s, "ender_pearl"))) return "no pearl";
        if (!Inv.has(p, s -> Inv.is(s, "wind_charge"))) return "no wind charge";
        if (w.getRegistryKey() == net.minecraft.world.World.NETHER) return "nether";
        if (!w.isSkyVisible(p.getBlockPos())) return "no open sky";
        if (cd > 0) return "cooling down";
        if (c.s.myHpFrac <= 0.6) return "health too low";
        if (c.s.dist <= 3 || c.s.dist >= 25) return "needs 3-25 blocks";
        return p.isOnGround() ? "ready" : "in the air";
    }
}
