# Holes in the train floor: test results (v0.164.1)

Moving Dungeon Train, NeoForge 1.21.1, fresh world per run. "Before" is main v0.161.1. "Now" is v0.163.1 (8 runs), plus 2 runs of v0.164.1, which only adds the merge of main v0.164.0. Rows for jumps, climbing out, stepping off and boarding together are v0.163.1 only. v0.164.2 is the same code as v0.164.1.

| Check | Before | Now |
|---|---|---|
| Fell into the hole after a real creeper blast | 492 falls, 216 mobs, 9 runs | 6 falls, 192 mobs, 8 runs |
| Thrown into it by the blast itself | 5 falls, 216 mobs | 8 falls, 192 mobs |
| Full-width cut hole, 4 long: got across | 21 of 90 | 45 of 45, 2 falls |
| Jumps in the jump test landed | - | 96 of 96 |
| Cut hole with floor beside it: walked round | 90 of 90 | 45 of 45 |
| Climbing out of a hole | 47 of 48 | 16 of 16 |
| Stepped off the side, back aboard at the end | 75 of 96 | 18 of 24 |
| Boarded together, off again within 2 s | 1 of 93 landings | 2 of 37 landings |
| Still aboard 5 s after a gap crossing | 243 of 243 | 247 of 247 |

"Thrown" is a fall within about 2 s of the blast. At least 3 of the 6 later falls were mobs bowing beside the open hole.

## After merging #328 (v0.165.1)

One run of each check: full-width hole 15 of 15 across with no falls, walked round 15 of 15, climbed out 8 of 8, blast 2 falls from 24 mobs (both climbed out), fell beside the train and back aboard 13 of 16.

Landing together, main v0.165.0 and v0.165.1 side by side, 144 mobs each: slipped off within 2 s 10 of 139 landings on main, 14 of 138 with this change. The difference is within chance. Both are higher than on v0.161.1 (1 of 93).

## Bridging with real blocks

One mob, movement 0, building 5, full-width hole 4 long. Three runs, same result in all.

| Mob and room | What it did | Seconds |
|---|---|---|
| 6 cobblestone | used 4, 2 left | 3 |
| 2 logs | made planks from one | 5 |
| 1 plank, log and stone near | took the log first | 9 |
| 2 cobblestone and a pickaxe, more near | took wood from the end wall first, as wood ranks above more of the same | 11 |
| Plank walls | took wood from the end wall first | 11 |
| Nothing in the room | took wood from the end wall | 11 |
| Stone walls, no pickaxe | left the stone, took wood | 11 |
| Nothing in the carriage, logs in the one behind | went back, returned, crossed | 67 to 70 |
| Backpack full of other things | stayed at the edge | - |
| `mobGriefing` off | broke and built nothing, stayed at the edge | - |
| 6 mobs, plank walls | took 8 wall blocks at head height; all crossed, no falls | 17 to 31 |

No floor or low side wall block was missing afterwards in any case. One earlier run (v0.162.4) took more cobblestone, and plank walls at head height, in the rooms with cobblestone near and with plank walls.

## Server load

CPU samples of the server while 24 mobs meet a blast, main v0.163.0 and v0.163.1 at the same time. Lower is lighter. The Mac was busy with other games, so single numbers vary a lot.

| Pair | main | v0.163.1 | Of which PlayerMob code: main | v0.163.1 |
|---|---|---|---|---|
| 1 (Mac overloaded) | 558 | 975 | 115 | 364 |
| 2 | 657 | 615 | 277 | 243 |
| 3 | 853 | 714 | 414 | 285 |
| 4 | 830 | 878 | 291 | 327 |

The new hole and block code took at most 29 of 878 samples.

## Build and loaders

- 1200 unit tests (v0.164.1) on each of 4 versions: 0 failed, 8 skipped on 1.21.11 and on 26.2. `chiseledBuild` passes for all 8 jars.
- Start, summon, fight, no errors (v0.163.1): NeoForge 1.21.1, Fabric 1.21.1 and Fabric 26.2 with a client; Forge 1.20.1 server.

Not covered:
- Forge 1.21.1 in game (needs a real install), Fabric 1.21.11 and NeoForge 26.2 in game. Their jars build.
- Coverage % was not measured (no coverage tool in this build).

Known limits:
- A mob that goes back into a portal carriage stops looking for blocks while it is in the portal room.

Older problems seen on both versions, not changed here:
- Crowds jam at some carriage doors, with or without a hole.
- Mobs that board onto the ledge outside the wall can step off it again.
- A blast crater in the track bed can trap a mob.
