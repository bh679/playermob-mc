# Gate 2: fallen mobs climb ladders and stairs, 2026-12-28

![A mob on the stairs, at the top of them, on the ladder, and at the top of it](gate2-climb-back-to-train-2026-12.png)

**Setup.** NeoForge 1.21.1, Dungeon Train, a real moving train, seed `playermob-track-1`, a fresh world per run.
Mobs start with no blocks, put on the ground beside a raised track. Each place is watched for 70 seconds.

## Mobs that got back on the train

| Where | Before, 0.155.0 | After, 0.155.2 | After, 0.155.3 |
|---|---|---|---|
| Built ladder, 13 high | 0 of 4 | 4 of 4 | 4 of 4 |
| Built stairs, 13 high | 0 of 4 | 4 of 4 | 4 of 4 |
| Dungeon Train's ladder, X=432 | 0 of 3 | 3 of 3 | 3 of 3 |
| Same ladder, from the far side | 1 of 3 | 3 of 3 | 3 of 3 |
| Dungeon Train's stairs, X=8246 | 0 of 2 | 2 of 2 | 2 of 2 |
| Same stairs, from the far side | 0 of 3 | 1 of 1 | 1 of 1 |
| Dungeon Train's stairs, X=8344 | 0 of 3 | 3 of 3 | 3 of 3 |
| Dungeon Train's stairs, X=8436 | 1 of 3 | 3 of 3 | 3 of 3 |
| Dungeon Train's stairs, X=144 | 0 of 3 | 0 of 3 | not run |
| **Total** | **2 of 27** | **23 of 26** | **23 of 23** |
| Still aboard 10 seconds later | 2 | 21 | 20 |

0.155.3 is the final code (0.155.4 only adds this report). It differs from 0.155.2 by one safety check.

## Nothing else got worse

| Fall test from PR 312 (X=3000, 5000, 8000) | Before, 0.155.0 | After, 0.155.2 |
|---|---|---|
| Got aboard | 19 of 23 | 19 of 23 |
| Stayed 10 seconds | 14 | 14 |

Server tick time in the climb test: 7.4 to 11.6 ms before, 7.1 to 10.5 ms after.

## Checks

| Check | Result |
|---|---|
| Unit tests on 1.20.1, 1.21.1, 1.21.11, 26.2 | pass, 1087 each (8 skipped on 1.21.11 and 26.2) |
| `chiseledBuild`, all 8 jars | pass |
| Fabric 1.21.1 and NeoForge 1.21.1, server and client: start, summon, fight (0.155.2) | pass |
| Forge 1.20.1 server: start, summon, fight (0.155.2) | pass |
| Forge 1.21.1 in game | not run, it needs a real install |

## Still open

- X=144 fails. A tree has grown through the stairs, under a bridge arch.
- Dungeon Train's own ladder ends 3 blocks short of the train. Mobs build the last few blocks from planks they are given.
- A corner in Dungeon Train's stairs at X=8246 is too low to pass. Mobs stop there and build.
- Dungeon Train removes some mobs that sink into the floor just after landing: 4 of 23 on 0.155.3. The old version does this too (2 in its fall test).
