package dev.nexopvp.config;

import java.util.ArrayList;
import java.util.List;

/** All user-tunable settings. Plain public fields so Gson can (de)serialise directly. */
public final class AiConfig {
    // Core
    public boolean aiEnabled = false;
    public boolean manualOverride = true;        // holding a movement key takes over movement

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
    public boolean usePathfinding = true;        // A* around obstacles when the target is not in a straight line
    public int pathNodeBudget = 700;             // max A* nodes expanded per search (100..2000)
    public boolean spearCharge = true;           // spear: use the hold-to-charge attack as well as jabs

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
    public int aimSpeed = 45;                    // max degrees turned per tick (10..90)

    // Intelligence extras
    public boolean rlEnabled = true;             // linear Q-learning term in style selection
    public boolean sequencePrediction = true;    // per-opponent action prediction
    public boolean useSimPriors = true;          // weak simulator priors for unfamiliar opponents
    public boolean loadoutAdaptation = true;     // let the current inventory shape style choice and caution
    public boolean crystalDefense = true;        // break end crystals that would hurt us
    public boolean useRod = false;                // fishing-rod pull
    public boolean sTap = false;                  // step back after every third hit
    public boolean dodgeProjectiles = true;      // sidestep incoming arrows
    public boolean useCobwebs = true;            // trap the target with a cobweb
    public boolean rangedHarass = true;          // shoot a bow at far targets
    public boolean exploitTotemPop = true;       // press the attack right after their totem pops
    public boolean crowdAware = true;            // react to several opponents at once

    // Explosives: opt-in, they damage terrain
    public boolean slowFallCombo = true;         // crystal opener: slow-falling arrow, then pearl in
    public boolean pearlWindBoost = true;        // spear: pearl up, wind charge it, charge down (needs a water bucket)
    // Timing, in ticks unless the name says otherwise.
    public int pearlWindDelay = 1, wtapMaxTicks = 6, crystalDelay = 2, obsidianDelay = 10, anchorDelay = 4;
    public int spearCooldown = 45, healDelay = 8, slowFallCooldownSec = 11;
    public boolean useLava = false;              // lava at their feet after a hit, then scooped back
    public boolean anchorBombs = false;          // respawn anchor (overworld and End)
    public boolean bedBombs = false;             // beds (Nether and End)

    // Movement / survival extras
    public boolean recordReplays = true;         // record fights for the replay viewer
    public boolean autoTune = false;             // slowly tune a few settings from fight results
    public boolean lungeChain = true;            // wind charge + Lunge spear air movement before a mace smash
    public boolean halfSwing = true;             // swing at 86% cooldown: crits and sprint knockback still work, faster tempo
    public boolean jumpReset = true;             // jump as a hit lands to cut horizontal knockback
    public boolean spacing = true;               // step out of reach while their swing is coming and we are not ready
    public boolean critTiming = true;            // sword/axe/spear swings land on the way down
    public boolean pearlMace = true;             // pearl in, then wind-charge mace launch
    public boolean attributeSwap = true;         // swap to the best item for one hit, same tick
    public boolean elytraMace = true;            // elytra climb, swap to chestplate, mace dive
    public boolean useElytra = true;             // glide + fireworks to close gaps or escape (only if an elytra is worn)
    public boolean waterClutch = true;           // water bucket (or wind charge) to cancel lethal falls
    public boolean potionLogic = true;           // drink buffs
    public boolean offensivePotions = true;      // throw harming/slowness/weakness/poison splash potions
    public boolean smartInventory = true;        // keep important items on the hotbar while calm
    public boolean dropJunk = false;             // opt-in: drop rotten flesh, spider eyes etc. while calm

    // Tools
    public boolean logFights = true;             // one CSV row per fight
    public boolean logSamples = false;           // detailed per-decision CSV while fighting (bigger files)
    public boolean hudEnabled = true;
    public String hudCorner = "TOP_LEFT";        // TOP_LEFT | TOP_RIGHT | BOTTOM_LEFT | BOTTOM_RIGHT

    // Practice / sparring
    public boolean practiceMode = false;         // only fight the partners below, pause between rounds
    public List<String> practicePartners = new ArrayList<>();
    public boolean practiceExplore = true;       // deliberately try every available style against each partner
    public int practicePauseSec = 4;             // idle time between rounds (0..30)

    // Appearance
    public String uiAccent = "TEAL";             // TEAL | BLUE | PURPLE | ORANGE | RED | GREEN

    // LLM "AI Brain" (the API key itself lives in secrets.json, never here, so exports can't leak it)
    public boolean llmEnabled = false;
    public String llmProvider = "ANTHROPIC";     // ANTHROPIC | OPENAI | CUSTOM (any OpenAI-compatible endpoint)
    public String llmModel = "claude-haiku-5-5";
    public String llmBaseUrl = "";               // blank = provider default
    public boolean llmLive = true;               // tactical advice during fights
    public boolean llmReview = true;             // post-fight review
    public boolean llmAdjustProfiles = true;     // let reviews nudge learned opponent parameters (bounded)
    public boolean llmAnonymize = true;          // send "opponent" instead of the player's name
    public int llmIntervalSec = 10;              // 4..60
    public int llmMaxCallsPerHour = 150;         // hard cost cap
    public int llmTimeoutSec = 12;               // 4..40
}
