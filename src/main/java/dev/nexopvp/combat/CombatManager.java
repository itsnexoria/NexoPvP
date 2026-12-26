package dev.nexopvp.combat;

import dev.nexopvp.combat.strategies.*;

import java.util.EnumMap;

/** Owns the strategy instances and runs whichever style the DecisionEngine selected. */
public final class CombatManager {
    public final EnumMap<CombatStyle, CombatStrategy> strategies = new EnumMap<>(CombatStyle.class);
    public CombatStyle active = CombatStyle.SWORD;
    public int dwell;

    public CombatManager() {
        strategies.put(CombatStyle.SWORD, new SwordStrategy());
        strategies.put(CombatStyle.AXE, new AxeStrategy());
        strategies.put(CombatStyle.MACE, new MaceStrategy());
        strategies.put(CombatStyle.SPEAR, new SpearStrategy());
        strategies.put(CombatStyle.CRIT, new CritStrategy());
        strategies.put(CombatStyle.SHIELD, new ShieldStrategy());
        strategies.put(CombatStyle.CRYSTAL, new CrystalStrategy());
    }

    public boolean busy() { return strategies.get(active).busy(); }

    public void setActive(CombatStyle s) {
        if (s != active) { active = s; dwell = 0; strategies.get(s).reset(); }
    }

    public void tick(CombatContext c) {
        CombatStrategy st = strategies.get(active);
        if (!st.available(c.mc)) st = strategies.get(CombatStyle.SWORD); // lost the items mid-fight
        st.tick(c);
        dwell++;
    }
}
