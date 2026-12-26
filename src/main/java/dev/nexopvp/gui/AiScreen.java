package dev.nexopvp.gui;

import dev.nexopvp.ai.AiController;
import dev.nexopvp.ai.llm.LlmAdvisor;
import dev.nexopvp.ai.memory.Encounter;
import dev.nexopvp.ai.memory.MemoryStore;
import dev.nexopvp.ai.memory.OpponentProfile;
import dev.nexopvp.ai.memory.StrategyStat;
import dev.nexopvp.combat.CombatStyle;
import dev.nexopvp.config.AiConfig;
import dev.nexopvp.config.ConfigManager;
import dev.nexopvp.config.Secrets;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * NexoPvP control panel (F6). Sidebar navigation, scrollable settings cards, live dashboard and insights.
 * Every control has a hover tooltip (vanilla tooltip system, so layering/wrapping are handled by the game).
 * Layout is recomputed each frame from the scroll offset; controls that are not fully inside the viewport
 * are hidden, so nothing paints or clicks outside the content area.
 */
public final class AiScreen extends Screen {

    private enum Tab {
        DASHBOARD("Dashboard", "Live overview: what the AI is doing right now, its health, its target, how it scores each combat style, and learning status."),
        COMBAT("Combat", "How the AI picks targets and fights: styles, aggression, range and aim."),
        MOVEMENT("Movement", "Spacing, strafing, hopping, chasing, retreating and avoiding dangerous terrain."),
        SURVIVAL("Survival", "Healing, golden apples, potions, ender pearls, totems, shields, armor and food."),
        INTELLIGENCE("Intelligence", "Switches for learning and memory. This is what lets the AI improve between fights."),
        PRACTICE("Practice", "Sparring mode: train the AI against a partner you control (an alt account or an admin) so it learns before the real challenge."),
        INSIGHTS("Insights", "What the AI has learned so far: which styles work, what it knows about each opponent, and recent fights."),
        BRAIN("AI Brain", "Optional LLM strategist. Add your own API key (Anthropic, OpenAI or any OpenAI-compatible server)."),
        ADVANCED("Advanced", "Update rate, debug output, performance, appearance, config export/import and reset.");

        final String title, tip;
        Tab(String title, String tip) { this.title = title; this.tip = tip; }
    }

    private enum Kind { HEADER, SWITCH, SLIDER, CHIPS, BUTTON, FIELD, INFO }

    private static final class Row {
        final Kind kind;
        final String label, desc, tip;
        int h, y;
        ClickableWidget w;
        final List<Ui.Chip> chips = new ArrayList<>();
        Ui.Hover hover;
        Supplier<String> info;
        List<String> lines = List.of();

        Row(Kind kind, String label, String desc, String tip, int h) {
            this.kind = kind; this.label = label; this.desc = desc; this.tip = tip; this.h = h;
        }
    }

    private static final int SIDE = 122, HEAD = 36, FOOT = 22;
    private static Tab tab = Tab.DASHBOARD;

    private final AiController ai;
    private int left, top, pw, ph;
    private double scroll, maxScroll;
    private int mouseX, mouseY;
    private final List<Row> rows = new ArrayList<>();
    private final List<Ui.Hover> areas = new ArrayList<>(); // tooltip areas for the painted (non-row) tabs
    private static String selProfile = "Sword duel", newProfile = "My profile";
    private String status = "";
    private long statusAt;
    private boolean confirmWipe;

    public AiScreen(AiController ai) {
        super(Text.literal("NexoPvP"));
        this.ai = ai;
    }

    @Override public boolean shouldPause() { return false; }

    private AiConfig c() { return ConfigManager.get(); }
    private int vt() { return top + HEAD + 6; }
    private int vb() { return top + ph - FOOT - 2; }
    private int cx() { return left + SIDE + 8; }
    private int cw() { return pw - SIDE - 16; }

    private void flash(String s) { status = s; statusAt = System.currentTimeMillis(); }

    // ================================================================== setup

