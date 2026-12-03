# Gate 2 — carriage path stalls (PR #289), live train measurement, 2026-12-03

Headless Dungeon Train server (DT `origin/main` 86f5a7bed8, Sable 2.0.6, pinned-seed flat
world, `-PperfTest`), with a dev client that joins on its own (DT's `scripts/perf` harness,
adapted). On each run: `/dtp 1000`, a 4-hop walk along the train, 4 PlayerMobs summoned at each of
5 stops (20 mobs, given resistance and regeneration so they stay alive), then the player steps
10 blocks off the train and **240 s are measured**. Every carriage-goal search is timed
(`[CarriagePath]`, `-Dplayermob.carriagePathTiming=true`). Arms ran in pairs at the same time,
on one machine.

- **A (before)** = main 0.139.0, plus a log-only timing probe around both `issueMove` calls.
- **B (after)** = this branch (0.139.2).

## With Sable Pathfinder (Sable Mob Paths turns itself off; searches go through Sable's own `createPath` hook, the frame named in the watchdog stacks)

| | A before | B after |
|---|---|---|
| advance searches / s | 24.0 | **1.0** |
| advance search time, ms per second | 252 | **7.6** |
| cross-gap searches / s | 1.4 | 0.3 |
| searches > 10 ms (advance + cross-gap) | 3,065 | 73 |
| longest single search | 332 ms | 75 ms |
| mean server tick (DT `[mspt]` avgTickMs) | 22.2 ms | **8.7 ms** |
| worst tick in a 40-tick window (tickMaxMs) | 632 ms | 249 ms |

## Without Sable Pathfinder (`-PnoSablePathfinder`; Sable Mob Paths is active)

| | A before | B after |
|---|---|---|
| advance searches / s | 24.3 | **0.5** |
| search time, ms per second (both goals) | 4.8 | 0.4 |
| searches > 10 ms | 1 | 1 |
| longest single search | 15 ms | 29 ms (one outlier) |
| mean server tick | 7.3 ms | 7.4 ms |

## Reading

- Old main re-searched about 24 times a second across 13–15 mobs. The every-tick retry after a failed or partial path is
  confirmed live: 5,910 of 5,957 advance searches were PARTIAL.
- **With Sable Pathfinder, every search is expensive** (median ~7 ms, all PARTIAL, even for 1-node
  paths). Its `PathNavigationRegion` mixin scans sub-levels (`runIncludingSubLevels`) on every
  empty-block read and turns off the path-type cache. That per-search cost belongs to Sable Pathfinder.
  PlayerMob controls how *often* it searches, and that dropped ~24× (search time ~33×, mean tick 22→9 ms).
- Without Sable Pathfinder, searches were already cheap, because Sable Mob Paths rate-limits them. The fix still
  cuts their number ~40×.
- **Criterion "no search over ~10 ms": not met with Sable Pathfinder** (73 over 10 ms in 240 s, max
  75 ms). They come from a few mobs boxed in where they can't reach the next room. Each re-asks once per
  5 s (the back-off cap) and pays Sable Pathfinder's cost each time.
- A tried lever, **capping the node budget** (`setMaxVisitedNodesMultiplier(0.25)`), made no
  difference with Sable Pathfinder (median 7.4 ms, max 203 ms) and seemed to cut real routes short
  without it (complete paths 43% vs 74%). It was reverted and is not in the PR.
- **The 1.5–6 s stalls were not reproduced.** The worst tick in these runs was 632 ms (old main, with
  Sable Pathfinder), and the unloaded-chunk stack (`EmptyLevelChunk` from `PathNavigationRegion`) did
  not show up. That the fix removes them is inferred from the mechanism (re-searching every tick,
  gap targets landing in empty plot space) and from the ~24× drop in searches, not measured.
- Two servers and two clients shared the CPU (and other sessions were building), so tick
  magnitudes are soft; the before/after ratios are large enough to trust.

Not checked: watching the mobs in-game (walking room to room, leaping the gap). The logs show
cross-gap approaches reaching the edge (69/74 COMPLETE without Pathfinder), not the leap itself.
