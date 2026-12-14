![Mycel](docs/img/page/title.png)

<p align="center">
  <a href="https://jitpack.io/#MyCelium-GG/MyCel-Lib"><img src="https://jitpack.io/v/MyCelium-GG/MyCel-Lib.svg" alt="Release"></a>
  <a href="https://github.com/MyCelium-GG/MyCel-Lib/actions/workflows/build.yml"><img src="https://github.com/MyCelium-GG/MyCel-Lib/actions/workflows/build.yml/badge.svg" alt="CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/MyCelium-GG/MyCel-Lib" alt="License"></a>
  <a href="https://github.com/MyCelium-GG/MyCel-Lib/commits/main"><img src="https://img.shields.io/github/last-commit/MyCelium-GG/MyCel-Lib" alt="Last commit"></a>
</p>

<p align="center">
  <a href="https://wiki.mycelium-gg.org/mycel"><img src="docs/img/page/b-wiki.png" alt="Wiki" height="45"></a>
  <a href="https://api.mycelium-gg.org"><img src="docs/img/page/b-api.png" alt="API docs" height="45"></a>
</p>

![What it is](docs/img/page/h-what-it-is.png)

Mycel is the library behind all MyCelium mods. If one of our mods asks for it, put Mycel into your mods folder as well, and that's all you have to do.

It adds nothing to the game by itself: no blocks, no items, no changes. It holds the parts that our mods share, like settings, messages, translations and update checks. That keeps each mod small, and they all work the same way.

![Which file do I need](docs/img/page/h-which-file-do-i-need.png)

There's one file per Minecraft version, and it works on Fabric, Forge and NeoForge. Pick the one for your Minecraft version. A newer Mycel also works with older versions of our mods.

- **Minecraft**: 26.1 to 26.4
- **Loaders**: Fabric, Forge and NeoForge
- **Java**: 25

On Fabric you also need Fabric API.

![Change settings in game](docs/img/page/h-change-settings-in-game.png)

Open the settings of any MyCelium mod from the mod list. Forge and NeoForge have this built in, and on Fabric you need Mod Menu. Every setting has a button that puts it back to its default.

You can also use commands:

- `/mycel mods`: lists your MyCelium mods and their versions
- `/mycel get` and the name of a mod: shows its settings
- `/mycel set`: changes a setting (operators)
- `/mycel reload`: reads a settings file again after you edited it (operators)
- `/mycel dump`: makes a report that helps us when something is broken

![Mods that use Mycel](docs/img/page/h-mods-that-use-mycel.png)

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

![For developers](docs/img/page/h-for-developers.png)

Mycel gives your mod typed settings with a settings screen, networking, events, registries, commands and translations, with the same code on every loader. It's under the MIT license. The [API docs](https://api.mycelium-gg.org) and the [source code](https://github.com/MyCelium-GG/MyCel-Lib) are public.

