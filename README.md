# NexoPvP (Fabric 1.21.11, client-side)

Build: `./gradlew build` (wrapper included). Jar: `build/libs/nexopvp-1.0.1.jar`. Test in dev: `./gradlew runClient`.

Keys: F6 opens the control panel, F7 toggles the AI (both rebindable in Controls > NexoPvP).

Data lives in `config/nexopvp/`: `config.json` (settings), `memory.json` (learning), `secrets.json` (API key only).
Data from the old `config/pvpai/` folder is copied over automatically on first launch.

AI Brain (optional LLM): set your key in the AI Brain tab or via the `NEXOPVP_API_KEY` environment variable.

Pathfinding: bounded A* (`movement/PathSearch.java`, Minecraft-free core, tested on synthetic worlds with
`src/test-notes/PathTest.java`; it needs a stub BlockPos to run outside the game, see BlockPosStub.java.txt).
Spear: jab plus hold-to-charge run-ups; reach/timings are best-effort constants at the top of SpearStrategy.
Practice: Practice tab, sparring partners only, round pauses, forced style exploration, separate stats.

Not implemented: swimming/ladder/parkour routes in pathfinding, spear Lunge enchantment handling.

## Added in this version
- **Inventory adaptation**: `Loadout` scans gear every second; style scores, aggression and retreat use what is actually carried.
- **Hit/block awareness**: waits out raised shields (non-axe), detects axe shield-breaks, predicts swing/block/heal from a per-opponent order-3 sequence model.
- **Crystal play**: blast evaluated at the target's predicted position with a lethal bonus; breaks dangerous enemy crystals near you.
- **Elytra + fireworks** (only if an elytra is already worn), **water-bucket clutch** (wind-charge fallback), **pearl planner** (simulated trajectory, safe-landing check, no throw at 5 HP or less without a totem).
- **Potions** (buffs when calm, splash harming/debuffs at range), **smart inventory** (hotbar upkeep, optional junk drop).
- **Multi-opponent**: crowd risk, weakened-target preference, retreat away from the group centre.
- **Learning**: linear Q-learning across all opponents, simulator priors ("Warm start from simulation").
- **Tools**: HUD overlay, config profiles + presets, fight CSV (`config/nexopvp/logs/fights.csv`), diagnostics export, JUnit tests (`./gradlew test`).

- **Tactics**: bow harassment at 12-40 blocks, totem-pop exploitation.

Not verified against Minecraft by the author's sandbox; simulator priors are assumptions; no anchor/bed bombs; Lunge enchant not handled.
