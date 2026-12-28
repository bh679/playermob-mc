# Gate 2: mobs climb out of holes in the train floor, 2026-12-28

![Before: mobs stay down in the hole. After: they are back on the deck](gate2-deck-hole-escape-2026-12.png)

**Cause.** A Badlands Creeper blows up in the carriage and breaks about 44 floor blocks. Mobs fall onto the
track, two blocks below the deck. Recovery could not get them out, and the train dragged them along.

**Fix.** The mob jumps, puts a block under itself and leaps to the deck. Its building speed sets how long it waits
before each try and how late the block goes down. Too late is a miss: it lands on the track and tries again.

**Setup.** NeoForge 1.21.1, Dungeon Train, a real moving train, seed 8675309031337, X 12000, a fresh world per
run. "After" is 0.159.1, which has `main` 0.159.0 merged in. "Before" is 0.157.0.

## By building speed, the same cut hole (4 runs, up to 4 mobs at a time)

| Building speed | Got out | Average time | Middle time | Slowest | Tries that missed |
|---|---|---|---|---|---|
| 0 (slow) | 40 of 40 | 3.9 s | 2.2 s | 12.1 s | 38 of 78 |
| 5 (average) | 28 of 28 | 2.2 s | 2.2 s | 7.1 s | 13 of 41 |
| 10 (fast) | 36 of 36 | 2.2 s | 1.4 s | 6.2 s | 15 of 51 |

Before, 0 of 24 got out within 20 s.

Over all four runs the block was too late on 54%, 35% and 14% of tries. The plan said 56%, 33% and 18%. The other
misses are blocks that could not be placed, most likely because another mob was in the way.

## After a real blast (12 mobs watched for 50 seconds, twice a run)

| | Before (3 runs) | After (4 runs) |
|---|---|---|
| Mobs that fell in | 53 | 56 |
| Longest stay in the hole | 50 s | 14.6 s |
| Time mobs spent in the hole, per batch | 31 to 56% | 4 to 13% |

| Building speed | Mobs that fell in | Middle of their longest stays | Longest |
|---|---|---|---|
| 0 (slow) | 14 | 5.2 s | 14.6 s |
| 5 (average) | 19 | 3.6 s | 10.3 s |
| 10 (fast) | 23 | 1.2 s | 4.2 s |

A stay is only over once the mob is up for two samples (about 1.2 s), so a hop does not count as out.

## Mobs that fall beside the train

| Aboard at the end | `main` 0.159.0 | After |
|---|---|---|
| Both at the same time, then swapped | 61 of 73 | 62 of 77 |
| All runs on these versions | 117 of 137 (85%) | 143 of 179 (80%) |

The "all runs" row includes one run of mine (31 of 42) on a very busy computer, where the server froze for up to 20 s.
The gap is within normal run-to-run variation. In the five larger falls runs I traced, no mob that failed to land
aboard had used the hole code.

## Landing together (what PR 315 fixed)

Six mobs step off the same side together. My own version of that test, as the original was not kept.

| | `main` 0.159.0 | After |
|---|---|---|
| Fell off again within 2 s of landing | 2 of 39 | 2 of 60 |

The falls I traced were mobs that landed on top of the side railing. `main` does this too.

## Checks on 0.159.1

| Check | Result |
|---|---|
| Unit tests on 1.20.1, 1.21.1, 1.21.11, 26.2 | pass, 1110 each (8 skipped on 1.21.11 and 26.2) |
| `chiseledBuild`, all 8 jars | pass |
| Fabric 1.21.1 server and client: start, summon, fight | pass |
| NeoForge 1.21.1 server and client | pass, all the train runs above |
| Forge 1.20.1 server: start, summon, fight | pass |
| Forge 1.21.1 in game | not run, it needs a real install |
| Line coverage | not measured |

The new behaviour itself only runs on NeoForge, the only loader Dungeon Train supports.

## Still open

- **Mobs do not see the hole.** Many climb out and walk straight back in while exploring, up to 14 times in 50 seconds.
  The plan left steering round holes for later.
- The first two runs, on 0.158.2, missed the hole with the creeper, so they give no blast numbers. They are left out here.