| | |
|---|---|
| Package | `my.celium.org` |
| Maven | `com.github.MyCelium-GG:MyCel-Lib:1.9.0` (universal, via JitPack; `1.9.0-26.4` for Minecraft 26.4, `1.9.0-26.2` / `1.9.0-26.1` for older Minecraft) |
| API docs | [api.mycelium-gg.org](https://api.mycelium-gg.org) (Javadoc; `./gradlew :common:javadoc` builds them locally) |
| Minecraft | **26.4**, **26.3**, **26.2** and **26.1** (26.1, 26.1.1, 26.1.2); all on Fabric, Forge and NeoForge |
| Java | **25** (Gradle daemon and compiler toolchain) |
| Loaders | Fabric, Forge, NeoForge (all first-class, one unified `./gradlew build`) |
| Toolchains | Fabric Loom 1.18 · ForgeGradle 7 · NeoForge ModDev 2.0 |
| Mappings | Official Mojang mappings everywhere |
| License | MIT |

![What Mycel gives a dependent mod](docs/img/page/h-what-mycel-gives-a-dependent-mod.png)

- **Bootstrap**: `Mycel.initialize()` (idempotent), `Mycel.registerMod(metadata)`
- **Configuration**: typed values, ranges, categories, JSON files, migration, change
  listeners, reload. All in about ten lines.
- **Config screen**: reusable client UI with validation, reset, category tabs
- **Utilities**: cohesive `BlockUtil`, `ItemUtil`, `InventoryUtil`, `PlayerUtil`,
  `EntityUtil`, `WorldUtil`, `TextUtil` (no giant `Utils` class)
- **Entity replacement**: `EntityReplacer` preserving position, equipment,
  health, passengers, leash and more, plus an event hook
- **Events**: join, leave, server lifecycle, entity-replaced (native loader buses
  for everything else, by design)
- **Networking**: vanilla-payload packets, one API for all loaders, game-thread handlers
- **Translations**: namespaced keys, never-crash fallback
- **Update checker**: opt-in, async, cached, HTTPS-only, silent on failure
- **Platform abstraction**: loader, version, mod detection and config dir behind one service
- **Scheduling**: server-thread `runLater`/`runEvery`, background `runAsync`
- **Registries**: deferred item/block/entity-type registration on every loader
- **Commands**: Brigadier helpers plus a built-in `/mycel` diagnostics command
- **Diagnostics**: versions, platform, registered mods, config state, and
  shareable `/mycel dump` reports
- **Look**: `TextUtil` chat palette + `ChatVoice` message kit, `MycelTheme`
  for screens, all in the MyCelium wiki colors

Gameplay features do **not** belong here. They live in the small mods.

![Depending on Mycel](docs/img/page/h-depending-on-mycel.png)

Mycel ships as **one universal jar** that loads on Fabric, Forge and
NeoForge alike (like Collective's `fabric+forge+neo` bundle): one download
per Minecraft version, no per-loader artifacts to choose between. It is
distributed through [JitPack](https://jitpack.io/#MyCelium-GG/MyCel-Lib).
Use a release tag (e.g. `1.9.0`), a commit hash, or `main-SNAPSHOT` for bleeding edge:

```groovy
repositories {
    mavenCentral()
    maven { url 'https://jitpack.io' }
}

dependencies {
    // Same line on Fabric, Forge and NeoForge. Minecraft 26.x is not
    // obfuscated, so Loom has no modImplementation.
    implementation 'com.github.MyCelium-GG:MyCel-Lib:1.9.0'
    // Minecraft 26.4: 1.9.0-26.4; 26.2 or 26.1: 1.9.0-26.2 or 1.9.0-26.1
}
```

Each release is also built for the other Minecraft lines: append the line to the
tag (`com.github.MyCelium-GG:MyCel-Lib:1.9.0-26.4`, `...:1.9.0-26.2`, `...:1.9.0-26.1`). The
release workflow pushes those tags; JitPack builds them with `-Pmc=<line>`.
The 26.1 jar is built against 26.1.2 and loads on 26.1, 26.1.1 and 26.1.2.

For local development, `./gradlew :universal:publishToMavenLocal` installs
`my.celium.org:mycel-26.3:1.9.0` into `~/.m2` (add `-Pmc=26.4`, `-Pmc=26.2` or
`-Pmc=26.1` for `mycel-26.4` / `mycel-26.2` / `mycel-26.1`).

![Minimal integration](docs/img/page/h-minimal-integration.png)

```java
public static final ModMetadata META =
        ModMetadata.builder("mymod", "My Mod", "1.0.0").build();

public static final ConfigValue<Boolean> ENABLED;
public static final MycelConfig CONFIG;

public static void init() {           // called from each loader entrypoint
    Mycel.initialize();
    Mycel.registerMod(META);

    ConfigBuilder builder = Mycel.config(META);
    ENABLED = builder.booleanValue("enabled", true, "Whether the feature runs.");
    CONFIG = builder.build();         // loads config/mymod.json

    MycelEvents.onPlayerJoin(event -> {
        if (Mycel.isEnabled("mymod") && ENABLED.get()) {
            PlayerUtil.sendMessage(event.player(), Component.literal("Hi!"));
        }
    });
}
```

More values: `intValue(key, def, min, max, desc)`, `longValue`, `doubleValue`,
`stringValue`, `enumValue(key, Type.class, def, desc)`, `stringListValue`.
Group with `builder.category("tweaks")` / `builder.root()`.
Version configs with `builder.schemaVersion(2)` + `builder.migrate(1, json -> …)`.
Reload live with `CONFIG.reload()`, `/mycel reload mymod`, or edit live with
`/mycel set mymod <key> <value>` / `/mycel get mymod [key]` / `/mycel reset mymod [key]`.

### Networking

```java
public record PingPacket(String text) implements CustomPacketPayload {
    public static final Type<PingPacket> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath("mymod", "ping"));
    public static final StreamCodec<FriendlyByteBuf, PingPacket> CODEC =
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, PingPacket::text, PingPacket::new);
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}

PacketDefinition<PingPacket> PING = PacketDefinition.toClient(
        PingPacket.TYPE, PingPacket.CODEC, (packet, ctx) -> { /* client game thread */ });
MycelNetwork.register(META, PING);
MycelNetwork.sendToPlayer(player, PING, new PingPacket("hi"));
```

Register packets during mod init; nothing extra is needed on any loader. (Up to Mycel
1.7.0, Fabric mods had to call `FabricNetworking.flush()` from their entrypoint; they
still can.)

### Config screen

```java
// Server-safe (returns null on dedicated servers):
Screen screen = Mycel.openConfigScreen(parentScreen, "mymod");
```

- Forge/NeoForge: register it for your mod-list entry with
  `ConfigScreenFactory` / `IConfigScreenFactory` (see `mycelexample`).
- Fabric: nothing to do. Every mod with a Mycel config gets its settings button
  in Mod Menu, which stays optional. To show your own screen instead, add a
  `modmenu` entrypoint to your mod; it wins over Mycel's.

### `/mycel` command

Registered automatically on every loader. All output uses the shared hex
palette in `TextUtil`, built only from the MyCelium wiki's dark-theme colors
(wiki red brand, blue keys, green/orange/red status marks, no legacy `§` colors). Single replies start with a bold
`Mycel ›` tag; lists tag only their header and indent the rows below it:

- `help` — usage overview
- `info` — library, loader and MC versions
- `mods` — every mod registered with Mycel
- `get <modid> [key]` — print one or all config values (anyone)
- `set <modid> <key> <value>` — change + save a config value live (op level 2).
  Validated exactly like the config screen; booleans accept `true/false`
  (`1/0`, `yes/no`, `on/off`), enums are case-insensitive, lists are
  comma-separated. Keys are `key` or `category.key`.
- `reset <modid> [key]` — restore one or all values to defaults (op level 2)
- `dump` — support report; `dump confirm` uploads it to pastes.dev and replies
  with a `dumps.mycelium-gg.org` link (op level 2 or singleplayer host;
  `allowDumpUploads: false` in `mycel.json` keeps it local)
- `reload <modid>` — re-read the config file from disk (op level 2)

Tab-completion covers mod ids, config keys and (for booleans/enums) values.

![Project layout](docs/img/page/h-project-layout.png)

```text
common/          loader-independent API + implementations (no loader imports)
fabric/          Fabric entrypoints, events, networking, platform, registry
forge/           Forge entrypoint, events, networking, platform, registry
neoforge/        NeoForge entrypoint, events, networking, platform, registry
example-*/       MycelExample: join-greeting mod proving the whole API
mc/              per-Minecraft-line overrides of gradle.properties (-Pmc=26.2)
common/src/mc/   version-specific code, one folder per Minecraft line
```

`common` compiles against vanilla Minecraft only (via NeoForm). Loader seams are
`PlatformService`, `RegistryBridge` (both `ServiceLoader`-discovered) and the
loader event/payload wiring, which iterates common registries. Client-only code
lives in `my.celium.org.client` and is only ever touched from client entrypoints
or through a reflection-guarded proxy. Dedicated servers never load client code.

![Building](docs/img/page/h-building.png)

Requires JDK 25 (the Gradle daemon, Loom's 26.x handling and all toolchains
run on it):

```sh
./gradlew build            # all loaders + example + tests (single invocation)
./gradlew :common:test     # unit tests only
./gradlew build -Pmc=26.4  # the same for Minecraft 26.4 (or -Pmc=26.2, -Pmc=26.1)
```

### Other Minecraft versions

`gradle.properties` targets Minecraft 26.3; 26.4, 26.2 and 26.1 come from `mc/`. `-Pmc=<line>`
loads `mc/<line>.properties` over it (Minecraft, NeoForm, Fabric API,
Forge and NeoForge versions), and `common` compiles
`common/src/mc/<line>/java` next to its own sources. `minecraft_line` names
the jar and those folders; `minecraft_version` is the exact version built
against, and `minecraft_versions` (optional) lists the game versions the jar
is published for. That folder holds
`internal/MinecraftCompat`, which wraps every vanilla call whose signature
differs between the versions; code in `common/src/main` calls it instead of
vanilla. Every version's `MinecraftCompat` has the same methods, so a change
that needs one adds it to all of them. CI builds each version.

Run configs (`:example-fabric:runClient`, `:example-neoforge:runServer`,
`:example-forge:runClient`, …) are generated by Loom / ModDev / ForgeGradle
for client and dedicated-server smoke tests. Accept the Minecraft EULA in the
respective `runs/*/eula.txt` first.

First builds download and process Minecraft (~1GB caches, decompile takes
several minutes) and peak around 6-8GB RAM; later builds are incremental.

![Releasing](docs/img/page/h-releasing.png)

Push a version tag (`git tag 1.3.2 && git push origin 1.3.2`). The `release`
workflow builds the universal jar for every line (26.4, 26.3, 26.2, 26.1), creates
the GitHub Release with all of them, pushes a `<tag>-<line>` tag per other
line for JitPack and uploads each
jar to CurseForge for its Minecraft version, with the matching
`CHANGELOG.md` section as its changelog.
To publish a tag that already exists, run the workflow by hand (Actions →
release → Run workflow) and enter the tag.

The CurseForge step is the shared action in
`.github/actions/curseforge-upload`, which every MyCelium mod uses too
(`MyCelium-GG/MyCel-Lib/.github/actions/curseforge-upload@main`). Mods set
`curseforge_project_id` and `curseforge_environment` (`client`, `server` or
`both`) in `gradle.properties`; an empty id skips CurseForge. The API token
lives in each repo's `CURSEFORGE_TOKEN` secret. Game versions are looked up by
name, and only the jar named for the tagged version is uploaded. Both upload
actions take an optional `minecraft-version` input, one or more game versions
separated by spaces (default: `minecraft_versions`, else `minecraft_version`,
in `gradle.properties`).

![Deliberate non-goals](docs/img/page/h-deliberate-non-goals.png)

- No dependency injection, event-bus-everything, or abstraction layers for one-liners.
- No HTTP/JSON/GUI/logging frameworks beyond what Minecraft ships (Gson, SLF4J).
- No remote translation downloading (documented; would be optional/async/cached if added).
- No gameplay features. No giant `Utils` class. No per-tick scans, no sync HTTP,
  no reflection in hot paths, no required background threads.

![Versioning](docs/img/page/h-versioning.png)

Semantic (`MAJOR.MINOR.PATCH`); breaking API changes bump major. The universal
artifact carries the Minecraft version (`mycel-26.4`, `mycel-26.3`, `mycel-26.2`, `mycel-26.1`). `Built-On-Minecraft`
is in every manifest.

Every detail is on the wiki.

<p align="center">
  <a href="https://wiki.mycelium-gg.org/mycel"><img src="docs/img/page/b-wiki.png" alt="Wiki" height="45"></a>
  <a href="https://api.mycelium-gg.org"><img src="docs/img/page/b-api.png" alt="API docs" height="45"></a>
</p>

![More from MyCelium](docs/img/page/h-more-from-mycelium.png)

<p align="center">
  <a href="https://www.curseforge.com/minecraft/mc-mods/better-pets"><img src="docs/img/page/b-better-pets.png" alt="Better Pets" height="45"></a>
  <a href="https://www.curseforge.com/minecraft/mc-mods/dark-mode"><img src="docs/img/page/b-dark-mode.png" alt="Dark Mode" height="45"></a>
  <a href="https://www.curseforge.com/minecraft/mc-mods/bread-fps"><img src="docs/img/page/b-bread.png" alt="Bread" height="45"></a>
</p>
