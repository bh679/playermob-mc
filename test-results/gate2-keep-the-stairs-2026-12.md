# Gate 2: mobs keep going to stairs they chose, 2026-12-28

![Old version on the left, new on the right](gate2-keep-the-stairs-2026-12.png)

**Setup.** NeoForge 1.21.1, Dungeon Train, a real moving train, seed `playermob-track-1`, a fresh world per run.
Mobs start with no blocks. Before = `main` at 0.157.0. After = 0.157.1, which has the final code.

## Stairs 14 to 24 blocks away

| | Before | After |
|---|---|---|
| Dropped the stairs after choosing them | 23 of 27 | **0 of 34** |
| Got aboard | 2 of 24 | **29 of 32** |
| Still aboard 10 seconds later | 1 | 20 |

Each wave is watched for 50 seconds of game time. An earlier pair of runs lagged badly, so its boarding counts are left out.
Its drops were 31 of 33 before and 0 of 30 after. Train timing is random.

**Rechecked after merging `main` (PR 315), as 0.158.1:** 0 of 25 dropped, 23 of 24 aboard, 18 still aboard 10 seconds later.
Unit tests on that code: 1100 pass on each version. All 8 jars build.

## Nothing else got worse

| Test | Before | After |
|---|---|---|
| Climb test from PR 313: aboard | 21 of 23 | 24 of 25 |
| Climb test from PR 313: stayed 10 seconds | 19 | 20 |
| Fall test from PR 312: aboard | 17 of 22 | 15 of 18 |
| Fall test from PR 312: stayed 10 seconds | 16 | 15 |

## Checks

| Check | Result |
|---|---|
| Unit tests on 1.20.1, 1.21.1, 1.21.11, 26.2 | pass, 1097 each (8 skipped on 1.21.11 and 26.2) |
| `chiseledBuild`, all 8 jars | pass |
| Fabric 1.21.1 and NeoForge 1.21.1, server and client: start, summon, fight | pass |
| Forge 1.20.1 server: start, summon, fight | pass |
| Forge 1.21.1 in game | not run, it needs a real install |

## Still open

- 3 of 32 far mobs did not get aboard in time.
- One mob missed at the X=432 ladder, coming from the far side. It bobs near the top. The old version did the same.
- 9 of the 29 far mobs that got aboard were not there for 10 seconds. One was removed by Dungeon Train after landing. The rest were not traced.
