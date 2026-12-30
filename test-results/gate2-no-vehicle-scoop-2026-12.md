# Gate 2: boats and minecarts no longer pick PlayerMobs up (2026-12-30)

## Where the boarding came from

Vanilla. A boat (`Boat#tick`) or a moving minecart (`AbstractMinecart#tick`) calls `startRiding` on every
mob it touches and skips players. PlayerMob had no boat or minecart code, and Dungeon Train only seats mobs
by force (`startRiding(vehicle, true)` for rooms built with a rider). No goal uses a boat today, so after
this change a PlayerMob never boards on its own; `PlayerMobEntity#boardByChoice` is there for one that will.

## Build

`./gradlew chiseledBuild`: success, all 8 jars (Fabric 1.20.1 / 1.21.1 / 1.21.11 / 26.2, Forge 1.20.1 /
1.21.1, NeoForge 1.21.1 / 26.2). `canRide` is the same protected method in all four Minecraft versions; the
only version switch is which class names a boat or minecart (`VehicleEntity` from 1.21.1, `Boat` and
`AbstractMinecart` on 1.20.1).

## Unit tests

`VehicleBoardingTest`: 3 run, 3 passed.

## In game: NeoForge 1.21.1 dedicated server, inside Dungeon Train

Each trial: 8 PlayerMobs and 2 villagers on a cleared deck, one vehicle dropped on each (minecarts with a
push, since a minecart only scoops while moving). Riders counted 4 seconds later. Before = released PlayerMob
0.154.0. After = this branch.

| Where | Vehicle | PlayerMobs riding, before | PlayerMobs riding, after | Villagers riding (both) |
|---|---|---|---|---|
| Moving train (2 blocks/s) | Boat | 5/8, 7/8 | 0/8, 0/8 | 2/2 |
| Moving train (2 blocks/s) | Minecart | 5/8, 4/8 | 0/8, 0/8 | 2/2 |
| Plain ground | Boat | 8/8 | 0/8 | 2/2 |
| Plain ground | Minecart | 5/8 | 0/8 | 2/2 |

Forced seating still works after the change: `/ride <mob> mount <vehicle>` seated 4 of 4 PlayerMobs in boats
and 4 of 4 in minecarts, and all 8 were still seated 15 seconds later. Saved passengers load through the same
forced call (`EntityType#loadEntityRecursive` passes `force = true`); that path was read, not run.

One more after run was made only to film the train clips. Its boat count was again 0/8. Its minecart count
(4 of 14) is not used: 6 PlayerMobs and 2 villagers left over from the before run, seated under the old jar,
came into range and were counted. The footage of that run shows the 8 new mobs standing beside empty carts.

## Clips

`~/Projects/Screenshots/PlayerMob/no-vehicle-scoop/`: before on the left, after on the right, for boats and
minecarts, on the moving train and on plain ground.

## Not tested in game

Fabric, Forge, and Minecraft 1.20.1 / 1.21.11 / 26.2: compiled only. The change is one override in common
code with no mixin, so there is nothing loader-specific to load.
