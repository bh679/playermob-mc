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
- `chiseledBuild` passes for all 8 jars. 1119 unit tests on each of 4 versions: 0 failed, 8 skipped on 1.21.11 and on 26.2.
- Seen on screen on NeoForge and Fabric clients. Clip: tower, before and after.

Not covered:
- Bunker building on a moving train.
- Forge: TNT and bunkers in game, and a natural spawn (no mixin changed).
- Fabric 26.2: mobs never tower up to a high target. Main v0.160.0 does the same.
