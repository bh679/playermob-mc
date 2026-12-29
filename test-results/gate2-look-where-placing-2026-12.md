# Look where placing: test results (v0.160.1)

Each placement logs the angle between the head and the spot (`/playermob debug spawnlog on`). Goal: within 10°. "Old" is main v0.160.0 with only that log line added.

| Check | Old | New |
|---|---|---|
| Flat world, Fabric 1.21.1, every kind: over 10° off | 179 of 195 | 0 of 191 (worst 3.2°) |
| Moving train, NeoForge 1.21.1: over 10° off | 109 of 109 | 0 of 115 (worst 8.8°) |
| Fallen mobs back aboard, run 1 | 8 of 20 | 11 of 20 |
| Fallen mobs back aboard, run 2 | 11 of 16 | 11 of 16 |
| Out of floor holes | 12 of 12 | 12 of 12 |
| Stepping off the side, back aboard | 3 of 4 | 3 of 4 |
| TNT placed / lit, 10 bombers, 1000 ticks | 35 / 35 | 37 / 35 |
| Fires in the path put out | 21 of 24 | 21 of 24 |

- Fabric 1.20.1, 1.21.11 and 26.2: all logged placements within 2.2°. Forge 1.21.1 production jar loads, registers `playermob.mixins.json`, mobs summon and build: within 1°.
- `chiseledBuild` passes for all 8 jars. 1126 unit tests on each of 4 versions: 0 failed, 8 skipped on 1.21.11 and on 26.2.
- Seen on screen on NeoForge and Fabric clients. Clip: tower, before and after.
- Fabric 26.2 towers: 8 of 8 placements within 1.1°. An earlier run placed nothing because its target was invulnerable, which mobs on 26.2 ignore.

## After merging in bank digging (v0.161.1, main is v0.161.0)

Moving train, NeoForge 1.21.1, both versions side by side.

| Check | Main | New |
|---|---|---|
| Past a bank (dirt 2, stone 2, stone 3 high) | 24 of 24 | 24 of 24 |
| Fallen mobs back aboard | 15 of 16 | 14 of 16 |
| Placements over 10° off | not measured | 0 of 171 (worst 6.0°) |

A first fall run at two very deep sites got 4 of 12 (new) and 0 of 8 (main) aboard. Mobs without blocks can't climb out there on either version.

Not covered:
- Bunker building on a moving train.
- Forge: TNT and bunkers in game, and a natural spawn (no mixin changed).
