# Changelog

All notable changes to Mycel are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Mycel is versioned semantically (`MAJOR.MINOR.PATCH`); breaking API changes
bump major. It ships as one universal jar per Minecraft version (26.4, 26.3, 26.2, 26.1,
each on Fabric + Forge + NeoForge) through JitPack as
`com.github.MyCelium-GG:MyCel-Lib`.

## [1.9.2] - 2026-12-18

### Changed
- NeoForge and Forge: listed for Minecraft 26.4.1 on CurseForge (the 26.4 jar runs on it unchanged).

### Fixed
- Forge 26.4: no more crash at startup on Forge 67.0.6 and newer (Forge removed the static ModLoadingContext.get(); the config screen now registers through the mod's own loading context).

## [1.9.1] - 2026-12-17

### Changed
- Listed for Minecraft 26.4.1 on CurseForge: the 26.4 jar runs on it unchanged (Fabric support 26.4.1 so far).

## [1.9.0] - 2026-12-14

### Added
- Fabric: every mod with a Mycel config has a settings button in Mod Menu, without an update of the mod. Until now its settings could only be changed with `/mycel set` or in the file. Mod Menu stays optional, and a mod's own Mod Menu screen is kept.
- Config screen: a button next to each setting puts it back to its default. Like every other change, it waits for Done.
- `Mycel.getConfigs()` lists the configs of all mods.

### Changed
- Config screen: names are cut where the space ends instead of after a number of letters, and hovering a cut name shows all of it. A tab with an invalid value is marked with `!`, so it is clear why Done is off.
- Tab completion in `/mycel get`, `set`, `reset` and `reload` only offers mods that have settings.

### Fixed
- `/mycel get`, `set`, `reset` and `reload` answered "No Mycel mod called ..." for mods that `/mycel mods` lists but that have no settings.

## [1.8.2] - 2026-12-11

### Added
- Forge support on Minecraft 26.4 (Forge 26.4-67.0.2).

## [1.8.1] - 2026-12-09

### Added
- NeoForge support on Minecraft 26.4 (NeoForge 26.4.0.0-beta).

## [1.8.0] - 2026-12-08

### Added
- Minecraft 26.4 support, on Fabric for now. Forge and NeoForge follow when they support 26.4. The jar is `mycel-26.4`.
- `Arguments` for command arguments and tab suggestions that work on every Minecraft line. On 26.4, commands may only use Minecraft's own argument types; Brigadier's `StringArgumentType.word()` and plain suggestion lambdas stop the server from starting.
- `CommandHelper.requires(level)` for operator checks that work on every line.
- `MycelConfig.edit(...)` runs several changes with one save, and `MycelConfig.tryReload()` says why a config file could not be read.
- `./gradlew build` checks the published universal jar itself: all loaders' metadata and services present, FastStats renamed, no module descriptors.

### Changed
- Tab completion in `/mycel config` never suggests the current value of a secret setting.
- "Reset all" in the config screen waits for Done, like every other change there.
- Turning `shareStats` or `shareErrors` off takes effect at once, without a restart and without one last send. Turning stats back on needs a restart.
- Config files keep entries Mycel does not know, and are only rewritten when something changed.
- On Fabric, packets registered after Mycel's entrypoint work without calling `FabricNetworking.flush()`. On Forge and NeoForge, a packet registered too late is logged as an error instead of silently not working.
- `BlockUtil.findNearbyBlock` returns the truly nearest match. Ties and diagonals could be off before.
- Long-running servers look for updates again when an operator joins, at most every 6 hours.

### Fixed
- `PlayerUtil.giveItem` and `InventoryUtil.insert` put items into armor slots when the inventory was full.
- `EntityReplacer` removed the old entity even when the replacement could not be spawned; it now keeps it and throws.
- Config: a file that was too big or could not be read was overwritten with defaults; a second broken file replaced the first backup; a failed save was never tried again; a failed migration or a newer file lost its content; numbers beyond the int range wrapped around instead of being clamped; `reload()` did not tell listeners; a broken file reset every live setting on reload.
- Config screen: switching tabs or resizing the window dropped unsaved changes, Done only saved the open tab, and long texts, spaces around texts and list entries with commas were changed just by pressing Done.
- Data files: two threads saving at once could mix their content, unserializable data threw instead of being reported, a file that could not be opened was overwritten by the next save, and a power cut could leave an empty file.
- `/mycel dump` uploads failed with "An unexpected error occurred" after leaving a world and joining one again, until the game was restarted. An upload that never arrived also no longer starts the 30-second wait.
- `/mycel dump` left shortened IPv6 addresses, other user folders, passwords, bearer tokens and Discord webhooks in the report.
- Settings that hold a password, token or webhook were readable by every player through `/mycel get`.
- An update document with a bad link could disconnect operators when they joined, and a server that answered slowly could hold a thread forever.
- A failing listener, scheduled task or packet handler is contained also when it fails with an error like `NoSuchMethodError`, and logged with its stack trace (repeats once a minute).
- A stopping server interrupted background saves; it now waits for them.
- Players could make a server remember any number of made-up language codes; a broken placeholder number in a language file crashed the message.
- Scheduled tasks: a task cancelled by another one in the same tick still ran, and a huge delay ran at once.
- `EntityUtil.getNearbyEntities` with an endless radius could hang a server; it is clamped to 1024 blocks.
- `/mycel` printed nothing for players when the `sendCommandFeedback` game rule was off.
- Update check: `beta10` counted as older than `beta9`, and build metadata such as `+26.3` as newer.

## [1.7.0] - 2026-11-19

### Added
- `ModLang`: a mod's messages in each player's own language, also on dedicated servers. It reads the mod's `assets/<modid>/lang/*.json` on the server and picks the language of the player's client (then the same language family, then English), so server-side mods can talk to every player in their language.
- The config screen shows translated setting names and descriptions when a mod ships `<modid>.config.<key>` and `<modid>.config.<key>.desc`; names otherwise read as words ("Ball size limit" instead of "ballSizeLimit") and the description shows when you hover the name.
- Mycel's own screens (the stats question and the config screen) in English, German, Spanish, French, Dutch, Brazilian Portuguese, Russian, Polish, Italian, Japanese and Simplified Chinese.

### Fixed
- Mods using Mycel crashed on NeoForge with "Registry is already frozen" when another mod bundles Fabric's loader classes, such as Snow! Real Magic (which ships Forgified Fabric Loader) or mods run through Sinytra Connector. Mycel took the game for Fabric; it now checks for NeoForge and Forge first.

## [1.6.1] - 2026-11-04

### Fixed
- Forge could not load Mycel 1.6.0 ("Package dev.faststats.internal not found in module"): the bundled FastStats brought its own module description, which no longer matched. Fabric and NeoForge were not affected.

## [1.6.0] - 2026-11-04

### Changed
- A new look for every chat message from Mycel and the mods built on it: `Mycel » message`, with the mod's name in bold bright red and a grey `»`; off-white text, green for success, amber warnings and rose errors. Custom colors throughout, no check or cross symbols.
- `/mycel help` commands can be clicked to type them, `/mycel mods` names show their id and open their settings when clicked, and buttons like Upload, Open and Copy link are plain underlined labels.
- Clearer wording everywhere, and "Did you mean ...?" when a setting name has a typo.
- `/mycel` on its own shows the help. Help and `/mycel info` show `Using Mycel 1.6.0 (Up to date)` on their own line, or the version you can update to; rows under a header start with a grey `›`.
- Update notices on join list one row per mod: `› Better Pets  1.2.1 → 1.2.2`, and `/mycel mods` shows updates the same way.

### Added
- Optional anonymous stats and error reports through FastStats, so we can see which MyCelium mods are used together, with which settings, and fix errors we would never hear about. Players are asked once on a screen at first start; dedicated servers send unless `shareStats` is false in `config/mycel.json` (nothing is sent on a server's very first start). Error reports only include errors that pass through MyCelium code, with user folder names and IP addresses removed. Details: https://wiki.mycelium-gg.org/privacy#mycel-stats
- `ModStats` (`my.celium.org.stats`): mods can send anonymous stats to their own FastStats project through the FastStats copy inside Mycel, with no FastStats dependency of their own, on every Minecraft line, under Mycel's consent. Numbers, strings, lists, maps, usage counters, named counter maps (`counters(id)` + `count(id, key)`) and error reports for the mod's package.
- `TextUtil.button`, `suggest`, `link` and `copy` for clickable labels in the shared style, and `TextUtil.ok(Object...)` / `note(Object...)`.

## [1.5.2] - 2026-11-02

### Fixed

- The config screen crashed when a mod had a setting with a fixed list of
  choices (an enum value). Those settings now show as a button that cycles
  through the choices.
- On/off settings in the config screen showed OFF when the screen opened, even
  when they were on. Saving kept the right value; only the label was wrong.

### Changed

- Built against the newest loaders: NeoForge 26.3.0.101 (the first stable
  NeoForge for 26.3) and 26.1.2.126, Forge 66.1.2 and Fabric API 0.165.0.

## [1.5.1] - 2026-10-28

### Fixed

- JitPack builds for 26.2 and 26.1 (`<version>-26.2`, `<version>-26.1`)
  contained the 26.3 jar. The CurseForge and GitHub downloads of
  1.5.0 were right; only JitPack (for mod developers) was affected, so use
  1.5.1 there.

## [1.5.0] - 2026-10-28

### Added

- Minecraft 26.2 and 26.1 support (26.1, 26.1.1 and 26.1.2). Every release now
  ships one universal jar (Fabric + Forge + NeoForge) per Minecraft line:
  `mycel-26.3`, `mycel-26.2` and `mycel-26.1`. On JitPack the older lines are
  `com.github.MyCelium-GG:MyCel-Lib:<version>-26.2` and `...:<version>-26.1`.
  The API is the same on every version.
- `MycelScreens.open(screen)` / `MycelScreens.current()`: switch and read the
  current screen on every supported version (26.2 moved this from `Minecraft`
  to `Minecraft.gui`). Mods that use them instead of vanilla build for 26.1
  too.
- `./gradlew build -Pmc=26.2` (or `-Pmc=26.1`) builds for an older line (see
  "Other Minecraft versions" in the README).

### Changed

- CurseForge file names now include the Minecraft version, e.g.
  "Mycel 1.5.0 (Fabric, Forge, NeoForge, 26.2)".

## [1.4.1] - 2026-10-26

### Changed

- The API docs at https://api.mycelium-gg.org now describe every public
  class and method, with every parameter, return value and exception, plus
  examples for networking, events, the scheduler, commands, chat messages
  and translations.
- No behavior changes: mods built against 1.4.0 work unchanged.

## [1.4.0] - 2026-10-25

### Added

- API docs at https://api.mycelium-gg.org (standard Javadoc, rebuilt for
  every release). Mycel now promises semantic versioning for everything
  shown there; `my.celium.org.internal` stays private.
- `MycelDataFile`: a mod's own JSON data file with atomic writes and a size
  cap. A file that cannot be read is kept as `<name>.broken` instead of being
  overwritten by the next save. `inConfigDir`, `inWorld` (saved with the world)
  and `at`; typed `read(type, fallback)` / `write(value)` through Gson.
- `MycelTesting.useConfigDir(dir)` for headless unit tests, replacing the
  hand-written `PlatformService` stubs and `internal.PlatformHolder` calls.
- `MycelNetwork.canSend(player, packet)` and, on the client,
  `canSendToServer(packet)`: whether the other side has the channel. All
  senders, `sendToServer` included, now skip a peer without it instead of
  sending a packet NeoForge would reject.
- `MycelRegistry.registerWithKey(name, key -> ...)` and `key(name)`, for
  items and blocks, whose properties need `setId(key)` on Minecraft 26.x.
- Update notices in game: `/mycel mods` marks mods with an update (`↑ 1.2.0`),
  and operators (or the singleplayer host) get one chat line per session
  listing them. New `notifyOpsOfUpdates` flag in `mycel.json` (default `true`).

### Fixed

- Fabric: a serverbound packet registered through `MycelNetwork` crashed the
  client with "already registered" once both `FabricNetworking.flush()` and
  `flushClient()` ran.
- NeoForge: packet channels were registered as required, so a player with a
  Mycel mod could not join a server without it (and the other way round).
  They are optional now, and senders skip players without the channel.
- Forge: every `MycelNetwork` send kicked the receiving player ("cannot be
  cast to ForgePayload"): payloads went out as plain vanilla packets, which
  Forge's channel refuses to encode. They now go through the channel.
- Forge: Mycel's channel is optional too. With packets in both directions the
  channel was built twice, so every packet was handled twice.
- The update checker kept using a closed thread pool after leaving a
  singleplayer world, so later checks silently failed.

### Deprecated

- `InventoryUtil.holdOne`: it only ever reported whether a match exists and
  never moved anything into the hand. Use `findSlot`. Removed in 2.0.

## [1.3.1] - 2026-10-23

### Added

- `/mycel dump` (op level 2, or the singleplayer host): one support report
  with versions, every loaded mod, each Mycel mod's config and the tail of
  `logs/latest.log`. `/mycel dump` previews what is shared; `/mycel dump
  confirm` saves it to `mycel-dumps/`, uploads it to pastes.dev and replies
  with a `https://dumps.mycelium-gg.org/<key>` link. IP addresses, tokens and
  the OS home folder are removed first. New `allowDumpUploads` flag in
  `mycel.json` (default `true`) keeps dumps local when off.
- `TextUtil.voice(tag)` returns a `ChatVoice`: the shared message kit
  (`ok`, `fail`, `note`, `caution`, `header`) with a mod's own `Tag ›` prefix.
  `TextUtil.msg(parts...)` joins strings and components.
- `MycelTheme` (client): the wiki theme as ARGB for screens and HUD text, plus
  `panel()`, `colored()` and `fit()`.
- `PlatformService.loadedMods()` / `gameDir()` and `Mycel.getLoadedMods()`.
- `TextUtil.BRIGHT` (white) and `TextUtil.tone(ChatFormatting)`.

### Changed

- Chat colors now come only from the MyCelium wiki's dark theme: `ACCENT`
  is wiki blue `#79B8FF`, `SUCCESS` `#7EE787`, `WARN` `#FFA657`, `INFO`
  `#D2A8FF`, `FAINT` `#8B949E`, `ERROR` the wiki red `#EF5350`. The made-up
  light-red/rose/amber tones are gone.
- `TextUtil.colored(Component, ChatFormatting)` is deprecated and maps legacy
  colors to the nearest wiki tone.

### Fixed

- `CommandHelper.failure()` no longer lets vanilla paint uncolored parts
  legacy red (`§c`); they use the wiki body color.
- Config screen text boxes use the wiki body/error colors instead of
  `#E0E0E0` / legacy `#FF5555`.

## [1.3.0] - 2026-10-19

### Changed

- Chat messages use the MyCelium wiki palette: wiki red (`#EF5350`) brand,
  light-red keys and names, the wiki's text/muted greys. `TextUtil` constants
  keep their names, so dependent mods pick it up without code changes.
- Cleaner `/mycel` layout: single replies start with a bold `Mycel ›` tag;
  lists tag only their header and indent the rows below (new
  `TextUtil.item()`, `TextUtil.detail()`, `TextUtil.header(title, detail)`).
  `MycelDiagnostics.modLine()`/`configLine()` now return untagged rows.
- `CommandHelper.failure()` uses vanilla's failure channel, so errors still
  show when `sendCommandFeedback` is off.
- `/mycel` output uses plain separators (`·`, `›`, `→`) instead of em-dashes.
- Mycel checks for its own updates through the MyCelium wiki.

### Fixed

- Mods registered before `Mycel.initialize()` were never update-checked.
- The update checker now refuses oversized responses while reading instead of
  after buffering the whole body, and reuses one HTTP client.
- Update-available log line no longer prints the URL twice.

## [1.2.1] - 2026-10-06

### Fixed

- JitPack now builds with an installed Gradle (via SDKMAN) instead of the
  Gradle wrapper jar, which JitPack's current image fails to open.
  No API changes since 1.2.0; depend on this version for reliable resolves.

## [1.2.0] - 2026-10-06

### Added

- Live config editing from chat: `/mycel get <mod> [key]`,
  `/mycel set <mod> <key> <value>`, `/mycel reset <mod> [key]`,
  plus `/mycel help`. Viewing works for everyone; changing needs operator
  permission (level 2). Values are validated exactly like the config screen
  (ranges, enum names, booleans, comma-separated lists) with tab-completion
  for mod ids, keys, and boolean/enum values.
- Shared hex message palette in `TextUtil` (teal headers, violet names,
  green confirmations, red errors) behind a `[Mycel]` prefix, used by all
  `/mycel` output.
- New `ConfigStrings` helper: config-value lookup by path (`key` or
  `category.key`), display strings, constraint hints, and validated
  `parseAndSet()` for every value kind; `MycelConfig.find()` delegates to it.
- Styled diagnostics in `MycelDiagnostics` (`headerLine()`, `modLine()`,
  `configLine()`); `CommandHelper` keeps component formatting and gains a
  `failure()` helper.

## [1.1.0] - 2026-10-04

### Added

- Universal jar: one download for Fabric, Forge, and NeoForge alike.
- Runtime service selection for platform specifics.
