package dev.pvpai.config;

import java.util.ArrayList;
import java.util.List;

/** All user-tunable settings. Plain public fields so Gson can (de)serialise directly. */
public final class AiConfig {
    // Core
    public boolean aiEnabled = false;

    // Combat
    public boolean autonomousCombat = true;
    public String combatStyle = "AUTO";          // AUTO | SWORD | AXE | MACE | SPEAR | CRIT | SHIELD | CRYSTAL
    public String targetPreference = "NEAREST"; // NEAREST | LOWEST_HEALTH | HIGHEST_THREAT | LAST_ATTACKER
    public boolean strategySwitching = true;
    public int aggression = 60;                  // 0..100
    public int defensiveness = 50;               // 0..100
    public double preferredRange = 2.8;
    public double maxTargetRange = 32;
    public boolean skipTeammates = true;
    public boolean skipCreative = true;
    public List<String> ignoredNames = new ArrayList<>();

    // Movement
    public String movementBehavior = "ADAPTIVE"; // ADAPTIVE | AGGRESSIVE | KITING
    public boolean strafe = true;
    public int strafeIntensity = 60;             // 0..100
    public boolean bunnyHop = true;
    public boolean pursueFleeing = true;
    public int retreatHealthPercent = 30;
    public boolean avoidHazards = true;

    // Survival
    public boolean autoHeal = true;
    public int healBelowPercent = 55;
    public String healPriority = "GAPPLE_FIRST"; // GAPPLE_FIRST | POTION_FIRST | EGAPPLE_FIRST
    public boolean autoPearl = true;
    public boolean autoTotem = true;
    public boolean autoShield = true;
    public boolean autoArmor = true;
    public boolean autoEat = true;
    public boolean resourceSaving = true;

    // Intelligence
    public boolean adaptiveLearning = true;      // record encounters + update stats
    public boolean opponentMemory = true;        // persist per-player profiles
    public boolean strategyAdaptation = true;    // actually apply learned data to decisions

    // Advanced
    public int decisionIntervalTicks = 4;        // 1..20
    public boolean debug = false;
    public boolean lowPerformance = false;
}
