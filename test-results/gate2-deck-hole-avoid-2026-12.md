# Holes in the train floor: test results (v0.162.1)

Moving Dungeon Train, NeoForge 1.21.1, fresh world per run. Old (main v0.161.1) and new ran at the same time; sides were swapped between runs.

| Check | Old | New |
|---|---|---|
| Falls into the hole after a real creeper blast, 24 mobs x 50 s a run | 347 in 6 runs | 2 in 5 runs |
| Full-width cut hole, 4 long: got across | 21 of 90 | 105 of 105, no falls |
| 4-block jumps landed (crowds, blasts, cut holes) | - | 122 of 122 |
| Cut hole with floor beside it: walked round | 90 of 90 | 105 of 105 |
| Climbing out of a hole | 47 of 48 | 55 of 56 |
| Stepped off the side, back aboard at the end | 75 of 96 | 84 of 112 |
| Boarded together, off again within 2 s | 1 of 93 landings | 4 of 123 landings |
| Aboard 5 s after a gap crossing | 313 of 315 | 305 of 309 |
| Server work during a blast (CPU samples) | 549, 545 | 576, 551 |

- The blast and jump rows for the new version are v0.161.6 and v0.162.1. Other rows also include v0.161.3, before the last fixes. The server work row is v0.161.4.
- Cut-hole seconds, one mob: skill 10 jumps in 2.4; skill 5 bridges in 4.4; skill 0 bridges in about 7.
- Cause: 177 of 204 earlier falls followed a route that treated the rails under the hole as floor. No such route was logged on the new version.
- Mobs that were dropped over a slot when summoned are not counted, on either version.
- `chiseledBuild` passes for all 8 jars. 1159 unit tests on each of 4 versions: 0 failed, 8 skipped on 1.21.11 and on 26.2.
- Start, summon, fight: NeoForge 1.21.1, Fabric 1.21.1 and Fabric 26.2 with a client; Forge 1.20.1 server.

Not covered:
- Forge 1.21.1 in game (needs a real install). Its jar builds.
- Coverage % was not measured (no coverage tool in this build).

Older problems seen on both versions, not changed here:
- Crowds jam at some carriage doors, with or without a hole.
- Mobs that board onto the ledge outside the wall can step off it again.
- A blast crater in the track bed can trap a mob.
