package dev.nexopvp.ai.memory;

/** Running reward statistics for one combat style (bandit arm). */
public final class StrategyStat {
    public double pulls;      // fractional: credit is split by time share within an encounter
    public double meanReward;
    public int wins, losses;

    public void record(double share, double reward) {
        if (share <= 0) return;
        double n = pulls + share;
        meanReward += (reward - meanReward) * (share / n);
        pulls = n;
    }
}
