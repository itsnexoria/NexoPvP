package dev.nexopvp.ai.memory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One recorded fight. Persisted in the combat history database. */
public final class Encounter {
    public enum Outcome { WIN, LOSS, DRAW }

    public String opponent;
    public long startedAt;
    public int ticks;
    public Outcome outcome = Outcome.DRAW;
    public double dealt, taken, minHpFrac = 1.0, reward;
    public int heals, hitsWhileHealing, pearls, attacks, healItemsAtStart;
    public Map<String, Integer> styleTicks = new HashMap<>();
    public List<String> mistakes = new ArrayList<>();
    public String dominantStyle = "";
    public boolean practice;           // fought a sparring partner in practice mode
}
