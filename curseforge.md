# Mycel

The required library for all MyCelium mods. Mycel is the shared core behind the MyCelium mods: configuration, utilities, events, networking, translations and update checking, so each mod stays small. It adds no gameplay on its own, so install it alongside any MyCelium mod that needs it.

One download per Minecraft version covers Fabric, Forge and NeoForge. Minecraft 26.1 to 26.4 on all three. Java 25, MIT license.

## Change settings in game

Every MyCelium mod's settings open from the mod list: on Forge and NeoForge out of the box, on Fabric with Mod Menu installed. `/mycel set` works everywhere.

## Mods that use Mycel

- [Better Pets](https://www.curseforge.com/minecraft/mc-mods/better-pets): list, find, call and rename your pets, with a full menu
- [Essentials GG](https://www.curseforge.com/minecraft/mc-mods/essentials-gg): homes, warps, kits, economy and moderation for servers
- [Dark Mode](https://www.curseforge.com/minecraft/mc-mods/dark-mode): every screen dark, including the Mojang loading screen and other mods' screens
- [AutoBlockRefiller](https://www.curseforge.com/minecraft/mc-mods/auto-block-refiller): empty hotbar slots refill while you build
- [BedrockPlacing](https://www.curseforge.com/minecraft/mc-mods/bedrock-placing): place blocks by clicking the air, like on Bedrock
- [InstantXP](https://www.curseforge.com/minecraft/mc-mods/instant-xp-pickup): XP orbs are picked up instantly
- [Better Librarians](https://www.curseforge.com/minecraft/mc-mods/better-librarians): see a librarian's books without opening the trade screen
- [ItemHighlighter](https://www.curseforge.com/minecraft/mc-mods/item-highlighter-mod): give any item a color and spot it everywhere
- [Brewing+](https://www.curseforge.com/minecraft/mc-mods/brewing-plus): recipes and next steps right at the brewing stand
- [Anvil Cost Calculator](https://www.curseforge.com/minecraft/mc-mods/anvil-cost-calculator): the cheapest order to apply your enchantments
- [More Beacon Colors](https://www.curseforge.com/minecraft/mc-mods/more-beacon-colors): any color for beacon beams
- [Colored Nether Portals](https://www.curseforge.com/minecraft/mc-mods/colored-nether-portal): any color for Nether portals
- [Better Server List](https://www.curseforge.com/minecraft/mc-mods/better-server-list): lists, categories and search for the multiplayer screen
- [Snowman](https://www.curseforge.com/minecraft/mc-mods/snowman): roll snowballs through the snow and build your own snowman
- [Better Armorstands](https://www.curseforge.com/minecraft/mc-mods/better-armorstands): the Bedrock poses, arms on every stand and turning with R
- [Advancements](https://www.curseforge.com/minecraft/mc-mods/advancement): how to get every advancement and exactly what is still missing
- [Bread](https://www.curseforge.com/minecraft/mc-mods/bread-fps): more FPS in busy bases, zoom and an FPS counter
- [Guaranteed End Ships](https://www.curseforge.com/minecraft/mc-mods/guaranteed-endships): every new End city comes with an End ship
- [F3 Keybinds](https://www.curseforge.com/minecraft/mc-mods/f3-keybinds): every F3 shortcut on a key of its own
- [Christmas Presents](https://www.curseforge.com/minecraft/mc-mods/myceliumggs-christmas-presents): wrap gifts in presents you design yourself
- [Improved Furnaces](https://www.curseforge.com/minecraft/mc-mods/improved-furnaces): see every furnace around you, collect everything or refuel them all

## Developers

```groovy
repositories {
    mavenCentral()
    maven { url 'https://jitpack.io' }
}
dependencies {
    implementation 'com.github.MyCelium-GG:MyCel-Lib:1.9.0'
}
```

Use `1.9.0-26.4` for Minecraft 26.4, `1.9.0-26.2` or `1.9.0-26.1` for older Minecraft.

```java
Mycel.initialize();
Mycel.registerMod(META);
ConfigBuilder builder = Mycel.config(META);
ConfigValue<Boolean> enabled = builder.booleanValue("enabled", true, "Whether the feature runs.");
MycelConfig config = builder.build();
```

- API docs: <https://api.mycelium-gg.org>
- Wiki: <https://wiki.mycelium-gg.org/mycel>
- Sources and issues: <https://github.com/MyCelium-GG/MyCel-Lib>
