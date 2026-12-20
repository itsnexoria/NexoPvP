package dev.nexopvp.combat;

public enum CombatStyle {
    SWORD, AXE, MACE, SPEAR, CRIT, SHIELD, CRYSTAL;

    public static CombatStyle parse(String s) {
        try { return valueOf(s); } catch (Exception e) { return null; }
    }
}
