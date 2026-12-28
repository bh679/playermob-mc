# Gate 2: mobs climb out of holes in the train floor, 2026-12-28

![Before: mobs stay down in the hole. After: they are back on the deck](gate2-deck-hole-escape-2026-12.png)

**Cause.** A Badlands Creeper blows up in the carriage and breaks about 44 floor blocks. Mobs fall onto the
track, two blocks below the deck. Recovery could not get them out, and the train dragged them along.

**Setup.** NeoForge 1.21.1, Dungeon Train, a real moving train, seed 8675309031337, X 12000, a fresh world per
run. A creeper is set off, then 12 mobs are watched for 50 seconds, twice a run.

## After a real blast

| | Before, 0.157.0 (3 runs) | After, 0.157.9 (4 runs) |
|---|---|---|
| Mobs that fell in | 53 | 72 |
| Longest stay in the hole | 50 s | 11.1 s |
| Time mobs spent in the hole, per batch | 31 to 56% | 4 to 13% |
| Times one mob fell in | 1, it stayed there | up to 14 |

A stay is only over once the mob is up for two samples (about 1.2 s), so a hop does not count as out.
A fourth "before" run had no mobs in a hole, so it is left out.

## The same hole every time (4 by 5 blocks, 4 mobs, 3 rounds a run)

| | Before, 0.157.0 | After, 0.157.9 |
|---|---|---|
| Got out within 20 s | 0 of 24 | 48 of 48 |

Four mobs on exactly the same spot, on 0.157.8: 48 of 48 got out, longest 4.8 s.

## Mobs that fall beside the train

| | Before, 0.157.0 | After, 0.157.9 |
|---|---|---|
| Aboard at the end | 25 of 28 | 80 of 88 |

Two runs of earlier builds did badly (0 of 5 and 2 of 9) while the server was lagging. A repeat of the second
on a quiet machine gave 19 of 21.

## Checks on 0.157.9

| Check | Result |
|---|---|
| Unit tests on 1.20.1, 1.21.1, 1.21.11, 26.2 | pass, 1104 each (8 skipped on 1.21.11 and 26.2) |
| `chiseledBuild`, all 8 jars | pass |
| Fabric 1.21.1 server and client: start, summon, fight | pass |
| Forge 1.20.1 server: start, summon, fight | pass |
| Forge 1.21.1 in game | not run, it needs a real install |
| Line coverage | not measured |

The new behaviour itself only runs on NeoForge, the only loader Dungeon Train supports.

## Still open

- **Mobs do not see the hole.** Many climb out and walk straight back in while exploring. The plan left
  steering round holes for later.
- 0.157.9 also frees mobs wedged on a corner of leftover floor. That was seen once on 0.157.8. My test did not
  recreate it (0.157.8 got out 8 of 8 too), so that part rests on the four blast runs having no such jam.
