# BotArmy Documentation

This wiki serves as the comprehensive guide for configuring and interacting with the BotArmy mod.

## Commands Reference

The primary interaction with the mod is done through the `/army` command tree.

### Spawning and Management

* `/army spawn <count>`
  Spawns the specified number of bots using the currently configured global difficulty.
* `/army spawn <count> <difficulty>`
  Spawns the specified number of bots using a specific difficulty override (e.g., `noob`, `easy`, `medium`, `hard`, `anubis`, `custom`).
* `/army stop`
  Instantly despawns and removes all active bots from the server.

### AI State Control

* `/army state idle`
  Forces all bots to stop moving and attacking. They will look around but remain stationary.
* `/army state patrol`
  Forces bots to wander around their local area aimlessly without engaging targets.
* `/army state attack`
  Sets the bots to active combat mode. They will seek out and engage valid targets.

### Formations & Assembly

* `/army assemble`
  Commands the entire army to dynamically assemble into the default geometric pattern configured in your ModMenu settings.
* `/army assemble <pattern>`
  Overrides your default setting and forces the army into a specific formation immediately (Options: `line`, `square`, `filled_square`, `triangle`, `filled_triangle`). Bots will sprint into geometric alignment and synchronize their facing direction with the commander.

### Targeting & Focus

* `/army look <selector> at <x> <y> <z>`
  Forces specific bots to enter an `IDLE` state and permanently lock their vision onto a specific coordinate.
  * **Selectors:**
    * `all`: Controls the entire army.
    * `diamond`: Controls only bots wearing Diamond Chestplates.
    * `netherite`: Controls only bots wearing Netherite Chestplates.
    * `count <amount>`: Controls exactly *X* number of bots.
    * `class <class_name>`: Controls a specific combat class (e.g., `elytra_mace`, `crystal`).
* `/army look clear`
  Releases the bots from their forced vision lock, allowing them to look around normally.

### Configuration

* `/army config difficulty <level>`
  Sets the global default difficulty for future `/army spawn <count>` commands.
* `/army config custom ...`
  Provides granular command-line access to custom class distributions, armor materials, and weapon settings. 

**ModMenu Integration (Recommended):**
Access the mod configuration through the ModMenu mod list to utilize the in-game GUI:
* **General:** Modify global difficulty.
* **Custom Difficulty Settings:** Provides classic dropdown lists to easily select individual piece materials (e.g., Netherite Helmet with Iron Boots) and toggle enchantments.
* **Formation:** Change the default geometric formation shape for the `/army assemble` command. Hover over the dropdown to view an ASCII visualization of the selected pattern!
* **PvP Classes:** Toggle Single Class Mode and specify exact bot counts for custom difficulty distributions.

---

## PvP Combat Classes

Bots are assigned distinct combat classes upon spawning. Each class utilizes its own state-machine driven AI.

### Standard Classes
* **Classic**: Basic melee combat behavior.
* **Sword**: Specialized in closing distances, strafing, and landing consistent Sword hits.
* **Axe**: Prioritizes heavy hits.

### Advanced Classes
* **Crystal**: Equips Knockback swords and End Crystals. Executes rapid Obsidian placement, Crystal placement, and detonation combos while maintaining distance.
* **Minecart**: Executes rapid TNT Minecart combos. Places rails, sets the cart, retreats, and detonates the cart with a fast-draw Flame Bow.
* **Ground Mace**: Utilizes Wind Charges to launch itself into the air, tracks the target during freefall, and executes falling Mace smashes to trigger Density and Wind Burst.
* **Elytra Mace**: The most advanced aerial combatant. Equips an Elytra, uses Firework Rockets to gain altitude, tracks targets from the sky, safely transitions to a Chestplate mid-air, and executes a terminal velocity Mace smash.

---

## Difficulty Scaling

Difficulty determines the gear, enchantments, and class composition of the spawned army.

* **Noob**
  * **Composition**: 100% Classic bots.
  * **Gear**: Unenchanted Diamond armor and weapons.
* **Easy**
  * **Composition**: 50% Classic, 50% Sword.
  * **Gear**: Diamond gear with random Protection enchantments.
* **Medium**
  * **Composition**: Mix of Classic, Sword, and Axe.
  * **Enforcement**: Requires a minimum of 5 bots.
  * **Gear**: Max enchanted Diamond gear. 1 bot spawns as an armored Netherite leader.
* **Hard**
  * **Composition**: Mix of Sword and Axe bots. For every 10 bots spawned, the army receives **1 Ground Mace** and **1 Minecart** bot.
  * **Gear**: Max enchanted Diamond gear with a proportional amount of Netherite leaders.
* **Anubis**
  * **Composition**: Hyper-lethal mix. Enforces a minimum of 5 bots. At 5 bots, guarantees exactly **1 Ground Mace, 1 Minecart, and 1 Elytra Mace**, alongside 2 random Sword/Axe bots. This ratio scales up for every 10 bots added.
  * **Gear**: 100% Max enchanted Netherite armor and weapons.
* **Custom**
  * Uses the exact class distributions, armor materials, and settings defined in your `classSettings` and `customSettings` via ModMenu.

---

## Survival Mechanics

Regardless of their combat class, all bots share a high-priority survival system:
* **Low Health Retreat**: If health drops below 8.0, bots will break off attacks, equip Golden Apples, and sprint away to heal.
* **Hole & Trap Escape**: If a bot detects it is stuck in a 1x1 hole or trapped in water, it will look up and throw an Ender Pearl to teleport out.
* **Wind Charge Mobility**: Bots will periodically use Wind Charges to scale terrain or close vertical distances if a target is above them.
* **Flanking**: Bots aggressively repel each other based on their class weight (Explosive/Aerial bots demand more space), forcing the army to encircle and flank the player rather than forming a single file line.
