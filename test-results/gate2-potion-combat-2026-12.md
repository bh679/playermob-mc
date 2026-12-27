# Gate 2: potions in combat, 2026-12-27

**Setup.** Headless servers driven over RCON, one walled pen per fight. The foe is an unarmed vindicator
unless stated: weak = 10 health, even = 19, strong = 24. Final code is 0.151.4.

## When they use them (NeoForge, Fabric and Forge 1.21.1, final code)

| Reaction | Weak foe | Even foe | Strong foe | How |
|---|---|---|---|---|
| 2 | nothing | nothing | nothing | never uses potions |
| 5 | nothing | nothing | nothing until half health | heals only |
| 7 | nothing | Strength | Strength | in melee, stands still |
| 10 | nothing | Strength | Strength | on sight, backs off first |

## Does it help? (NeoForge, final code)

Iron sword, against a foe with 66 health. 16 fights per row.

| Reaction | No potions | Potions |
|---|---|---|
| 7 | won 5 | won 13 |
| 10 | won 8 | won 15 |

Golden apples only: won 8 of 8 at reaction 7, and 8 of 8 at reaction 10.

## Found and fixed while testing

- Drinking and then throwing at once lost fights. A throw now waits 5 seconds after any other use.
- Long throws fell 2 blocks short. They now land on the foe.
- Reaction 8 to 10 sometimes caught itself in its own splash. On the final code, 0 of 8 did (Fabric and Forge).
- Mobs stopped to heal with the foe one hit from dead. Before the fix, potions made reaction 7 win 0 of 16.
  From reaction 6 they now finish the foe if three hits would do it. Golden apples follow the same rule.

## Mid-fight and edge cases

| Case | Result | Code |
|---|---|---|
| Reaction 3, hurt | never healed | final |
| Reaction 5, half health | healed against a strong foe, not a weak one | final |
| Reaction 7 | healed at 10 of 20 health, not at 12 | final |
| Reaction 10 | healed at 12 of 20 health | final |
| Only a splash healing potion | splashed its own feet | final |
| Potion and golden apple | potion first | final |
| Only golden apples | still eaten | final |
| Undead foe | threw Healing, kept Harming and Poison | final |
| Liked mob beside the foe | not thrown. Reaction 7 threw once the fight had moved away; the friend was unhurt | final |
| Neutral mob beside the foe | reaction 7 threw, reaction 10 did not | final |
| On fire, or fighting a Blaze | drank Fire Resistance (reaction 5, 7), not at 2 | 0.151.2 |
| Lingering | reaction 10 threw with a bow, not with a sword | 0.151.2 |
| Killed mid-drink | shield and potion dropped once each | 0.151.2 |
| Already stronger | skipped Strength, drank Swiftness | 0.151.2 |
| `/playermob potioncombat off` | nothing used | 0.151.2 |

## Builds and unit tests

- `chiseledBuild`: all eight jars.
- 1,063 unit tests on each of 1.20.1, 1.21.1, 1.21.11 and 26.2. 0 failed. 8 skipped on 1.21.11 and 26.2, as before.
- Real Forge 1.21.1 server: loads, and its mixins apply.

## Not tested

- In game on 1.20.1, 1.21.11 and 26.2 (unit tests only).
- Water Breathing while drowning.
- A real player as the liked bystander; a mob stood in.
- A natural spawn on Forge. This change touches no mixins.
