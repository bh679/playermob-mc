# Gate 2: potions in combat, 2026-12-27

**Setup.** Headless servers driven over RCON, one walled pen per fight. The foe is an unarmed vindicator
unless stated: weak = 10 health, even = 19, strong = 24. Final code is 0.151.6. The last
two builds (0.151.5 and 0.151.6) only changed when a reaction 8 to 10 mob holds back a throw.

![A mob drinks Strength, and a foe poisoned by a thrown potion](gate2-potion-combat-2026-12.png)

## When they use them (NeoForge, Fabric and Forge 1.21.1, 0.151.4)

| Reaction | Weak foe | Even foe | Strong foe | How |
|---|---|---|---|---|
| 2 | nothing | nothing | nothing | never uses potions |
| 5 | nothing | nothing | nothing until half health | heals only |
| 7 | nothing | Strength | Strength | in melee, stands still |
| 10 | nothing | Strength | Strength | on sight, backs off first |

## Does it help? (NeoForge, 0.151.4)

Iron sword, against a foe with 66 health. 16 fights per row.

| Reaction | No potions | Potions |
|---|---|---|
| 7 | won 5 | won 13 |
| 10 | won 8 | won 15 |

Golden apples only: won 8 of 8 at reaction 7, and 8 of 8 at reaction 10.
A smaller repeat on 0.151.5, 8 fights per row: reaction 7 won 4 without and 6 with, reaction 10 won 3 without and 6 with.

## Found and fixed while testing

- Drinking and then throwing at once lost fights. A throw now waits 5 seconds after any other use.
- Long throws fell 2 blocks short. They now land on the foe.
- Reaction 8 to 10 often caught itself in its own splash. It now aims clear of itself and holds back until the
  bottle breaks. Reaction 8 still clips itself now and then, because its aim wobbles: 2 of about 30 careful throws.
- On the train, a bottle broke right in front of a reaction 10 mob. The cause was not seen; a passing animal is the
  best guess. Reaction 8 to 10 now throws only when no block or creature is in the way. With a rabbit in the way it
  held 12 of 16 throws, and the other 4 went once the way was clear. None hit the thrower.
- Mobs stopped to heal with the foe one hit from dead. Before the fix, potions made reaction 7 win 0 of 16.
  From reaction 6 they now finish the foe if three hits would do it. Golden apples follow the same rule.

## Mid-fight and edge cases

| Case | Result | Code |
|---|---|---|
| Reaction 3, hurt | never healed | 0.151.4 |
| Reaction 5, half health | healed against a strong foe, not a weak one | 0.151.4 |
| Reaction 7 | healed at 10 of 20 health, not at 12 | 0.151.4 |
| Reaction 10 | healed at 12 of 20 health | 0.151.4 |
| Only a splash healing potion | splashed its own feet | 0.151.4 |
| Potion and golden apple | potion first | 0.151.4 |
| Only golden apples | still eaten | 0.151.4 |
| Undead foe | threw Healing, kept Harming and Poison | 0.151.4 |
| Liked mob beside the foe | not thrown. Reaction 7 threw once the fight had moved away; the friend was unhurt | 0.151.4 |
| Neutral mob beside the foe | reaction 7 threw, reaction 10 did not | 0.151.4 |
| On fire, or fighting a Blaze | drank Fire Resistance (reaction 5, 7), not at 2 | 0.151.5 |
| Lingering | reaction 10 threw with a bow, not with a sword | 0.151.5 |
| Killed mid-drink | shield and potion dropped once each | 0.151.5 |
| Already stronger | skipped Strength, drank Swiftness | 0.151.5 |
| `/playermob potioncombat off` | nothing used | 0.151.5 |

## Builds and unit tests

- `chiseledBuild`: all eight jars.
- 1,063 unit tests on each of 1.20.1, 1.21.1, 1.21.11 and 26.2. 0 failed. 8 skipped on 1.21.11 and 26.2, as before.
- Real Forge 1.21.1 server: loads, and its mixins apply.

## Not tested

- In game on 1.20.1, 1.21.11 and 26.2 (unit tests only).
- Water Breathing while drowning.
- A real player as the liked bystander; a mob stood in.
- A natural spawn on Forge. This change touches no mixins.