    @Override
    protected void init() {
        pw = Math.min(700, width - 12);
        ph = Math.min(420, height - 12);
        left = (width - pw) / 2;
        top = (height - ph) / 2;
        rows.clear();
        areas.clear();
        confirmWipe = false;

        int ty = top + HEAD + 8;
        int step = Math.min(27, (ph - HEAD - 12) / Tab.values().length); // shrink to fit small windows
        for (Tab t : Tab.values()) {
            Ui.TabBtn b = new Ui.TabBtn(t.title, () -> tab == t, () -> { tab = t; scroll = 0; clearAndInit(); });
            b.setX(left + 6); b.setY(ty); b.setWidth(SIDE - 12); b.setHeight(step - 2);
            b.setTooltip(Tooltip.of(Text.literal(t.tip)));
            addDrawableChild(b);
            ty += step;
        }
        Ui.Pill master = new Ui.Pill(ai::isEnabled, ai::toggle);
        master.setX(left + pw - 122); master.setY(top + 8); master.setWidth(112); master.setHeight(20);
        master.setTooltip(Tooltip.of(Text.literal("Master switch. Turns the whole AI on or off. When off, you have full control and all keys are released. Also bound to F7.")));
        addDrawableChild(master);

        switch (tab) {
            case DASHBOARD -> buildDashboard();
            case COMBAT -> buildCombat();
            case MOVEMENT -> buildMovement();
            case SURVIVAL -> buildSurvival();
            case INTELLIGENCE -> buildIntelligence();
            case PRACTICE -> buildPractice();
            case INSIGHTS -> buildInsights();
            case BRAIN -> buildBrain();
            case ADVANCED -> buildAdvanced();
        }
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyInput input) {
        var open = dev.nexopvp.events.EventHandler.openKey;
        if (open != null && open.matchesKey(input) && !(getFocused() instanceof TextFieldWidget)) { close(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public void removed() {
        Secrets.save();
        ConfigManager.save();
        MemoryStore.saveIfDirty();
    }

    // ================================================================== row builders

    private Row add(Kind k, String label, String desc, String tip, int h) {
        Row r = new Row(k, label, desc, tip, h);
        rows.add(r);
        return r;
    }

    /** Tooltip area covering the whole row. Added after the row's controls so clicks still reach them. */
    private void finish(Row r) {
        if (r.tip == null || r.tip.isEmpty()) return;
        r.hover = new Ui.Hover();
        r.hover.setTooltip(Tooltip.of(Text.literal(r.tip)));
        addDrawableChild(r.hover);
    }

    private void header(String t) { add(Kind.HEADER, t, "", "", 22); }

    private void toggle(String label, String desc, String tip, BooleanSupplier get, Consumer<Boolean> set) {
        Row r = add(Kind.SWITCH, label, desc, tip, 34);
        r.w = addDrawableChild(new Ui.Toggle(get, () -> set.accept(!get.getAsBoolean())));
        finish(r);
    }

    private void slider(String label, String desc, String tip, String unit, double min, double max, double step, double cur, Consumer<Double> set) {
        Row r = add(Kind.SLIDER, label, desc, tip, 34);
        r.w = addDrawableChild(new ConfigSlider(0, 0, 120, 18, label, unit, min, max, step, cur, set));
        finish(r);
    }

    private void chips(String label, String desc, String tip, List<String> opts, Supplier<String> get, Consumer<String> set) {
        int h = opts.size() <= 3 ? 34 : 36 + ((opts.size() + 3) / 4) * 22;
        Row r = add(Kind.CHIPS, label, desc, tip, h);
        for (String o : opts) {
            Ui.Chip chip = new Ui.Chip(Ui.pretty(o), () -> o.equals(get.get()), () -> set.accept(o));
            r.chips.add(addDrawableChild(chip));
        }
        finish(r);
    }

    private void button(String label, String desc, String tip, Supplier<String> text, boolean danger, Runnable action) {
        Row r = add(Kind.BUTTON, label, desc, tip, 34);
        r.w = addDrawableChild(new Ui.Btn(text, danger, action));
        finish(r);
    }

    private void field(String label, String desc, String tip, String text, int max, boolean secret, Consumer<String> onChange) {
        Row r = add(Kind.FIELD, label, desc, tip, 34);
        if (secret) {
            r.w = addDrawableChild(new SecretField(textRenderer, 0, 0, 220, 18, Text.literal(label), text, onChange));
        } else {
            TextFieldWidget f = new TextFieldWidget(textRenderer, 0, 0, 220, 18, Text.literal(label));
            f.setMaxLength(max);
            f.setText(text);
            f.setChangedListener(onChange);
            r.w = addDrawableChild(f);
        }
        finish(r);
    }

    private void info(String tip, Supplier<String> text) {
        Row r = add(Kind.INFO, "", "", tip, 24);
        r.info = text;
        finish(r);
    }

    // ================================================================== tab contents

    private void buildCombat() {
        header("Targeting");
        toggle("Autonomous combat", "Allow the AI to attack",
                "When off, the AI will not attack or choose combat styles. Survival (healing, totems, pearls) still runs, which is handy for testing survival on its own.",
                () -> c().autonomousCombat, v -> c().autonomousCombat = v);
        chips("Target preference", "Who to fight first",
                "Nearest: closest player. Lowest HP: weakest first. Highest threat: best weapon/armor first. Last attacker: whoever hit you most recently. A small stickiness bonus stops it flickering between targets.",
                ConfigManager.TARGET_PREFS, () -> c().targetPreference, v -> c().targetPreference = v);
        toggle("Skip teammates", "Ignore your scoreboard team",
                "Never targets players on the same scoreboard team as you.",
                () -> c().skipTeammates, v -> c().skipTeammates = v);
        toggle("Skip creative players", "They cannot be damaged",
                "Creative-mode players are invulnerable, so fighting them is pointless. Turn off only if your challenge setup needs it.",
                () -> c().skipCreative, v -> c().skipCreative = v);
        field("Ignored players", "Comma separated names",
                "Names the AI will never attack, for example you and your admins. Not case sensitive.",
                String.join(", ", c().ignoredNames), 1000, false, s -> {
                    List<String> l = new ArrayList<>();
                    for (String n : s.split(",")) if (!n.trim().isEmpty()) l.add(n.trim());
                    c().ignoredNames = l;
                });

        header("Combat style");
        chips("Style", "Auto picks per fight",
                "AUTO lets the decision engine choose using gear, opponent behaviour and what it has learned. Picking one forces it (it falls back if you lack the items). Sword: sprint hits. Axe: breaks shields. Mace: fall-damage smashes, uses wind charges. Spear: long-reach pokes. Crit: jump-timed critical hits. Shield: guard and counter. Crystal: end crystals on obsidian.",
                ConfigManager.STYLES, () -> c().combatStyle, v -> c().combatStyle = v);
        toggle("Strategy switching", "Change style mid-fight",
                "Allows switching style during a fight when another scores clearly better (with a cooldown so it does not flip-flop). Off locks the style chosen at the start.",
                () -> c().strategySwitching, v -> c().strategySwitching = v);

        toggle("Spear charge attack", "Hold-to-charge runs",
                "Spear only. Besides jabbing, the AI takes a 6 to 14 block run-up and holds the charge through the target (damage scales with speed), then backs off for the next run. Off = jabs only. Timings are best-effort, so tune by testing.",
                () -> c().spearCharge, v -> c().spearCharge = v);

        header("Personality");
        slider("Aggression", "Offense vs safety",
                "0 to 100. High favours offensive styles (mace, axe, crystal) and pressing the attack; low favours shield and crit play. The AI also shifts this per opponent based on how past fights went.",
                "", 0, 100, 1, c().aggression, v -> c().aggression = v.intValue());
        slider("Defensiveness", "Caution when hurt",
                "0 to 100. Raises the health level at which the AI retreats and plays safer.",
                "", 0, 100, 1, c().defensiveness, v -> c().defensiveness = v.intValue());
        slider("Preferred range", "Fighting distance",
                "Distance in blocks the AI tries to hold in melee. Spear and crystal styles use their own ranges.",
                " b", 1.5, 4.5, 0.1, c().preferredRange, v -> c().preferredRange = v);
        slider("Max target range", "Ignore players farther away",
                "Players beyond this distance (blocks) are not considered targets.",
                " b", 8, 96, 1, c().maxTargetRange, v -> c().maxTargetRange = v);
        slider("Aim speed", "Degrees per tick",
                "Maximum turn speed. Lower looks smoother and more human; higher tracks fast movers better.",
                "\u00b0", 10, 90, 1, c().aimSpeed, v -> c().aimSpeed = v.intValue());
    }

    private void buildMovement() {
        header("Control");
        toggle("Manual override", "Your keys win",
                "While you hold a movement or jump key, you steer and the AI keeps aiming and attacking. It takes over again half a second after you let go.",
                () -> c().manualOverride, v -> c().manualOverride = v);
        header("Air and clutch");
        toggle("Elytra and fireworks", "Fly to far or fleeing targets",
                "Only works if an elytra is already worn and fireworks are in the inventory. Chases targets over 18 blocks away and flees by air when retreating. It lands and fights on foot within about 10 blocks.",
                () -> c().useElytra, v -> c().useElytra = v);
        toggle("Elytra mace dive", "Climb, swap, smash", "While gliding toward a target, climbs with fireworks, swaps the elytra for a chestplate mid-air (which ends the glide) and dives onto them with the mace. Needs a worn elytra, 2+ fireworks, a mace and a chestplate in the inventory.", () -> c().elytraMace, v -> c().elytraMace = v);
        toggle("Water-bucket clutch", "Cancel deadly falls",
                "When falling fast onto a dangerous drop, places water just before landing and picks it up afterwards. Falls back to a wind charge if there is no bucket and the fall is lethal.",
                () -> c().waterClutch, v -> c().waterClutch = v);
        header("Positioning");
        chips("Behavior", "Overall spacing style",
                "Adaptive: close in normally. Aggressive: crowd the target. Kiting: hold distance and poke, best with a spear.",
                ConfigManager.MOVEMENT, () -> c().movementBehavior, v -> c().movementBehavior = v);
        toggle("Strafing", "Sidestep while fighting",
                "Moves side to side with randomised timing, tuned against opponents who strafe a lot, to make you harder to hit.",
                () -> c().strafe, v -> c().strafe = v);
        slider("Strafe intensity", "How often it changes direction",
                "Higher means more frequent, less predictable direction changes.",
                "", 0, 100, 1, c().strafeIntensity, v -> c().strafeIntensity = v.intValue());
        toggle("Bunny hop", "Hop while closing or fleeing",
                "Jumps while approaching or retreating to move faster and be harder to hit.",
                () -> c().bunnyHop, v -> c().bunnyHop = v);
        header("Chasing and retreating");
        toggle("Pursue fleeing targets", "Run down escapers",
                "Chases targets that open distance. With Auto pearl on and Resource saving off it may also throw a pearl to catch up.",
                () -> c().pursueFleeing, v -> c().pursueFleeing = v);
        slider("Retreat below", "Health percent",
                "When health drops under this and it cannot heal safely, the AI runs. It still fights back if cornered, if the enemy is nearly dead, or after a long failed escape.",
                "%", 5, 80, 1, c().retreatHealthPercent, v -> c().retreatHealthPercent = v.intValue());
        toggle("Pathfinding", "Route around walls and gaps",
                "When the straight line to the target is blocked or it is far above or below, the AI plans an A* route (step-ups, drops up to 3 blocks, no lava or fire) and follows it. Off = walks straight at the target.",
                () -> c().usePathfinding, v -> c().usePathfinding = v);
        slider("Path search budget", "Nodes per search",
                "How many blocks the path search may explore before settling for the best partial route. Higher finds longer routes but costs a little more CPU when a search runs (at most every half second).",
                "", 100, 2000, 50, c().pathNodeBudget, v -> c().pathNodeBudget = v.intValue());
        toggle("Avoid hazards", "Lava, fire, drops",
                "Will not step toward lava, fire, cactus, magma blocks, campfires, berry bushes, or drops of more than 3 blocks.",
                () -> c().avoidHazards, v -> c().avoidHazards = v);
    }

    private void buildSurvival() {
        header("Inventory and potions");
        toggle("Smart inventory", "Keep key items on the hotbar",
                "While calm, moves weapons, healing, pearls, crystals and similar items to the hotbar. Slot 9 stays free as a swap buffer.",
                () -> c().smartInventory, v -> c().smartInventory = v);
        toggle("Drop junk", "Rotten flesh, spider eyes...",
                "Drops rotten flesh, spider eyes, poisonous potatoes and pufferfish while calm. Off by default because dropping items is irreversible.",
                () -> c().dropJunk, v -> c().dropJunk = v);
        toggle("Potion logic", "Drink buffs when calm",
                "Drinks strength, speed, resistance, fire resistance and (when hurt) regeneration potions when no enemy is close and the effect is missing.",
                () -> c().potionLogic, v -> c().potionLogic = v);
        toggle("Offensive potions", "Throw harming and debuff splashes",
                "Throws splash harming (when the enemy is low), slowness, weakness or poison at 3.5 to 9 blocks.",
                () -> c().offensivePotions, v -> c().offensivePotions = v);
        header("Healing");
        toggle("Auto heal", "Use apples and potions",
                "Eats golden apples or uses healing potions when health is low. Slow items are only started when the enemy is far enough away; instant potions can be used any time.",
                () -> c().autoHeal, v -> c().autoHeal = v);
        slider("Heal below", "Health percent",
                "Healing starts under this health level. The AI raises it per opponent if it learns that it died with healing left unused.",
                "%", 10, 95, 1, c().healBelowPercent, v -> c().healBelowPercent = v.intValue());
        chips("Heal priority", "Which item first",
                "Gapple first: golden apples, enchanted ones when urgent. Potion first: instant health potions. Egapple first: enchanted golden apples whenever allowed.",
                ConfigManager.HEAL_PRIO, () -> c().healPriority, v -> c().healPriority = v);
        toggle("Resource saving", "Keep rare items",
                "Keeps enchanted golden apples and ender pearls for real emergencies instead of spending them early.",
                () -> c().resourceSaving, v -> c().resourceSaving = v);
        header("Defensive items");
        toggle("Auto pearl", "Escape and chase pearls",
                "Throws an ender pearl away from the enemy when nearly dead with no instant healing, and (if Resource saving is off) to chase a fleeing healthy target.",
                () -> c().autoPearl, v -> c().autoPearl = v);
        toggle("Auto totem", "Totem in off-hand",
                "Keeps a Totem of Undying in the off-hand whenever one is in the inventory.",
                () -> c().autoTotem, v -> c().autoTotem = v);
        toggle("Auto shield", "Shield in off-hand",
                "Puts a shield in the off-hand when no totem is needed. Required for the Shield combat style.",
                () -> c().autoShield, v -> c().autoShield = v);
        header("Upkeep");
        toggle("Auto armor", "Equip and upgrade armor",
                "Fills empty armor slots and swaps in better or much fresher pieces while no enemy is close.",
                () -> c().autoArmor, v -> c().autoArmor = v);
        toggle("Auto eat", "Eat when hungry and safe",
                "Eats normal food when hunger is low and no enemy is close. Avoids harmful foods.",
                () -> c().autoEat, v -> c().autoEat = v);
    }

    private void buildIntelligence() {
        header("Tactics");
        toggle("Bow harassment", "Shoot far targets", "Uses a bow or crossbow (with arrows) on targets 12 to 40 blocks away that are in sight and no other enemies are close. It switches back to melee when they close in.", () -> c().rangedHarass, v -> c().rangedHarass = v);
        toggle("Fishing rod pull", "Yank them into range", "Casts a fishing rod at a target 4 to 7 blocks away and reels it in after a few ticks to pull them close. Needs a fishing rod in the inventory.", () -> c().useRod, v -> c().useRod = v);
        toggle("S-tap", "Reset knockback", "After every third hit the AI briefly steps back (instead of the usual sprint reset) to reset knockback and keep its spacing.", () -> c().sTap, v -> c().sTap = v);
        toggle("Dodge projectiles", "Sidestep arrows", "Detects arrows and tridents flying at you and strafes out of their path for a few ticks.", () -> c().dodgeProjectiles, v -> c().dodgeProjectiles = v);
        toggle("Lunge air chain", "Spear lunge in the air", "With a Lunge spear and wind charges, jabs with the spear in the air to dash toward the target, swaps back to the wind charges, and repeats up to 3 times before the mace smash. Needs food 10+, a spear with Lunge and wind charges.", () -> c().lungeChain, v -> c().lungeChain = v);
        toggle("Half-swing", "Swing at 86% cooldown", "Sword and crit styles swing as soon as the cooldown passes about 86%. Critical hits and sprint knockback still work from 84.8%, and the faster tempo means more hits land before the opponent's next swing.", () -> c().halfSwing, v -> c().halfSwing = v);
        toggle("Jump reset", "Jump when hit", "Jumps the moment a hit lands, which cuts the horizontal knockback taken so the AI stays in range and keeps the trade even.", () -> c().jumpReset, v -> c().jumpReset = v);
        toggle("Hit-dodging spacing", "Step out of their reach", "While the attack cooldown is still charging and the opponent is about to swing, the AI backs just outside their reach so the hit misses, then closes in again when it can strike.", () -> c().spacing, v -> c().spacing = v);
        toggle("Crit timing", "Hit on the way down", "Sword, axe and spear jump as their cooldown nears full and swing while falling for a critical hit (+50% damage). It never waits more than half a second.", () -> c().critTiming, v -> c().critTiming = v);
        toggle("Pearl + wind mace", "Pearl in, launch, smash", "With a mace, wind charges and a pearl, throws the pearl at the target and, the moment it teleports you in, jumps and fires a wind charge down for a mace smash.", () -> c().pearlMace, v -> c().pearlMace = v);
        toggle("Attribute swap", "Swap items for one hit", "Swaps to the best item for a single hit in the same tick (axe against a raised shield, mace when falling) and returns to the main weapon next tick. Because the swap and hit happen before the game's tick, the attack cooldown is not lost.", () -> c().attributeSwap, v -> c().attributeSwap = v);
        toggle("Cobweb trap", "Web their feet", "Places a cobweb at the target's feet from 3 to 5 blocks away, then fights them while they are slowed. Needs cobwebs in the inventory.", () -> c().useCobwebs, v -> c().useCobwebs = v);
        toggle("Exploit totem pops", "Press after a pop", "When the target's totem pops, the AI becomes more aggressive for 4 seconds and does not retreat unless badly hurt.", () -> c().exploitTotemPop, v -> c().exploitTotemPop = v);
        toggle("Auto-tune settings", "Learn aggression, healing...", "Tries small changes to aggression, defensiveness, heal and retreat thresholds, range, crit timing, attribute swap and S-tap, 8 fights each, and keeps what scores better. Results are noisy, so it needs dozens of fights. It changes your settings; turn it off to stop.", () -> c().autoTune, v -> c().autoTune = v);
        button("Tuner status", "What it is testing", "Shows how many changes it accepted and rejected and what it is testing now.",
                () -> "Show", false, () -> flash(dev.nexopvp.ai.learning.ParamTuner.describe(MemoryStore.data().tuner)));
        button("Reset tuner", "Forget tuning progress", "Clears the tuner's progress. Your current settings stay as they are.",
                () -> "Reset", true, () -> { MemoryStore.data().tuner = null; MemoryStore.markDirty(); flash("Tuner reset"); });
        header("Explosives");
        toggle("Slow-fall opener", "Crystal style", "Shoots a slow-falling arrow, pearls in, then crystals. Needs a bow, the arrow and crystals.", () -> c().slowFallCombo, v -> c().slowFallCombo = v);
        toggle("Anchor bombs", "Overworld and End", "Places, charges and detonates a respawn anchor near the target when it hurts them more than you. Needs anchors and glowstone. Destroys terrain.", () -> c().anchorBombs, v -> c().anchorBombs = v);
        toggle("Bed bombs", "Nether and End", "Places and detonates a bed near the target when it hurts them more than you. Destroys terrain.", () -> c().bedBombs, v -> c().bedBombs = v);
        toggle("Pearl wind boost", "Spear and mace", "Throws a pearl up, wind charges it and comes down with the spear or mace. Needs pearls, wind charges and a water bucket, with water clutch on.", () -> c().pearlWindBoost, v -> c().pearlWindBoost = v);
        toggle("Lava combo", "Needs lava bucket", "Pours lava at their feet after a hit and scoops it back. Burns terrain and items.", () -> c().useLava, v -> c().useLava = v);
        header("Timing");
        slider("Pearl to wind charge", "Pearl boost", "Gap between throwing the pearl and the wind charge.", "ticks", 0, 5, 1, c().pearlWindDelay, v -> c().pearlWindDelay = v.intValue());
        slider("W-tap longest hold", "After a hit", "Most ticks forward stays released when they are not knocked back.", "ticks", 2, 12, 1, c().wtapMaxTicks, v -> c().wtapMaxTicks = v.intValue());
        slider("Crystal delay", "Place and break", "Ticks between crystal actions.", "ticks", 1, 10, 1, c().crystalDelay, v -> c().crystalDelay = v.intValue());
        slider("Obsidian delay", "Between bases", "Ticks before placing another obsidian.", "ticks", 2, 20, 1, c().obsidianDelay, v -> c().obsidianDelay = v.intValue());
        slider("Anchor step delay", "Place, charge, detonate", "Ticks between anchor or bed clicks.", "ticks", 1, 10, 1, c().anchorDelay, v -> c().anchorDelay = v.intValue());
        slider("Spear cooldown", "Between charges", "Ticks before the next spear charge.", "ticks", 10, 100, 1, c().spearCooldown, v -> c().spearCooldown = v.intValue());
        slider("Heal delay", "Between heals", "Ticks to wait after eating or drinking.", "ticks", 2, 40, 1, c().healDelay, v -> c().healDelay = v.intValue());
        slider("Slow-fall repeat", "Opener cooldown", "Seconds before the slow-fall opener runs again.", "s", 5, 30, 1, c().slowFallCooldownSec, v -> c().slowFallCooldownSec = v.intValue());
        header("Advanced learning");
        toggle("Reinforcement learning", "Value of each style across all opponents",
                "Trains a small action-value model after every fight. It adds a learned term to the style choice, so lessons carry over to opponents it has never met.",
                () -> c().rlEnabled, v -> c().rlEnabled = v);
        toggle("Sequence prediction", "Predict the next action",
                "Learns per-opponent habits (for example swing then block) and uses them to pre-empt swings, blocks and heals.",
                () -> c().sequencePrediction, v -> c().sequencePrediction = v);
        toggle("Simulation priors", "Start with sensible guesses",
                "Uses a built-in duel simulator as a weak prior for opponents with fewer than 4 fights. The simulator uses hand-chosen assumptions, not evidence, and real results override it quickly.",
                () -> c().useSimPriors, v -> c().useSimPriors = v);
        toggle("Loadout adaptation", "Pick styles from what it carries",
                "Weights style choice and aggression by the gear actually in the inventory (tiers, crystals, wind charges, healing, totems, armor).",
                () -> c().loadoutAdaptation, v -> c().loadoutAdaptation = v);
        toggle("Multi-opponent awareness", "Fight crowds sensibly",
                "Counts nearby enemies, raises risk and the retreat threshold, prefers weakened targets and flees away from the group centre.",
                () -> c().crowdAware, v -> c().crowdAware = v);
        toggle("Crystal defense", "Break dangerous crystals",
                "Destroys nearby end crystals that would deal heavy damage to you.",
                () -> c().crystalDefense, v -> c().crystalDefense = v);
        button("Warm start from simulation", "Run the duel simulator",
                "Runs a few thousand simulated duels against six opponent archetypes and stores the results as weak priors. These are assumptions of the simulator, not real evidence.",
                () -> "Run", false, () -> { MemoryStore.data().simPriors = dev.nexopvp.sim.SelfPlay.priors(400, System.nanoTime()); MemoryStore.markDirty(); flash("Simulation priors stored"); });
        header("Learning");
        toggle("Adaptive learning", "Record every fight",
                "Records each fight (damage traded, outcome, styles used, mistakes) and updates opponent profiles. Off means nothing is learned or saved.",
                () -> c().adaptiveLearning, v -> c().adaptiveLearning = v);
        toggle("Opponent memory", "Remember players between sessions",
                "Saves per-player profiles to disk so the AI remembers how each opponent fights. Off keeps profiles only until you quit the game.",
                () -> c().opponentMemory, v -> c().opponentMemory = v);
        toggle("Strategy adaptation", "Actually use what was learned",
                "Applies the learning: style scores get a bonus or penalty from past results against that player, and heal, aggression and retreat settings shift per opponent. Off means recording only.",
                () -> c().strategyAdaptation, v -> c().strategyAdaptation = v);
        header("Data");
        button("Clear opponent memory", "Forget all players",
                "Deletes every opponent profile but keeps overall statistics and fight history.",
                () -> "Clear", false, () -> { MemoryStore.clearOpponents(); flash("Opponent profiles cleared"); });
        button("Reset all learning data", "Profiles, stats, history",
                "Permanently wipes everything the AI has learned. Click twice to confirm.",
                () -> confirmWipe ? "Click again to wipe" : "Wipe", true, () -> {
                    if (!confirmWipe) { confirmWipe = true; return; }
                    MemoryStore.clearAll(); confirmWipe = false; flash("All learning data wiped");
                });
    }

    private void buildPractice() {
        info("Practice mode makes the AI fight only your sparring partners, pause between rounds, and deliberately try every combat style so the learning has data. Practice fights are counted separately from real ones.",
                () -> {
                    var d = MemoryStore.data();
                    String s = "Practice: " + (c().practiceMode ? "ON" : "OFF") + "   Partners: " + c().practicePartners.size()
                            + "\nRounds " + d.practiceTotal + "   Wins " + d.practiceWins + "   Losses " + d.practiceLosses;
                    if (c().practiceMode && c().practicePartners.isEmpty()) s += "\nAdd at least one partner, otherwise the AI will not attack anyone.";
                    return s;
                });
        header("Sparring");
        toggle("Practice mode", "Fight partners only",
                "When on, the AI attacks only the players listed below (nobody if the list is empty), waits between rounds, and tags the fights as practice. Turn it off before the real challenge.",
                () -> c().practiceMode, v -> c().practiceMode = v);
        field("Sparring partners", "Comma separated names",
                "Names of the players to train against, for example your alt account or an admin. Not case sensitive.",
                String.join(", ", c().practicePartners), 1000, false, s -> {
                    List<String> l = new ArrayList<>();
                    for (String n : s.split(",")) if (!n.trim().isEmpty()) l.add(n.trim());
                    c().practicePartners = l;
                });
        button("Add nearest player", "Adds the closest player",
                "Adds the nearest other player in the world to the partner list. Stand next to your sparring partner and click.",
                () -> "Add nearest", false, this::addNearestPartner);
        header("Training");
        toggle("Explore all styles", "Try every available style",
                "Adds a score bonus to any combat style that has little data against this partner, so each one gets tried. Switch off once it has learned enough and you want it to play to its strengths.",
                () -> c().practiceExplore, v -> c().practiceExplore = v);
        slider("Pause between rounds", "Seconds",
                "Idle time after a round ends, so the AI heals, eats and re-equips before engaging again. During the pause it keeps its survival logic.",
                " s", 0, 30, 1, c().practicePauseSec, v -> c().practicePauseSec = v.intValue());
        info("Tips: practice is only as good as the partner. Fight with different gear and styles (mace, shield, crystals), because the AI learns what works against what it sees.",
                () -> "Tip: vary the partner's gear and style. The AI learns what works against what it sees, so one repeated pattern teaches it very little.");
    }

    private void addNearestPartner() {
        var me = client.player;
        var w = client.world;
        if (me == null || w == null) return;
        net.minecraft.entity.player.PlayerEntity best = null;
        double bd = Double.MAX_VALUE;
        for (var o : w.getPlayers()) {
            if (o == me) continue;
            double d = me.distanceTo(o);
            if (d < bd) { bd = d; best = o; }
        }
        if (best == null) { flash("No other player nearby"); return; }
        String n = best.getName().getString();
        if (c().practicePartners.stream().noneMatch(x -> x.equalsIgnoreCase(n))) c().practicePartners.add(n);
        flash("Added " + n + " as a sparring partner");
        clearAndInit();
    }

    private void buildBrain() {
        info("An LLM never controls your inputs. It acts as a strategist: every few seconds it receives a compact numeric snapshot of the fight and answers with a preferred combat style plus small, clamped nudges. If the API fails or is slow, the AI simply keeps using its own brain.",
                () -> "The LLM is an optional strategist. It gets numbers (health, gear, distance, opponent habits), never your chat or coordinates, and can only nudge the AI's own decisions.");
        header("Connection");
        toggle("Enable LLM advisor", "Use an AI model as strategist",
                "Master switch for all LLM features. Calls run on a background thread and are rate limited, so they cannot lag the game.",
                () -> c().llmEnabled, v -> c().llmEnabled = v);
        chips("Provider", "API format",
                "Anthropic, OpenAI, Groq, Gemini, or Custom: any OpenAI-compatible server (OpenRouter, Ollama, LM Studio...). Switching provider swaps the default model if you have not changed it.",
                ConfigManager.PROVIDERS, () -> c().llmProvider, v -> {
                    String old = c().llmProvider;
                    c().llmProvider = v;
                    if (c().llmModel.isBlank() || c().llmModel.equals(ConfigManager.defaultModel(old))) c().llmModel = ConfigManager.defaultModel(v);
                    clearAndInit();
                });
        field("API key", Secrets.fromEnvOnly() ? "Using NEXOPVP_API_KEY" : "Hidden when not selected",
                "Stored in config/nexopvp/secrets.json (owner-only where supported), never in config exports. Shown masked unless the box is selected. You can instead set the NEXOPVP_API_KEY environment variable. Local servers (Ollama) may not need a key.",
                Secrets.stored(), 400, true, Secrets::set);
        field("Model", "Model name",
                "Model identifier sent to the API. Small fast models are best here (the advice is short). Defaults: Anthropic claude-haiku-5-5, OpenAI gpt-4o-mini, Custom llama3.1.",
                c().llmModel, 80, false, s -> c().llmModel = s.trim());
        field("Base URL", "Blank = provider default",
                "Blank uses the official endpoint. For Custom, enter an OpenAI-compatible base such as http://localhost:11434/v1 for Ollama. Remote servers must use HTTPS; plain HTTP is only allowed for localhost and LAN addresses so your key cannot leak.",
                c().llmBaseUrl, 200, false, s -> c().llmBaseUrl = s.trim());
        button("Test connection", "Sends one tiny request",
                "Saves the key and makes one small test call so you can confirm the key, model and URL work. Result appears below.",
                () -> "Test", false, () -> { Secrets.save(); ai.llm.test(); flash("Testing connection..."); });
        info("Shows the latest result from the LLM advisor.", () -> {
            LlmAdvisor l = ai.llm;
            String s = "Status: " + l.statusText() + "\nCalls this hour: " + l.callsLastHour() + " / " + c().llmMaxCallsPerHour
                    + "   Total: " + l.callsTotal + "   Last latency: " + l.lastLatencyMs + " ms";
            if (!l.lastError.isEmpty()) s += "\nLast error: " + l.lastError;
            if (!l.lastReview.isEmpty()) s += "\nLast review: " + l.lastReview;
            return s;
        });

        header("What the LLM may do");
        toggle("Live tactical advice", "During fights",
                "Every few seconds in a fight it suggests a style and small adjustments to aggression, healing and retreat. The suggestion is a score bonus and expires quickly; it never overrides survival.",
                () -> c().llmLive, v -> c().llmLive = v);
        toggle("Post-fight review", "After each fight",
                "After a fight it receives a summary and writes a short coaching note stored on that opponent's profile (visible in Insights).",
                () -> c().llmReview, v -> c().llmReview = v);
        toggle("Allow profile adjustments", "Bounded nudges",
                "Lets reviews nudge learned heal, aggression and retreat values for that opponent, at most 4 points per review and within fixed limits.",
                () -> c().llmAdjustProfiles, v -> c().llmAdjustProfiles = v);
        toggle("Anonymize opponent names", "Send 'opponent'",
                "Replaces the player's name with the word 'opponent' in everything sent to the API. Recommended, especially on a public server.",
                () -> c().llmAnonymize, v -> c().llmAnonymize = v);

        header("Limits");
        slider("Advice interval", "Seconds between live calls",
                "Minimum seconds between live-advice calls. Longer is cheaper.",
                " s", 4, 60, 1, c().llmIntervalSec, v -> c().llmIntervalSec = v.intValue());
        slider("Max calls per hour", "Hard cost cap",
                "No more than this many calls per rolling hour, live and review combined.",
                "", 5, 1000, 5, c().llmMaxCallsPerHour, v -> c().llmMaxCallsPerHour = v.intValue());
        slider("Timeout", "Seconds per call",
                "Calls slower than this are dropped and the AI carries on by itself.",
                " s", 4, 40, 1, c().llmTimeoutSec, v -> c().llmTimeoutSec = v.intValue());
        button("Remove stored API key", "Deletes secrets.json key",
                "Clears the saved key from memory and disk. An environment variable key, if set, is unaffected.",
                () -> "Remove", true, () -> { Secrets.set(""); Secrets.save(); flash("API key removed"); clearAndInit(); });
    }

    private void buildAdvanced() {
        header("Performance");
        slider("Decision interval", "Ticks between re-evaluations",
                "How often the AI re-picks its target and combat style (20 ticks = 1 second). Lower is more reactive; higher uses less CPU. Aiming, movement and attacks still run every tick.",
                " t", 1, 20, 1, c().decisionIntervalTicks, v -> c().decisionIntervalTicks = v.intValue());
        toggle("Low performance mode", "Fewer decisions per second",
                "Forces re-evaluation to at most every 8 ticks. Use on weak machines.",
                () -> c().lowPerformance, v -> c().lowPerformance = v);
        toggle("Debug mode", "Show decisions in action bar",
                "Shows the current state, style, target, health and the reason for the last decision above the hotbar.",
                () -> c().debug, v -> c().debug = v);
        header("Playtest tools");
        toggle("Record replays", "Save fights for playback", "Records both players' positions, health and the AI's style every quarter second and keeps the newest 40 fights.", () -> c().recordReplays, v -> c().recordReplays = v);
        button("Replay viewer", "Watch recorded fights", "Opens a top-down playback of recorded fights.",
                () -> "Open", false, () -> net.minecraft.client.MinecraftClient.getInstance().setScreen(new ReplayScreen(this)));
        toggle("Log fights", "One CSV row per fight",
                "Appends each fight (outcome, damage, style, mistakes) to config/nexopvp/logs/fights.csv for tuning.",
                () -> c().logFights, v -> c().logFights = v);
        toggle("Show HUD", "In-game overlay",
                "Shows state, style, target, predictions and loadout on screen.",
                () -> c().hudEnabled, v -> c().hudEnabled = v);
        chips("HUD corner", "Where the overlay sits", "Screen corner for the overlay.",
                ConfigManager.CORNERS, () -> c().hudCorner, v -> c().hudCorner = v);
        button("Export diagnostics", "Recent decisions and loadout",
                "Writes the last 200 style decisions, loadout and settings summary to config/nexopvp/logs/diagnostics.txt. The API key is never included.",
                () -> "Export", false, () -> flash(dev.nexopvp.tools.FightLogger.diagnostics(ai.decision.log, ai.loadout.summary(), "State " + ai.state + ", style " + ai.style() + "\n" + profileSummary()) != null ? "Saved logs/diagnostics.txt" : "Export failed"));
        header("Profiles");
        chips("Profile", "Presets and saved profiles", "Pick a built-in preset or one you saved, then press Load.",
                dev.nexopvp.tools.ProfileManager.list(), () -> selProfile, v -> selProfile = v);
        button("Load profile", "Apply the selected profile", "Replaces your settings with the profile. The AI on/off state is kept.",
                () -> "Load", false, () -> { flash(dev.nexopvp.tools.ProfileManager.load(selProfile) ? "Loaded " + selProfile : "Load failed"); clearAndInit(); });
        field("Save current as", "Profile name", "Letters, digits, spaces, dash and underscore, up to 32 characters.", newProfile, 32, false, s -> newProfile = s);
        button("Save profile", "Store the current settings", "Saves your settings under the name above. The API key is not saved.",
                () -> "Save", false, () -> { boolean ok = dev.nexopvp.tools.ProfileManager.save(newProfile); flash(ok ? "Saved " + newProfile : "Invalid name"); if (ok) { selProfile = newProfile.trim(); clearAndInit(); } });
        header("Appearance");
        chips("Accent color", "Panel highlight",
                "Changes the highlight color of this panel.",
                ConfigManager.ACCENTS, () -> c().uiAccent, v -> c().uiAccent = v);
        header("Configuration");
        button("Export settings", "Save to config_export.json",
                "Writes your settings to config/nexopvp/config_export.json. The API key is never included.",
                () -> "Export", false, () -> flash(ConfigManager.exportConfig() ? "Exported to config/nexopvp/config_export.json" : "Export failed"));
        button("Import settings", "Load config_export.json",
                "Loads settings from config/nexopvp/config_export.json (the AI on/off state is kept).",
                () -> "Import", false, () -> { flash(ConfigManager.importConfig() ? "Imported settings" : "Import failed (file missing or invalid)"); clearAndInit(); });
        button("Reset settings", "Back to defaults",
                "Restores every setting to its default. Learning data and your API key are not touched.",
                () -> "Reset", true, () -> { ConfigManager.reset(); flash("Settings reset to defaults"); clearAndInit(); });
    }

    private void buildDashboard() {
        String[] tips = {
                "Whether the AI is on, what it is currently doing (searching, engaging, retreating, healing) and which combat style is active.",
                "Your current health, absorption, hunger and armor.",
                "The player the AI is fighting: distance, their health and the weapon they hold.",
                "Each bar is how well that style fits right now, combining gear, opponent behaviour, learning and your aggression setting. The highlighted style is the one in use. 'n/a' means you lack the required items.",
                "Totals across all recorded fights and whether learning is active."};
        for (String t : tips) addArea(t);
    }

    private void buildInsights() {
        addArea("Average reward per style across all opponents. Right of the center line means that style has tended to win trades; left means it has lost them.");
        addArea("Your most-fought opponents: record, which style works best against them, how the AI has adapted (heal, aggression, retreat) and their observed habits.");
        addArea("The most recent fights, with the main style used, damage dealt and taken, and any mistake the post-mortem found.");
    }

    private void addArea(String tip) {
        Ui.Hover h = new Ui.Hover();
        h.setTooltip(Tooltip.of(Text.literal(tip)));
        areas.add(addDrawableChild(h));
    }

    // ================================================================== layout

    private void layout() {
        int cx = cx(), cw = cw(), vt = vt(), vb = vb();
        scroll = Math.max(0, Math.min(scroll, maxScroll));
        int y = vt - (int) scroll;
        int start = y;
        for (Row r : rows) {
            if (r.kind == Kind.INFO) {
                r.lines = wrap(r.info.get(), cw - 28);
                r.h = 14 + r.lines.size() * 11;
            }
            r.y = y;
            boolean vis = r.y >= vt && r.y + r.h <= vb;
            int cy = r.y + (r.h - 18) / 2;
            switch (r.kind) {
                case SWITCH -> pos(r.w, cx + cw - 48, cy, 38, vis);
                case SLIDER -> pos(r.w, cx + cw - 10 - 172, cy, 120, vis);
                case BUTTON -> pos(r.w, cx + cw - 10 - 140, cy, 140, vis);
                case FIELD -> { int fw = Math.max(120, Math.min(250, cw - 230)); pos(r.w, cx + cw - 10 - fw, cy, fw, vis); }
                case CHIPS -> {
                    int n = r.chips.size();
                    if (n <= 3) {
                        int chipW = Math.max(50, Math.min(84, (cw - 220) / n));
                        int x0 = cx + cw - 10 - n * (chipW + 4) + 4;
                        for (int i = 0; i < n; i++) pos(r.chips.get(i), x0 + i * (chipW + 4), cy, chipW, vis);
                    } else {
                        int cols = 4, chipW = (cw - 20 - (cols - 1) * 4) / cols;
                        for (int i = 0; i < n; i++)
                            pos(r.chips.get(i), cx + 10 + (i % cols) * (chipW + 4), r.y + 32 + (i / cols) * 22, chipW, vis);
                    }
                }
                default -> {}
            }
            if (r.hover != null) r.hover.place(cx, r.y, cw, r.h, vis);
            y += r.h + 4;
        }
        if (!rows.isEmpty()) maxScroll = Math.max(0, (y - start) - (vb - vt));
    }

    private static void pos(ClickableWidget w, int x, int y, int width, boolean vis) {
        w.setX(x); w.setY(y); w.setWidth(width);
        w.visible = vis;
        w.active = vis;
    }

    private void place(int i, int x, int y, int w, int h) {
        if (i >= areas.size()) return;
        boolean vis = y >= vt() && y + h <= vb();
        areas.get(i).place(x, y, w, h, vis);
    }

    private List<String> wrap(String s, int maxW) {
        List<String> out = new ArrayList<>();
        for (String para : s.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ")) {
                String t = line.length() == 0 ? word : line + " " + word;
                if (line.length() > 0 && Ui.tr().getWidth(t) > maxW) {
                    out.add(line.toString());
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(t);
                }
            }
            out.add(line.toString());
        }
        return out;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        if (mx >= left + SIDE && mx < left + pw && my >= vt() && my <= vb()) {
            scroll = Math.max(0, Math.min(maxScroll, scroll - vertical * 22));
            return true;
        }
        return super.mouseScrolled(mx, my, horizontal, vertical);
    }

    // ================================================================== rendering

    @Override
    public void render(DrawContext g, int mx, int my, float delta) {
        mouseX = mx; mouseY = my;
        super.render(g, mx, my, delta);
    }

    /** Background pass: panel, header, sidebar, then all cards and painted content (widgets draw after this). */
    @Override
    public void renderBackground(DrawContext g, int mx, int my, float delta) {
        super.renderBackground(g, mx, my, delta);
        layout();
        int acc = Ui.accent();

        Ui.rrect(g, left - 1, top - 1, pw + 2, ph + 2, Ui.EDGE);
        Ui.rrect(g, left, top, pw, ph, Ui.PANEL);
        g.fill(left + 1, top + HEAD, left + pw - 1, top + HEAD + 1, Ui.EDGE);
        g.fill(left + 1, top + HEAD + 1, left + SIDE, top + ph - 1, Ui.SIDEBAR);
        g.fill(left + SIDE, top + HEAD + 1, left + SIDE + 1, top + ph - 1, Ui.EDGE);

        Ui.rrect(g, left + 12, top + 11, 12, 12, acc);
        Ui.text(g, "NexoPvP", left + 30, top + 7, Ui.TEXT);
        String sub = (c().practiceMode ? "PRACTICE  \u00b7  " : "") + (ai.isEnabled() ? ai.state + (ai.target != null ? "  \u2192  " + ai.target.getName().getString() : "") : "Standing by");
        Ui.text(g, sub, left + 30, top + 19, Ui.DIM);

        int cx = cx(), cw = cw(), vt = vt(), vb = vb();
        g.enableScissor(cx - 2, vt, cx + cw + 2, vb);
        if (tab == Tab.DASHBOARD) {
            int h = paintDashboard(g, cx, vt - (int) scroll, cw);
            maxScroll = Math.max(0, h - (vb - vt));
        } else if (tab == Tab.INSIGHTS) {
            int h = paintInsights(g, cx, vt - (int) scroll, cw);
            maxScroll = Math.max(0, h - (vb - vt));
        } else {
            paintRows(g, cx, cw, vt, vb);
        }
        g.disableScissor();

        // Scroll hint bar
        if (maxScroll > 0) {
            int trackH = vb - vt;
            int barH = Math.max(18, (int) (trackH * trackH / (trackH + maxScroll)));
            int barY = vt + (int) ((trackH - barH) * (scroll / maxScroll));
            g.fill(left + pw - 5, vt, left + pw - 3, vb, Ui.TRACK);
            g.fill(left + pw - 5, barY, left + pw - 3, barY + barH, acc);
        }

        // Footer
        g.fill(left + SIDE + 1, top + ph - FOOT, left + pw - 1, top + ph - FOOT + 1, Ui.EDGE);
        boolean showStatus = !status.isEmpty() && System.currentTimeMillis() - statusAt < 5000;
        Ui.text(g, showStatus ? status : "Hover any setting for an explanation", left + SIDE + 10, top + ph - 15, showStatus ? Ui.WARN : Ui.DIM);
        Ui.textR(g, "F6 close  \u00b7  F7 toggle AI", left + pw - 12, top + ph - 15, Ui.DIM);
    }

    private void paintRows(DrawContext g, int cx, int cw, int vt, int vb) {
        int acc = Ui.accent();
        for (Row r : rows) {
            if (r.y + r.h < vt || r.y > vb) continue;
            if (r.kind == Kind.HEADER) {
                Ui.text(g, r.label.toUpperCase(), cx + 2, r.y + 8, acc);
                g.fill(cx + 4 + Ui.tr().getWidth(r.label.toUpperCase()) + 6, r.y + 12, cx + cw, r.y + 13, Ui.EDGE);
                continue;
            }
            boolean hov = mouseX >= cx && mouseX < cx + cw && mouseY >= Math.max(r.y, vt) && mouseY < Math.min(r.y + r.h, vb);
            Ui.card(g, cx, r.y, cw, r.h, hov ? Ui.CARD_HOVER : Ui.CARD);
            if (r.kind == Kind.INFO) {
                for (int i = 0; i < r.lines.size(); i++) Ui.text(g, r.lines.get(i), cx + 12, r.y + 8 + i * 11, i == 0 ? Ui.TEXT : Ui.DIM);
                continue;
            }
            Ui.text(g, r.label, cx + 10, r.y + 6, Ui.TEXT);
            boolean grid = r.kind == Kind.CHIPS && r.chips.size() > 3;
            int right = grid ? cx + cw - 10 : (r.w != null ? r.w.getX() : r.chips.isEmpty() ? cx + cw : r.chips.get(0).getX());
            if (r.kind == Kind.SLIDER) right = r.w.getX();
            int maxW = Math.max(40, right - (cx + 10) - 10);
            Ui.text(g, Ui.tr().trimToWidth(r.desc, maxW), cx + 10, r.y + 18, Ui.DIM);
        }
    }

    // ------------------------------------------------------------------ dashboard

    private int paintDashboard(DrawContext g, int x, int y0, int w) {
        int acc = Ui.accent();
        int y = y0;
        var p = client.player;
        boolean on = ai.isEnabled();
        AiConfig cfg = c();
        int cw3 = (w - 16) / 3;

        // --- status card
        Ui.card(g, x, y, cw3, 74, Ui.CARD);
        place(0, x, y, cw3, 74);
        Ui.text(g, "STATUS", x + 10, y + 8, Ui.DIM);
        Ui.rrect(g, x + 10, y + 21, 66, 14, on ? 0xFF123D24 : 0xFF451A1A);
        Ui.text(g, on ? "ENABLED" : "DISABLED", x + 16, y + 24, on ? Ui.GOOD : Ui.BAD);
        Ui.text(g, "State  " + ai.state, x + 10, y + 42, Ui.TEXT);
        Ui.text(g, "Style  " + ai.style() + (cfg.combatStyle.equals("AUTO") ? " (auto)" : " (forced)"), x + 10, y + 55, Ui.TEXT);

        // --- health card
        int x2 = x + cw3 + 8;
        Ui.card(g, x2, y, cw3, 74, Ui.CARD);
        place(1, x2, y, cw3, 74);
        Ui.text(g, "YOUR HEALTH", x2 + 10, y + 8, Ui.DIM);
        if (p != null) {
            double hp = p.getHealth(), ab = p.getAbsorptionAmount(), mx = Math.max(1, p.getMaxHealth());
            double frac = Math.min(1, (hp + ab) / mx);
            Ui.text(g, String.format(java.util.Locale.ROOT, "%.1f / %.0f%s", hp, mx, ab > 0 ? String.format(java.util.Locale.ROOT, "  +%.0f", ab) : ""), x2 + 10, y + 22, Ui.TEXT);
            Ui.bar(g, x2 + 10, y + 36, cw3 - 20, 8, frac, frac > 0.5 ? Ui.GOOD : frac > 0.25 ? Ui.WARN : Ui.BAD);
            Ui.text(g, "Food " + p.getHungerManager().getFoodLevel() + "/20   Armor " + p.getArmor(), x2 + 10, y + 52, Ui.DIM);
        }

        // --- target card
        int x3 = x2 + cw3 + 8;
        Ui.card(g, x3, y, cw3, 74, Ui.CARD);
        place(2, x3, y, cw3, 74);
        Ui.text(g, "TARGET", x3 + 10, y + 8, Ui.DIM);
        if (ai.target != null && p != null) {
            Ui.text(g, Ui.tr().trimToWidth(ai.target.getName().getString(), cw3 - 20), x3 + 10, y + 22, acc);
            double tf = ai.sit != null ? ai.sit.tHpFrac : 1;
            Ui.bar(g, x3 + 10, y + 36, cw3 - 20, 8, tf, Ui.BAD);
            Ui.text(g, String.format(java.util.Locale.ROOT, "%.1f blocks  \u00b7  %s", ai.target.distanceTo(p), ai.sit != null ? ai.sit.tWeapon : "?"), x3 + 10, y + 52, Ui.DIM);
        } else {
            Ui.text(g, "none", x3 + 10, y + 22, Ui.DIM);
        }
        y += 82;

        // --- decision engine
        CombatStyle[] styles = CombatStyle.values();
        int dh = 30 + styles.length * 13 + 8;
        Ui.card(g, x, y, w, dh, Ui.CARD);
        place(3, x, y, w, dh);
        Ui.text(g, "DECISION ENGINE", x + 10, y + 8, Ui.DIM);
        int nameW = 62, barW = (int) (w * 0.48) - nameW - 40;
        for (int i = 0; i < styles.length; i++) {
            CombatStyle st = styles[i];
            int by = y + 24 + i * 13;
            boolean active = st == ai.style() && on;
            Double sc = ai.decision.lastScores.get(st);
            Ui.text(g, Ui.pretty(st.name()), x + 10, by, active ? acc : Ui.DIM);
            if (sc == null) {
                Ui.text(g, "n/a", x + 10 + nameW, by, 0xFF4B5563);
            } else {
                Ui.bar(g, x + 10 + nameW, by + 1, barW, 7, Math.max(0, sc) / 0.9, active ? acc : Ui.mix(Ui.CTRL, acc, 0.45f));
                Ui.text(g, String.format(java.util.Locale.ROOT, "%.2f", sc), x + 10 + nameW + barW + 6, by, active ? Ui.TEXT : Ui.DIM);
            }
        }
        int rx = x + (int) (w * 0.5), rw = w - (int) (w * 0.5) - 14;
        if (ai.sit != null && on) {
            meter(g, rx, y + 24, rw, "Threat", ai.sit.threat, Ui.WARN);
            meter(g, rx, y + 38, rw, "Risk", ai.sit.risk, Ui.BAD);
            meter(g, rx, y + 52, rw, "Their HP", ai.sit.tHpFrac, Ui.GOOD);
        }
        List<String> reason = wrap(ai.decision.lastReason.isEmpty() ? "No decision yet" : ai.decision.lastReason, rw);
        for (int i = 0; i < Math.min(2, reason.size()); i++) Ui.text(g, reason.get(i), rx, y + 70 + i * 11, Ui.DIM);
        LlmAdvisor.Advice adv = ai.llm.advice();
        if (adv != null) Ui.text(g, Ui.tr().trimToWidth("LLM: " + (adv.style == null ? "keep" : adv.style.name().toLowerCase()) + " \u2013 " + adv.note, rw), rx, y + 94, acc);
        y += dh + 8;

        // --- learning card
        var d = MemoryStore.data();
        double wr = d.total == 0 ? 0 : 100.0 * d.wins / d.total;
        Ui.card(g, x, y, w, 70, Ui.CARD);
        place(4, x, y, w, 70);
        Ui.text(g, "LEARNING", x + 10, y + 8, Ui.DIM);
        String learn = !cfg.adaptiveLearning ? "OFF (not recording)" : !cfg.strategyAdaptation ? "Recording only (adaptation off)"
                : "Active" + (ai.tracker.active() ? " \u2013 fight in progress" : "");
        Ui.text(g, learn, x + 10, y + 22, cfg.adaptiveLearning && cfg.strategyAdaptation ? Ui.GOOD : Ui.WARN);
        Ui.text(g, String.format(java.util.Locale.ROOT, "Fights %d   Wins %d   Losses %d   Opponents known %d", d.total, d.wins, d.losses, d.profiles.size()), x + 10, y + 36, Ui.TEXT);
        Ui.bar(g, x + 10, y + 52, w - 100, 8, wr / 100.0, Ui.GOOD);
        Ui.textR(g, String.format(java.util.Locale.ROOT, "%.0f%% win rate", wr), x + w - 10, y + 52, Ui.TEXT);
        y += 78;
        return y - y0;
    }

    private void meter(DrawContext g, int x, int y, int w, String label, double v, int color) {
        Ui.text(g, label, x, y, Ui.DIM);
        Ui.bar(g, x + 62, y + 1, w - 62 - 34, 7, v, color);
        Ui.textR(g, String.format(java.util.Locale.ROOT, "%.0f%%", v * 100), x + w, y, Ui.TEXT);
    }

    // ------------------------------------------------------------------ insights

    private int paintInsights(DrawContext g, int x, int y0, int w) {
        int acc = Ui.accent();
        var d = MemoryStore.data();
        int y = y0;

        // --- style performance
        CombatStyle[] styles = CombatStyle.values();
        int h1 = 30 + styles.length * 14 + 6;
        Ui.card(g, x, y, w, h1, Ui.CARD);
        place(0, x, y, w, h1);
        Ui.text(g, "STYLE PERFORMANCE  (average reward, all opponents)", x + 10, y + 8, Ui.DIM);
        int bx = x + 84, bw = Math.max(60, w - 84 - 96), mid = bx + bw / 2;
        for (int i = 0; i < styles.length; i++) {
            int by = y + 24 + i * 14;
            StrategyStat s = d.global.get(styles[i].name());
            Ui.text(g, Ui.pretty(styles[i].name()), x + 10, by, Ui.TEXT);
            g.fill(bx, by + 1, bx + bw, by + 9, Ui.TRACK);
            if (s != null && s.pulls >= 0.5) {
                double f = Math.max(-1, Math.min(1, s.meanReward / 1.5));
                int len = (int) Math.round(bw / 2.0 * Math.abs(f));
                if (f >= 0) g.fill(mid, by + 1, mid + len, by + 9, Ui.GOOD);
                else g.fill(mid - len, by + 1, mid, by + 9, Ui.BAD);
                Ui.text(g, String.format(java.util.Locale.ROOT, "%.1f fights", s.pulls), bx + bw + 8, by, Ui.DIM);
            } else {
                Ui.text(g, "no data", bx + bw + 8, by, 0xFF4B5563);
            }
            g.fill(mid, by, mid + 1, by + 10, Ui.DIM);
        }
        y += h1 + 8;

        // --- opponents
        List<OpponentProfile> top = MemoryStore.topOpponents(6);
        int h2 = 28 + Math.max(1, top.size()) * 56;
        Ui.card(g, x, y, w, h2, Ui.CARD);
        place(1, x, y, w, h2);
        Ui.text(g, "OPPONENT PROFILES", x + 10, y + 8, Ui.DIM);
        if (top.isEmpty()) Ui.text(g, "No opponents recorded yet. Fight someone with the AI enabled.", x + 10, y + 26, Ui.DIM);
        for (int i = 0; i < top.size(); i++) {
            OpponentProfile p = top.get(i);
            int py = y + 24 + i * 56;
            String best = "-";
            double bm = -9;
            for (var e : p.styles.entrySet()) if (e.getValue().pulls >= 0.5 && e.getValue().meanReward > bm) { bm = e.getValue().meanReward; best = e.getKey(); }
            Ui.text(g, p.name, x + 10, py, acc);
            Ui.textR(g, p.wins + "W / " + p.losses + "L", x + w - 10, py, p.wins >= p.losses ? Ui.GOOD : Ui.BAD);
            Ui.text(g, "Best style: " + Ui.pretty(best) + String.format(java.util.Locale.ROOT, "   adapted: heal +%.0f, aggression %+.0f, retreat +%.0f", p.healBonus, p.aggressionBias, p.retreatBias), x + 10, py + 12, Ui.TEXT);
            Ui.text(g, String.format(java.util.Locale.ROOT, "Blocks %.0f%%  \u00b7  strafes %.0f%%  \u00b7  %.1f CPS  \u00b7  heals %.0f%%", p.blockRate * 100, p.strafeRate * 100, p.cps, p.healRate * 100), x + 10, py + 24, Ui.DIM);
            String note = p.notes == null || p.notes.isEmpty() ? "" : "Coach: " + p.notes;
            if (!note.isEmpty()) Ui.text(g, Ui.tr().trimToWidth(note, w - 20), x + 10, py + 36, 0xFF9AA7B4);
        }
        y += h2 + 8;

        // --- recent fights
        List<Encounter> recent = MemoryStore.recent(8);
        int h3 = 28 + Math.max(1, recent.size()) * 12;
        Ui.card(g, x, y, w, h3, Ui.CARD);
        place(2, x, y, w, h3);
        Ui.text(g, "RECENT FIGHTS", x + 10, y + 8, Ui.DIM);
        if (recent.isEmpty()) Ui.text(g, "Nothing recorded yet.", x + 10, y + 24, Ui.DIM);
        for (int i = 0; i < recent.size(); i++) {
            Encounter e = recent.get(i);
            int col = e.outcome == Encounter.Outcome.WIN ? Ui.GOOD : e.outcome == Encounter.Outcome.LOSS ? Ui.BAD : Ui.DIM;
            String line = String.format(java.util.Locale.ROOT, "%s  vs %s  [%s]  %.0f dealt / %.0f taken", e.outcome, e.opponent, Ui.pretty(e.dominantStyle), e.dealt, e.taken)
                    + (e.mistakes.isEmpty() ? "" : "   ! " + e.mistakes.get(0));
            Ui.text(g, Ui.tr().trimToWidth(line, w - 20), x + 10, y + 24 + i * 12, col);
        }
        y += h3 + 8;
        return y - y0;
    }

    /** What the AI has learned about the current opponent, for the diagnostics export. */
    private String profileSummary() {
        var pr = ai.profile;
        if (pr == null) return "No opponent profile.";
        StringBuilder sb = new StringBuilder("Opponent ").append(pr.name).append(": ").append(pr.encounters).append(" fights, ")
                .append(pr.wins).append("W/").append(pr.losses).append("L, dealt ").append((int) pr.dmgDealt).append(" took ").append((int) pr.dmgTaken)
                .append("\nblock ").append((int) (pr.blockRate * 100)).append("%, strafe ").append((int) (pr.strafeRate * 100)).append("%, cps ")
                .append(String.format(java.util.Locale.ROOT, "%.1f", pr.cps)).append(", air ").append((int) (pr.airRate * 100)).append("%\nStyles:");
        pr.styles.forEach((k, v) -> sb.append("\n  ").append(k).append(" pulls ").append(String.format(java.util.Locale.ROOT, "%.1f reward %.2f", v.pulls, v.meanReward)));
        return sb.toString();
    }
}
