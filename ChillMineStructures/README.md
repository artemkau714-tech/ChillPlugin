# ChillMineStructures

Minecraft plugin for Spigot/Paper/Purpur 1.16.5, Java 16, WorldEdit 7.2.5.

## Build
```bash
mvn clean package
```
Output: `target/ChillMineStructures.jar`

## Install
1. Install WorldEdit 7.2.5 on the server.
2. Put `ChillMineStructures.jar` in `plugins/`.
3. Start the server once.
4. Put `.schem` files in `plugins/ChillMineStructures/structures/`.
5. Use `/structure reload`.

## Commands
- `/structure spawn <name> [x y z]`
- `/structure list`
- `/structure random`
- `/structure reload`

`spawn` and `random` are player-only because the command does not accept a world name.
Chest loot is rolled from `loot_tables` for every chest found in the pasted cuboid.
