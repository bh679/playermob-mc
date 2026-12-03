# Gate 2: carriage path stalls (PR #289), live train measurement, 2026-12-03

**Setup.** Headless Dungeon Train server (DT `origin/main` 86f5a7bed8, Sable 2.0.6, Sable Mob
Paths 0.4.1, pinned-seed flat world, `-PperfTest`), plus a dev client that joins on its own. This
is DT's `scripts/perf` harness, adapted. Each run:
- `/dtp 1000`, then a 4-hop walk along the train.
- 4 PlayerMobs summoned at each of 5 stops (≈20 mobs, given resistance and regeneration).
- The player steps 10 blocks off the train, then **240 s are measured**.

**Logged.** Every carriage-goal search is timed (`[CarriagePath]`). Goal start, stop and leap
events log the mob's carriage index, which is the march-pace measure. The two arms ran at the same
time on one machine:
- **main** = 0.139.0, plus log-only timing and diagnostics.
- **fix** = this branch (final code: back-off keyed on progress, path reuse, far-group target
  kept), plus the same log-only diagnostics.

## Final build, with Sable Pathfinder (Sable Mob Paths turns itself off; searches go through Sable's own `createPath` hook, the frame named in the watchdog stacks)

| | main | fix |
|---|---|---|
| carriage searches / s (both goals) | 49.3 | **0.6** |
| search time, ms per second of game time | 409 | **3.8** |
| searches > 10 ms | 3,279 | 30 |
| slowest search | 111 ms | 23 ms |
| mean server tick (DT `[mspt]` avgTickMs) | 30.2 ms | **7.1 ms** |
| worst tick in a 40-tick window | 250 ms | 101 ms |
| march: carriages travelled per active mob | 10.4 (15 mobs) | 12.6 (7 mobs) |

## Final build, without Sable Pathfinder (`-PnoSablePathfinder`; Sable Mob Paths is active)

| | main | fix |
|---|---|---|
| carriage searches / s | 10.3 | **1.1** |
| search time, ms per second | 2.4 | 0.7 |
| searches > 10 ms | 2 | **0** |
| slowest search | 21 ms | 7 ms |
| mean server tick | 10.5 ms | 11.3 ms |
| march: carriages per active mob | 8.5 (11 mobs) | **14.3** (11 mobs) |

## Reading

- Main re-searches all the time: 10–49 searches a second for about 15 mobs. Nearly all come back
  PARTIAL, and `AdvanceCarriageGoal` re-searches every tick once navigation reports done. The fix
  cuts searches **9× (without Sable Pathfinder) to 80× (with it)**, and mobs march at least as fast.
- **With Sable Pathfinder every search is expensive** (median 2–7 ms, always PARTIAL). Its
  `PathNavigationRegion` mixin scans sub-levels (`runIncludingSubLevels`) on every empty-block read
  and turns off the path-type cache. PlayerMob can only cut how often it searches.
- **Target "no search over ~10 ms": met without Sable Pathfinder (max 7 ms), not with it**: 30 of
  ~160 searches went over 10 ms (max 23 ms) in 240 s, under heavy CPU contention.
- **The 1.5–6 s stalls were not reproduced.** The worst tick in all runs was 632 ms (main, with
  Sable Pathfinder). The unloaded-chunk stack (`EmptyLevelChunk` from `PathNavigationRegion`)
  never showed up. That the fix removes the stalls is inferred from the mechanism and from the
  9–80× drop in searches, not measured.
- Mobs fall off the train in both arms (main and fix: 3–8 per run). Main leaps 3 ticks into a gap
  approach and rarely lands in the next carriage (4 of 89 leaps). The fix doesn't change this;
  it's worth its own issue.
- **Active-mob counts differ between arms (15 vs 7 with Sable Pathfinder).** Totals are about 156
  carriages on main against 88 on the fix. How many mobs ever engaged the carriage goals varies run
  to run in both arms (fix arm 6–17, main 13–19 across 7 runs), and the fix doesn't touch `canUse`.
  In this run, the 4 fix-arm mobs that engaged but didn't march all stopped logging about 70 s
  before the window. That looks like falling off the train, not back-off parking: a parked mob still
  logs a goal stop every 200 ticks. The search-rate drop is partly inflated by fewer active mobs.
  Per active mob it is still about 38× (main 3.3/s, fix 0.09/s).
- **A slow first search parks a mob for 5 s.** Mobs 14 and 15 had a first search of 17–23 ms during
  setup contention, then waited 100 ticks: a first search has no prior position, so it can't count
  as progress. This is visible only under Sable Pathfinder with a loaded CPU.
- **The unloaded-chunk skip never fired** (0 SKIPPED in any run). It is covered by unit tests only.
  It checks the world-space target, and the second watchdog stack's `EmptyLevelChunk` reads may
  happen in Sable's plot frame instead, so it may not guard that stack.
- Two servers and two clients shared the CPU (and other sessions were building). Tick magnitudes
  are soft; the before/after ratios are large enough to trust.

## Dropped along the way (measured, then reverted)

- **Near-edge waypoint for the gap approach** (`TrainEnvironment.groupEdgeTarget`). The gap between
  carriage groups is about 0.4 blocks. With the far-group target, Sable Pathfinder and Sable Mob
  Paths route mobs straight across it, while stopping at our own edge left them relying on the
  leap. In that run, mobs travelled 1.5 carriages each against main's 12.1.
- **Node-budget cap** (`setMaxVisitedNodesMultiplier(0.25)`): no gain with Sable Pathfinder
  (median 7.4 ms, max 203 ms), and it seemed to cut real routes short without it.
- **Back-off keyed on `canReach()`**. With Sable Pathfinder every path is PARTIAL, even while the
  mob walks, so the back-off is keyed on progress (moved ≥1 block since the last search).
