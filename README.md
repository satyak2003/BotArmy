# BotArmy

BotArmy is a server-side Fabric mod that utilizes Carpet Mod's fake player system to create highly advanced, autonomous PvP combat bots. Designed for rigorous PvP practice, the bots feature multiple specialized combat strategies, survival mechanics, dynamic difficulty scaling, and complex spatial awareness.

## Features

* **Specialized Combat Classes:** Bots can spawn as different PvP classes including Sword, Axe, Crystal, TNT Minecart, Ground Mace, and Elytra Mace, each with unique, authentic combat strategies.
* **Advanced Survival AI:** Bots actively monitor their health, throw Ender Pearls to escape, use Wind Charges to avoid traps, and consume Golden Apples while sprinting away to heal.
* **Dynamic Flanking & Spatial Awareness:** Bots dynamically adjust their repulsion radii based on their class to avoid crowding and naturally flank targets.
* **Difficulty Scaling:** Ranging from Noob to Anubis, the difficulty system automatically controls gear tiers, enchantments, and the composition of advanced PvP classes in the army.
* **Server-Side Rendering:** All bot mechanics use vanilla movement and combat physics. No fake simulated damage or flight.

## Requirements

* Minecraft Fabric (1.21.x / 26.2)
* Fabric API
* Carpet Mod
* Cloth Config API
* ModMenu (Optional, but recommended for GUI configuration)

## Installation

1. Place the compiled `godeyearmy` jar file into your server or client `mods` folder.
2. Ensure Fabric API, Carpet Mod, and Cloth Config API are also in the `mods` folder.
3. Start the game/server.

## Quick Start

To spawn a squad of 5 highly advanced bots:
```
/army spawn 5 anubis
```

To clear the bots:
```
/army stop
```

To change their behavior to stop attacking:
```
/army state idle
```

## Documentation

Full documentation regarding commands, difficulty scaling, and bot class behaviors can be found in the project Wiki.
