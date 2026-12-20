package dev.nexopvp.ai.memory;

import java.util.HashMap;
import java.util.Map;

/**
 * Everything the AI knows about one opponent.
 * Two halves: (1) observed behaviour (EMAs fed by EncounterTracker) which DecisionEngine reads,
 * (2) adapted parameters which LearningEngine rewrites after each lost/won encounter.
 */
public final class OpponentProfile {
    public String name;
    /** Action n-gram counts (SequenceModel), persisted so habits are remembered across sessions. */
    public Map<String, int[]> seq = new HashMap<>();
    public int encounters, wins, losses;
    public long lastSeen;
    public double dmgDealt, dmgTaken;
    public Map<String, StrategyStat> styles = new HashMap<>();

    // Observed behaviour
    public int observations;
    public double blockRate;        // fraction of close-range time spent shielding
    public double strafeRate;       // fraction of time moving laterally
    public double flipPeriod = 12;  // ticks between strafe direction changes
    public double cps = 6;          // swings per second
    public double preferredDist = 3;
    public double healRate;         // time spent eating/drinking
    public double pearlRate;
    public double crystalRate;      // crystals seen near them
    public double maceRate;         // holding mace
    public double airRate;          // time airborne (jump-crit / mace users)

    // Adapted parameters (written by LearningEngine)
    public double healBonus;        // percentage points added to the heal threshold (0..30)
    public double aggressionBias;   // -25..+25 added to aggression
    public double retreatBias;      // percentage points added to retreat threshold (0..20)

    /** Coaching notes from LLM post-fight reviews (empty when the LLM is unused). */
    public String notes = "";
    /** Weapon + chest armor last seen on them; a change means old style stats are partly stale. */
    public String lastKit = "";

    public OpponentProfile() {}
    public OpponentProfile(String name) { this.name = name; }

    public static double ema(double old, double sample, double a) { return old + (sample - old) * a; }

    public StrategyStat stat(String style) { return styles.computeIfAbsent(style, k -> new StrategyStat()); }
}
