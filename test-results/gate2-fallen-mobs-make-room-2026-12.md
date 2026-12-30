# Gate 2: mobs that fall off the train together climb back aboard (2026-12-30)

## Why they were late

72 mobs traced on main (0.162.4 plus logging). 36 were not back aboard within 28 seconds.

| Cause | Mobs | Real fault |
|---|---|---|
| Stood level with the deck, one block short of the tower's height, and waited for ever | 12 | Yes |
| Could not place a block: one of those waiters stood in the cell | 7 | Yes |
| Hopped back and forth beside its own step | 3 | Yes |
| Fell into a lava pit under the track | 2 | Yes, rare, not fixed here |
| Server froze 18 to 30 seconds in mid-leap (first round only) | 9 | No, test fault |
| Test put it inside a tunnel wall | 3 | No, test fault |

Later runs showed three more real faults, all fixed: a sliver of the body under an overhang behind the
column stopped every jump; a carpet or mushroom in the feet's cell can't be built over; a trapdoor over a
half-built tower. Many "lost" mobs were slow, not lost: stuck for 30 seconds, then aboard at the second try.

## Results: Dungeon Train, NeoForge 1.21.1, moving train, old and new side by side, sides swapped

| Test | Main | This branch |
|---|---|---|
| Original together test, aboard within 28 s | 11/24, 14/24 | 24/24, 24/24 |
| Improved together test, aboard within 28 s | 44/72, 50/72 | 71/72, 72/72 |
| Improved together test, ever aboard | 51/72, 56/72 | 72/72, 72/72 |
| Out of a floor hole | 24/24, 24/24 | 24/24, 24/24 |
| Left the train while crossing carriages | 4/48, 4/47 | 3/48, 2/47 |
| Single falls, aboard at end of 40 s | 22/24, 22/24 | 22/24, 21/24 |

Improved test: a warm-up round first, starting spots half of them clear of tunnel walls, server tick time
logged each round (all under 25 ms). The first improved run used the same code with extra logging, on the
main of that morning (0.162.4); every other row is 0.164.0 against 0.164.2. One comparison was thrown
away: the Mac was overloaded and the server ran at 86 ms a tick.

Some mobs that got aboard later walked into holes in the train's floor. That happens on both versions and
is handled on `dev/deck-hole-avoid`.

## Build and tests

- `./gradlew chiseledBuild`: all 8 jars. Ten compiler warnings, none from this change.
- Unit tests: 1167 on each of 1.20.1, 1.21.1, 1.21.11 and 26.2; 0 failed (8 skipped on the last two, as before).
- Fabric 1.21.11 dev server: starts, summons, no errors.

## Not tested in game

Forge, Fabric's game client, and Dungeon Train on anything but NeoForge 1.21.1 (it exists nowhere else).

## Clips

`~/Projects/Screenshots/PlayerMob/fallen-mobs-make-room/`: `before-left-after-right.mp4`. 2 of 6 mobs aboard before, 6 of 6 after.
