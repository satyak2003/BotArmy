# BotArmy - v2.0.0 - Fabric, Minecraft 26.2

<img width="1920" height="1080" alt="BotArmy-gitbanner" src="https://github.com/user-attachments/assets/77aaefac-dcc8-4439-a97c-cf4a7285112f" />

BotArmy is a server-side Fabric mod that utilizes Carpet Mod's fake player system to create highly advanced, autonomous PvP combat bots. Designed for rigorous PvP practice, the bots feature multiple specialized combat strategies, survival mechanics, dynamic difficulty scaling, and complex spatial awareness.

## Download / Help
<a href="https://modrinth.com/mod/botarmy" target="_blank">
  <img width="240" height="99" alt="Modrinth" src="https://github.com/user-attachments/assets/c1450365-69ac-40cb-a106-f9c1a1882da3" />
</a>

<a href="https://www.curseforge.com/minecraft/mc-mods/the-bot-army" target="_blank">
  <img width="240" height="99" alt="Curseforge" src="https://github.com/user-attachments/assets/d5a296ad-2dbf-4f5d-b9d6-47d0118b10ec" />
</a>

<a href="https://github.com/satyak2003/BotArmy" target="_blank">
  <img width="240" height="99" alt="GitHub" src="https://github.com/user-attachments/assets/caaab4ad-3d5e-4887-9b5a-c60b31ebba3b" />
</a>

<a href=" https://discord.gg/j74taR2JHH" target="_blank">
  <img width="240" height="99" alt="Discord" src="https://github.com/user-attachments/assets/850e5521-b541-49f2-a851-c63d296010c2" />
</a>

## Features

* **Specialized Combat Classes:** Bots can spawn as different PvP classes including Sword, Axe, Crystal, TNT Minecart, Ground Mace, and Elytra Mace, each with unique, authentic combat strategies.
* **Advanced Survival AI:** Bots actively monitor their health, throw Ender Pearls to escape, use Wind Charges to avoid traps, and consume Golden Apples while sprinting away to heal.
* **Dynamic Flanking & Spatial Awareness:** Bots dynamically adjust their repulsion radii based on their class to avoid crowding and naturally flank targets.
* **Difficulty Scaling:** Ranging from Noob to Anubis, the difficulty system automatically controls gear tiers, enchantments, and the composition of advanced PvP classes in the army.
* **Server-Side Rendering:** All bot mechanics use vanilla movement and combat physics. No fake simulated damage or flight.

## Requirements

* Minecraft Fabric (26.2 / 1.21.11(older version))
* Fabric API
* Carpet Mod
* Cloth Config API & ModMenu (for GUI)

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

Full documentation regarding commands, difficulty scaling, and bot class behaviors can be found in the project <a href="https://github.com/satyak2003/BotArmy/wiki" target="_blank"> Wiki</a>
