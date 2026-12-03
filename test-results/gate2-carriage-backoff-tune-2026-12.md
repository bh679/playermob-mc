# Gate 2: carriage path back-off retune, live train A/B, 2026-12-03

**Setup.** DT `origin/main`, two headless servers with clients, run side by side (pmperf
`run-arm2.sh`, ~20 PlayerMobs summoned along the train, 240 s measured). Each server loads a local
PlayerMob jar through an uncommitted DT `build.gradle` patch.
- **A:** the 0.140.0 back-off.
- **B:** this branch.

Both jars carry the same temporary `[MoverDiag]` carriage-index sample, once a second while a
carriage goal runs. One pair with Sable Pathfinder, one without. Other sessions were running game
clients at the same time, so absolute tick times are soft.

## With Sable Pathfinder

| | A (0.140.0) | B (retune) |
|---|---|---|
| searches / s | 0.82 | 0.45 |
| search ms / s | 10.4 | 6.6 |
| search p50 / p90 / max | 5.0 / 27.7 / 90 ms | 5.5 / 38.0 / 90 ms |
| waits set to the 5 s cap | 10 of 197 | 1 of 107 |
| parked (waits ≥ 60 ticks), share of goal-active time | ≤ 12.7% | ≤ 2.2% |
| carriages per goal-active minute | 14.9 | 17.0 |
| carriages per marching mob (net, whole window) | 11.1 (10 mobs) | 8.1 (7 mobs) |
| mean tick / worst 40-tick window | 16.8 / 357 ms | 16.5 / 244 ms |

## Without Sable Pathfinder

Every search was under 3 ms, so the slow rules never fire. The only difference between the jars
here is how a mob's first search is treated, so this pair is close to an A/A control.

| | A | B |
|---|---|---|
| searches / s | 1.65 | 2.23 |
| carriages per goal-active minute | 9.8 | 7.3 |
| carriages per marching mob | 11.3 (15 mobs) | 7.9 (18 mobs) |
| parked share | ≤ 38.6% | ≤ 54.4% |

## Reading

- **The mechanism works.** With Sable Pathfinder, cap waits fell from 10 to 1, and the parked share
  fell from about 13% to about 2% of goal-active time. Searches stayed low (0.45/s, against 49/s on
  0.139.0).
- **March pace is unresolved.**
  - Per goal-active minute, B marched 14% faster with Sable Pathfinder.
  - Per marching mob over the whole window, B marched slower, both with and without it.
  - The no-Pathfinder pair is nearly an A/A control, and it differs by about 30%. That is the noise
    floor, and the with-Pathfinder differences sit inside it.
  - A had only about 13% of its active time parked to win back. A gain that size can't be shown with
    single 240 s pairs.
- **Without Sable Pathfinder, parking is high in both arms (39–54%).** That is the no-progress
  doubling for stuck mobs (group ends, blocked rooms), not the slow rule, so it's out of scope here.
- **The search-time tail grows under load.** p90 was 28–38 ms here, against 13 ms on the quieter
  0.140.0 run. So the 25 ms "slow" threshold sits inside the tail on a busy machine.
