# Gate 2: breach swap (2026-12)

Damage per hit in a running 1.21.1 dedicated server, read from the target's health every tick.
Twelve arenas at once, NoAI skeleton targets with 1000 health and unbreakable armour, Breach IV mace.
NeoForge: 18 hits per case. Fabric: 8 hits per case. Every hit in a case was identical, and both
loaders gave the same figures.

| Case | Mob base damage | Foe armour | Damage per hit | Weapon in hand after the hit |
|---|---|---|---|---|
| Melee 10, Items 10, diamond sword + mace | 1 (a player's) | diamond | **6.09** | mace |
| Same, no mace | 1 | diamond | 1.89 | sword |
| Melee **9**, Items 10 | 1 | diamond | 1.89 | sword |
| Melee 10, Items **9** | 1 | diamond | 1.89 | sword |
| Melee 10, Items 10 | 1 | **none** | 7.00 | sword |
| Melee 10, Items 10 | 3 (a PlayerMob's) | diamond | **8.01** | mace |
| Same, no mace | 3 | diamond | 2.61 | sword |
| Sharpness V sword + mace | 1 | leather | 9.20 | sword (swap would hit softer) |
| Sharpness V sword + mace | 1 | diamond | **6.09** | mace |
| Axe in hand, sword + mace in pack | 1 | diamond | **8.01** | mace |
| Mace without Breach | 1 | diamond | 1.89 | sword |
| Axe + mace, no sword | 1 | diamond | 2.61 | axe |

A player's figures from vanilla `CombatRules` for the same gear: 1.89 plain, 6.09 breach swapped.

The mace was seen in hand for 5 ticks per swap, swings stayed 20 ticks apart, and afterwards every mob
had exactly its starting items with the sword (or axe) back in hand.
