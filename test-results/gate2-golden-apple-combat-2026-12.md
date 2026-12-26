# Gate 2: golden apples in combat, 2026-12-26

**Setup.** Headless servers driven over RCON. Each PlayerMob got its own walled pen, 3 plain and
2 enchanted golden apples, and one zombie. Weak = 10 health, even = 17 health, strong = 20 health
with an iron sword. No game client was used, so nobody has looked at the animation on screen.

## Before the fight (NeoForge 1.21.1 and Fabric 1.21.1 agree)

| Reaction | Weak foe | Even foe | Strong foe | How |
|---|---|---|---|---|
| 2 | none | none | none | never eats in the fight |
| 5 | none | none | enchanted | stood still |
| 7 | none | plain | enchanted | hesitated, stood still |
| 10 | none | plain | enchanted | backed off from 5 to about 8 blocks, ate, came back |

Even foe with only enchanted apples, reaction 6 and 7: ate 10 of 10 times (NeoForge).

## During the fight (weak foe at 13 health, mob in diamond armour)

| Reaction | Mob health | Result |
|---|---|---|
| 5 | 10 of 20 | never ate until the fight was over |
| 7 | 10 of 20 | ate a plain apple |
| 7 | 12 of 20 | did not eat |
| 10 | 12 of 20 | ate a plain apple |

## Edge cases

- Cornered in a 5 block pen (reaction 10): ate where it stood, and won.
- Shield and totem: back in the off hand after the bite.
- Killed mid-bite: shield and every apple dropped once each.
- No apples: fights as before.
- `/playermob goldenapplecombat off`: never ate (NeoForge).

The mid-fight, cornered, off hand and toggle runs on NeoForge came before the last change, which
sizes a foe up one block sooner. The same runs on Fabric (all but the toggle) used the final code.

## Builds and unit tests

- `chiseledBuild`: all eight jars, again after merging breach swap. Forge was built only, not run in game.
- Unit tests: pass on 1.20.1, 1.21.1, 1.21.11 and 26.2 (CI, final code). 8 are skipped on 1.21.11 and
  on 26.2, as before.

## Not proven: on a moving train

Tried against Dungeon Train 0.2884.0. The Mac was too busy (load 160 to 260, swap nearly full), so the
server took over 20 minutes to load and was stopped before any fight. Still to check: a reaction 10
mob backs off only inside its own carriage group, never leaves the train or leaps, and eats in place
at the group's end.

## After merging breach swap (NeoForge 1.21.1, mod version 0.150.1)

- Reaction 7: even foe, plain; strong foe, enchanted. It paused, stood still, then fought.
- Reaction 10: even foe, plain, after backing off from 5 to 8 blocks. Strong foe, enchanted, eaten on
  the spot most likely because it found no path back in its narrow pen.
- Reaction 10 with a sword, a Breach mace and apples: backed off, ate, came back, then breach swapped.
- Toggle off: reaction 7 and 10 never ate.

**Slow mobs eat golden apples as plain food.**

| Reaction | Health | Foe | Result |
|---|---|---|---|
| 0, 1, 2, 3 | 8 of 20 | none | ate two plain apples, one after the other |
| 2 | 20 of 20 | none | did not eat |
| 0, 2 | 10 of 20 | zombie | did not eat in the fight |

Greeting another mob comes before a snack, as it already did for all food.
