# Test report: mobs landing together no longer push each other off

Before is `main` 0.157.0, after is 0.157.1. Both ran at the same time on a real moving Dungeon Train (NeoForge 1.21.1),
with a fresh world for each run.

## Landing together

| | Before | After |
|---|---|---|
| Landed together at a group's back end | 37 | 42 |
| Fell within 2 seconds | **21** | **0** |
| All landings, fell within 2 seconds | 21 of 49 | 0 of 56 |
| "Discarded" log lines | 10 | 0 |

## Falling off and getting back

Two runs, with the versions swapping servers.

| | Before | After |
|---|---|---|
| Got back aboard | 29 of 42 | 34 of 42 |
| Stayed 10 seconds | 29 | 33 |
| Fell again after landing | 0 of 29 | 0 of 34 |

## Climbing ladders and stairs

An older pair (before is 0.155.90, after is 0.156.2) got 22 of 23 and 20 of 23 aboard. Two of the three "after" misses
never climbed the ladder; one jumped short. A rerun on the newest code is not in yet.

## Every loader

| Check | Result |
|---|---|
| All 8 jars build | pass |
| Unit tests | 1,098 on each version, 0 failed (8 skipped on 1.21.11 and on 26.2) |
| Fabric and NeoForge 1.21.1, with a client | pass: summon, fight, two mobs in one spot push apart |
| Real Forge 1.21.1 server | pass: the same |

Clips are kept outside the project.
