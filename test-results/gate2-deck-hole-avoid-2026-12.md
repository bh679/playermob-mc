# Holes in the train floor: test results (v0.163.1)

Moving Dungeon Train, NeoForge 1.21.1, fresh world per run. "Before" is main v0.161.1.

| Check | Before | v0.163.1 |
|---|---|---|
| Fell into the hole after a real creeper blast | 492 falls, 216 mobs, 9 runs | 5 falls, 144 mobs, 6 runs |
| Thrown into it by the blast itself | 5 falls, 216 mobs | 7 falls, 144 mobs |
| Full-width cut hole, 4 long: got across | 21 of 90 | 30 of 30, 2 falls |
| Jumps in the jump test landed | - | 96 of 96 |
| Cut hole with floor beside it: walked round | 90 of 90 | 30 of 30 |
| Climbing out of a hole | 47 of 48 | 16 of 16 |
| Stepped off the side, back aboard at the end | 75 of 96 | 18 of 24 |
| Boarded together, off again within 2 s | 1 of 93 landings | 2 of 37 landings |
| Still aboard 5 s after a gap crossing | 243 of 243 | 172 of 172 |

"Thrown" is a fall within about 2 s of the blast. At least 3 of the 5 later falls were mobs bowing beside the open hole.

## Bridging with real blocks

One mob, movement 0, building 5, full-width hole 4 long. Two runs, same result in both.

| Mob and room | What it did | Seconds |
|---|---|---|
| 6 cobblestone | used 4, 2 left | 3 |
| 2 logs | made planks from one | 5 |
| 1 plank, log and stone near | took the log first | 9 |
| 2 cobblestone and a pickaxe, more near | took more cobblestone | 11 |
| Plank walls | took 4 wall blocks at head height | 11 |
| Nothing in the room | took wood from the end wall | 11 |
| Stone walls, no pickaxe | left the stone, took wood | 11 |
| Nothing in the carriage, logs in the one behind | went back, returned, crossed | 67 |
| Backpack full of other things | stayed at the edge | - |
| `mobGriefing` off | broke and built nothing, stayed at the edge | - |
| 6 mobs, plank walls | all crossed, no falls | 17 to 31 |

No floor or low wall block was missing afterwards in any case.

## Build and loaders

- 1197 unit tests on each of 4 versions: 0 failed, 8 skipped on 1.21.11 and on 26.2. `chiseledBuild` passes for all 8 jars.
- Start, summon, fight, no errors: NeoForge 1.21.1, Fabric 1.21.1 and Fabric 26.2 with a client; Forge 1.20.1 server.

Not covered:
- Forge 1.21.1 in game (needs a real install), Fabric 1.21.11 and NeoForge 26.2 in game. Their jars build.
- Coverage % was not measured (no coverage tool in this build).

Known limits:
- A mob that goes back into a portal carriage stops looking for blocks while it is in the portal room.

Older problems seen on both versions, not changed here:
- Crowds jam at some carriage doors, with or without a hole.
- Mobs that board onto the ledge outside the wall can step off it again.
- A blast crater in the track bed can trap a mob.
