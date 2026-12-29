# Test report: mobs dig through a bank to get back on the train

Behind tall banks (two-block dirt or stone, four-block dirt), 28 of 28 mobs got aboard. Without the fix, 3 of 28 did.

Still stuck, by design: a tall bank when `mobGriefing` is off, and a stone bank four or more blocks high without a
pickaxe (the last one is not tested).

## What changed
- A mob facing a bank digs the next block in its way, at normal speed and with normal tools.
- Before it jumps, it clears the last blocks beside the train.
- If it can't dig, it builds up and goes over banks up to three blocks high.
- A one-block bank is still hopped, not dug. Track and train blocks are never dug.
- Files: `BankDig.java` (new, the rules), `BankDigTest.java` (new), `TrainRecoveryGoal.java`.

## On a real moving train
Final code (v0.160.1) and `main` (v0.160.0), NeoForge 1.21.1.

| Beside the train | `main` | With the fix |
|---|---|---|
| Dirt, two blocks high | 2 of 12 | **12 of 12** |
| Dirt, four blocks high | 0 of 8 | **8 of 8** |
| Stone, two blocks high | 1 of 8 | **8 of 8** |
| Dirt, one block high | 4 of 8 | 8 of 8 |
| Open ground | 12 of 12 | 11 of 12 |
| Dirt, four blocks high, `mobGriefing` off | 0 of 8 | 0 of 8 |

| Other checks | `main` | With the fix |
|---|---|---|
| Fell off within 2 seconds of landing | 0 of 103 | 0 of 136 |
| Fallen mobs back aboard | 22 of 24 | 17 of 18 |
| Ladders and stairs | 30 of 32 | 33 of 34 |

How far to trust these:
- The two-block dirt, open ground and most ladder rows ran side by side on a calm computer.
- The other rows ran at different times on a busy computer, and `main`'s server froze for up to 30 seconds. The bank gaps are too big for that to explain.
- **Open ground:** an earlier run with a 40-second limit got only 2 of 8 aboard with the fix. The mobs I traced were waiting beside solid carriage wall, and none had dug. With 75 seconds, both versions do well.
- **Left out:** rounds where the server froze, or where the mobs never registered as fallen and so never tried.

## Every loader

| Check | Result |
|---|---|
| All 8 jars | built |
| Unit tests | 1,117 on each of 4 versions, 0 failed (8 skipped on 1.21.11 and on 26.2) |
| Line coverage | not measured; this project has no coverage tool set up |
| Fabric and NeoForge 1.21.1, with a client | pass: summon, fight, no errors |
| Real Forge 1.21.1 server | pass: mixins load, fight, natural spawning works |

## Not tested
- Digging in the game on 1.20.1, 1.21.11 and 26.2. Dungeon Train runs only on NeoForge 1.21.1; those versions have builds and unit tests only.
- Sand or gravel banks, and digging stone with a pickaxe.

Clips are kept outside the project.
