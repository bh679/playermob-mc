# Gate 2: mobs keep off ground that hurts them, 2026-12-30

**Setup.** Dungeon Train c6f463b (NeoForge 1.21.1, Sable) on a headless server driven over RCON, with a muted
client filming. One mob at a time is summoned 4 blocks before a hazard and a sword is dropped 4 blocks past it,
in a lane 7 wide. "Before" is PlayerMob 0.162.0 (main). "After" is this branch. 10 mobs per row unless stated.
Train rows ran on the moving train (2 blocks a second) on 0.162.2; plain ground rows ran in a walled lane away
from the train on 0.162.3. The two differ only in how often the route costs are set again.

![Top: a magma strip across the whole carriage. Bottom: a mob summoned on magma.](gate2-avoid-hurtful-blocks-2026-12.png)

## On the moving train

| Set-up | Before: hurt | Before: health lost | Before: got the sword | After: hurt | After: health lost | After: got the sword |
|---|---|---|---|---|---|---|
| Magma strip, safe lane beside it | 0 | 0 | 10 | 0 | 0 | 10 |
| Magma strip, whole width, 2 deep | 0 | 0 | 0 (stood at the edge) | 10 | 10 | 10 (0.44 s on it each) |
| Summoned on a 3x3 magma patch | 10 | 30 | n/a (1.4 s on it each) | 10 | 10 | n/a (0.5 s on it each) |
| Wither roses, safe lane beside them | 10 | 20 | 10 | 0 | 0 | 10 |
| Campfires, safe lane beside them | 0 | 0 | 10 | 0 | 0 | 10 |
| Campfires, whole width | 0 | 0 | 0 (stood at the edge) | 10 | 10 | 10 |
| Magma strip with a lane, mob has fire resistance | 0 | 0 | 10 (went round) | 0 | 0 | 10 (walked straight over) |

Re-check on the final jar (0.162.3), 3 mobs each: whole-width magma 3 crossed, 1 health each; summoned on magma
1 health each; wither roses 0 hurt; whole-width campfires 3 crossed, 1 health each.

## On plain ground

| Set-up | Before: hurt | Before: health lost | Before: got the sword | After: hurt | After: health lost | After: got the sword |
|---|---|---|---|---|---|---|
| Magma strip, safe lane beside it | 0 | 0 | 10 | 0 | 0 | 10 |
| Magma strip, whole width, 2 deep | 0 | 0 | 0 | 10 | 10 | 10 |
| Summoned on a 3x3 magma patch | 10 | 70 (3.2 s on it each) | n/a | 10 | 10 (0.4 s on it each) | n/a |
| Wither roses, safe lane beside them | 10 | 20 | 10 | 0 | 0 | 10 |
| Campfires, safe lane beside them | 0 | 0 | 10 | 0 | 0 | 10 |
| Campfires, whole width | 0 | 0 | 0 | 10 | 10 | 10 |
| Magma strip with a lane, mob has fire resistance | 0 | 0 | 10 (went round) | 0 | 0 | 10 (walked straight over) |

Server tick time stayed between 7 and 15 ms in every run, before and after.

## What the numbers say

- With a safe way round, no mob is hurt. Wither roses used to hurt every mob; now none.
- With no way round, mobs cross once, in a straight line, sprinting. A 2-deep magma strip costs 1 health.
- A mob left on magma steps off in about half a second, down from 1.4 s on the train and 3.2 s on the ground.
- Fire resistance: the mob stops detouring.

## Limits

- "Before" mobs never crossed fire or magma because Dungeon Train makes fire a wall for these mobs
  (`compat/PlayerMobFirePathing`, DT #3623). This change sets the costs again every second, so that rule no
  longer sticks. Dungeon Train should delete it when it moves to this PlayerMob.
- Plain ground was tested inside the Dungeon Train server, not in a PlayerMob-only client.
- Crossing a strip still costs a little health. Sprint only, no jumping.
- A very wide hazard on open ground may be given up on before a crossing is found. Not tested.
- Cactus stays a wall. Berry bushes, powder snow and Frost Walker were covered by unit tests only.
- Only NeoForge 1.21.1 was played. The other 7 jars were built, not run.
- Eating or drinking interrupted by the step-off was not checked by hand.

## Builds and unit tests

- `./gradlew chiseledBuild :1.21.1:test` on 0.162.3: passed, 8 jars (Fabric 1.20.1, 1.21.1, 1.21.11, 26.2;
  Forge 1.20.1; NeoForge 1.21.1, 1.21.11, 26.2).
- `HurtfulGroundTest`: 15 tests, all pass.

## Clips

Side by side, before on the left. In `~/Projects/Screenshots/PlayerMob/avoid-hurtful-blocks/`:
`train-01-round` to `train-07-fireres`, and `ground-01-round` to `ground-07-fireres` (all `.mp4`).
