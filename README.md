<p align="center">
  <img src="src/main/resources/assets/meepedia/icon.png" width="96" alt="Meepedia logo">
</p>

<h1 align="center">Meepedia</h1>
<p align="center"><b>The Minecraft wiki, inside Minecraft.</b><br>
A companion mod to <a href="https://github.com/LordMeep/MeepOS">MeepOS</a> – recipes, mobs, biomes, ores and handy tools, read straight from your game.</p>

<p align="center">
  <a href="https://discord.com/invite/yN6YUmFx4h">Discord</a> ·
  <a href="https://buymeacoffee.com/lordmeep">Support MeepOS</a>
</p>

---

## What it is
Meepedia puts a complete Minecraft wiki into the game. Every page is built from your game's own data, so it always matches your version, your mods and your data packs.

- **Items & blocks** – recipes, where to find them, loot, what they're used for
- **Mobs, biomes, structures and world features** – spawns, drops, climate, loot
- **Enchantments and villager trades** – what fits where, every book a librarian can sell
- **Brewing and ores** – step by step brewing stands, a cross-section of every ore's best height
- **Commands** – search by what you want to do, then build the command step by step
- **Next to your inventory** – a list of all items with search, and recipes filled in with one click

Open it with **M** or from the MeepOS main menu.

## Requirements
- Minecraft **26.3**
- Fabric Loader **0.19.5+** and **Fabric API**
- **MeepOS** (Meepedia is a MeepOS companion)
- Java **25**

## Building from source
Meepedia builds against the MeepOS jar. Put `meepos-<version>.jar` (from the [MeepOS releases](https://github.com/LordMeep/MeepOS/releases)) into `libs/` and set `meepos_version` in `gradle.properties` to that version, then:
```
gradle build
```
The finished jar is in `build/libs/`. (Use Gradle 9.6+ or run `gradle wrapper` once to create `gradlew`.)

## How Meepedia is made
Meepedia is made by LordMeep, with help from AI. I'm not a professional programmer, so I write it together with AI – every idea, every page and every detail is planned, tested and fine-tuned by me.

## License
Meepedia is free software under the **GNU General Public License v3.0** – see [`LICENSE`](LICENSE).
The Meepedia and MeepOS names and logos are not covered by the license and may not be used for modified versions.

*Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.*
