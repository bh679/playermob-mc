# Gate 2: potions in combat, 2026-12-27

**Setup.** Headless servers driven over RCON, one walled pen per fight. The foe is an unarmed vindicator
unless stated: weak = 10 health, even = 19, strong = 24. Final code is
0.153.1, which is this branch merged with v0.153.0. Rows marked with an older number were not rerun after it.

![A mob drinks Strength, and a foe poisoned by a thrown potion](gate2-potion-combat-2026-12.png)

## When they use them (NeoForge, Fabric and Forge 1.21.1, 0.153.1)

| Reaction | Weak foe | Even foe | Strong foe | How |
|---|---|---|---|---|
| 2 | nothing | nothing | nothing | never uses potions |
| 5 | nothing | nothing | nothing until half health | heals only |
| 7 | nothing | Strength | Strength | in melee, stands still |
| 10 | nothing | Strength | Strength | on sight, backs off first |

## Does it help? (NeoForge)

Fights won with an iron sword against a foe with 66 health.

| Reaction | No potions, 0.153.1 | Potions, 0.153.1 | No potions, 0.151.4 | Potions, 0.151.4 |
|---|---|---|---|---|
| 7 | 2 of 8 | 8 of 8 | 5 of 16 | 13 of 16 |
| 10 | 3 of 8 | 8 of 8 | 8 of 16 | 15 of 16 |

Golden apples only, 0.151.4: won 8 of 8 at reaction 7, and 8 of 8 at reaction 10.

## Throwing on a moving train (Dungeon Train 0.2909.0, NeoForge)

Careful mobs (reaction 10) near the end of a carriage group, throwing through its doorway.

| Code | Throws | Caught the thrower |
|---|---|---|
| 0.151.6 | 20 | 7 |
| 0.151.7 | 11 | 2 |
| 0.151.8 | 28 | 0 |
| 0.153.1 | 23 | 0 |

The bottle was breaking on the door frame, which the train carries along while the bottle flies. Careful mobs now
throw flatter when the gentle arc is blocked, follow the path as seen from the moving floor, and check once more
before letting go.

## Found and fixed while testing

- Drinking and then throwing at once lost fights. A throw now waits 5 seconds after any other use.
- Long throws fell 2 blocks short. They now land on the foe.
- Reaction 8 to 10 often caught itself in its own splash. It now aims clear of itself, holds back until the
  bottle breaks, and throws only when no block or creature is in the way. On flat ground none of 17 careful splash
  throws caught the thrower on 0.151.7, and none on 0.151.8.
- Mobs stopped to heal with the foe one hit from dead. Before the fix, potions made reaction 7 win 0 of 16.
  From reaction 6 they now finish the foe if three hits would do it. Golden apples follow the same rule.

## Mid-fight and edge cases

| Case | Result | Code |
|---|---|---|
| Reaction 3, hurt | never healed | 0.153.1 |
| Reaction 5, half health | healed against a strong foe, not a weak one | 0.153.1 |
| Reaction 7 | healed at 10 of 20 health, not at 12 | 0.153.1 |
| Reaction 10 | healed at 12 of 20 health | 0.153.1 |
| Only a splash healing potion | splashed its own feet | 0.153.1 |
| Potion and golden apple | potion first | 0.153.1 |
| Only golden apples | still eaten | 0.153.1 |
| Undead foe | threw Healing, kept Harming and Poison | 0.153.1 |
| Liked mob beside the foe | not thrown. Reaction 7 threw once the fight had moved away; the friend was unhurt | 0.153.1 |
| Neutral mob beside the foe | reaction 7 threw, reaction 10 did not | 0.153.1 |
| On fire, or fighting a Blaze | drank Fire Resistance (reaction 5, 7), not at 2 | 0.153.1 |
| Lingering, foe 9 or 12 blocks away | reaction 10 threw it with a bow (15 of 16), not with a sword | 0.151.7, 0.151.8 |
| Lingering, foe 6 blocks away | threw it about half the time, since the foe is soon too close | 0.151.7, 0.151.8 |
| Lingering, later in the fight | 3 of 19 bow mobs strayed into their own cloud 5 to 7 seconds on | 0.151.7, 0.151.8 |
| Killed mid-drink | shield and potion dropped once each | 0.153.1 |
| Already stronger | skipped Strength, drank Swiftness | 0.153.1 |
| `/playermob potioncombat off` | nothing used | 0.153.1 |

## Builds and unit tests

- `chiseledBuild`: all eight jars.
- 1,079 unit tests on each of 1.20.1, 1.21.1, 1.21.11 and 26.2. 0 failed. 8 skipped on 1.21.11 and 26.2, as before.
- Real Forge 1.21.1 server: loads, and its mixins apply.

## Not tested

- In game on 1.20.1, 1.21.11 and 26.2 (unit tests only).
- Water Breathing while drowning.
- A real player as the liked bystander; a mob stood in.
- A natural spawn on Forge. This change touches no mixins.
