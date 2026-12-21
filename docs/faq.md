---
title: FAQ
nav_order: 10
---

# FAQ

## Is Retromod safe?

Retromod is open source, runs inside Minecraft, and is offline by default. Runtime transforms stay inside the selected game directory. On Forge and NeoForge, Retromod leaves your mod jars unchanged and keeps translated copies in `retromod-cache/translated/`. On Fabric and Quilt, and when `write_translated_jars` is `true`, original mod jars are kept in `retromod-input/processed/`, `mods/retromod-backups/`, or the game-directory `retromod-backups/` health-recovery folder. The standalone CLI can also read and write paths you explicitly give it.

It does rewrite third-party bytecode. Use mods from sources you trust, back up important worlds yourself, and test save-affecting mods in a copied instance first. Retromod's jar backup is not a world backup and it does not sandbox a mod after launch.

## Does it need internet access?

No. Normal transformation, caching, and verification are local. The native-version lookup is off by default and only queries Modrinth after `check_for_native_versions` or `-Dretromod.checkForNativeVersions=true` opts in. CLI `archive download` and `archive preload` use loader Maven repositories only after a prompt, unless you explicitly pass `--yes`.

## Which versions work?

Retromod runs on Minecraft 1.20 through 26.4.1 on Fabric, Quilt, and Forge, and 1.20.1 through 26.4.1 on NeoForge. Source support depends on the loader:

- Fabric: 1.14.4+
- Quilt: 1.18.2+
- NeoForge: 1.20.1+
- Forge: 1.12.2+

Coverage before 1.16.5 is experimental.

These are source-version floors, not host artifacts. Published host jars cover Fabric and Quilt 1.20 through 26.4.1, Forge 1.20 through 26.4.1, and NeoForge 1.20.1 through 26.4.1. Quilt uses the shared Fabric artifact.

Pre-26.1 Fabric hosts use targeted intermediary bridges instead of the full intermediary-to-Mojang remap. Common old text, entity, material, identifier, model, and entity-type migrations are covered, but redesigned APIs can still require a manual port.

## Does it work on servers?

Yes. Install Retromod on every side that loads transformed code. Clients do not need it for a genuinely server-only mod.

Paper, Spigot, Bukkit, and Purpur plugins are not supported. Retromod targets Fabric, Quilt, NeoForge, and Forge mods.

## Does it work with modpacks?

Yes. On Forge and NeoForge, a pack can ship its old mods in `mods/` next to Retromod. Each player's first launch translates them and asks for one restart. Keep old Fabric and Quilt mods in `retromod-input/` so Retromod can process them before the loader's version check. For repeatable distribution, prepare the pack with the CLI.

## Does Retromod change the jars in my mods folder?

Not on Forge and NeoForge, unless you ask it to. Retromod translates old jars into `retromod-cache/translated/` and gives the loader those copies, while the files in `mods/` stay byte for byte the same. Set `write_translated_jars` to `true` to have it write translated jars into `mods/` instead, as earlier versions did.

Fabric and Quilt still use `retromod-input/`. Fabric resolves every jar in `mods/` before any mod runs, so Retromod cannot swap a jar there in the same way.

## Can I share a translated mod?

Yes, with limits. `java -jar retromod-1.4.0-snapshot.7-cli.jar export <game-dir>` copies translations out of a Forge or NeoForge game's cache to `retromod-output/mods/`. A jar translated for NeoForge on 1.21.1 only fits NeoForge on 1.21.1. The jar carries most of the Retromod code it calls. The game you share it with still needs Retromod for that loader and version when the mod uses Forge `SimpleChannel` networking, the old Fabric API that Retromod rebuilds on 26.x, or another bridge listed under [Running a Translated Jar Without Retromod]({{ '/cli' | relative_url }}#running-a-translated-jar-without-retromod). Sharing the original jar is usually simpler, since Retromod on the other game translates it there.

## What happens to dependencies?

Retromod relaxes stale version ranges when it knows the dependency can be bridged. It does not invent a missing library. Install required dependencies unless Retromod provides a documented polyfill.

## Can I run an old Forge mod on NeoForge?

Sometimes. Retromod bridges common 1.20.1 Forge registration, event-bus, config, menu, capability, and custom registry paths, and it carries `SimpleChannel` messages as NeoForge payloads. It is not a complete Forge runtime. Mods that rely on data generation, rendering internals, code-registered enchantments, or other deep Forge systems are still safer on a matching Forge host.

## Can Retromod repair Mixins automatically?

For a narrow, proven subset. At game launch Retromod indexes the installed Minecraft classes. The CLI gets the same target facts from `--mc-jar <target.jar>`. It can repair unique parameter-addition changes, selected zero-capture or exact-prefix handlers, and MixinExtras value modifiers that capture every old target argument. It can also move a one-target, accessor-only Mixin when every accessor has an exact owner-scoped redirect to the same destination field.

It refuses mixed-purpose Mixins, unmatched companion accessors, ambiguous overloads or owners, constructors, conflicting field moves, descriptor changes, partial captures, reordered or removed parameters, return-type changes, semantic local captures, and unsafe annotations. A moved setter receives `@Mutable` only when its shim explicitly marks that exact destination.

The accessor owner move accepts `remap = false` only because an exact shim redirect proves both owners. Other automatic signature repairs refuse every relevant `remap = false` scope.

Curated adapters cover a few semantic migrations. Other save, worldgen, renderer, or networking changes still need a real bridge and feature testing.

## Should Minecraft 26.2 and newer use OpenGL or Vulkan?

Use OpenGL for translated mods. Old rendering code often assumes OpenGL, and Minecraft still marks Vulkan as experimental. Retromod selects OpenGL automatically unless you already chose a backend.

## Does it work with OptiFine, Sodium, Iris, or Create?

Simple integrations may work, but renderer replacements and deep coremods are the hardest category and often cannot be translated. Check [Mods That Can't Be Translated]({{ '/incompatible-mods' | relative_url }}) and the [compatibility database]({{ '/compatdb' | relative_url }}).

## If Retromod rebuilds the old loader, why can't it run any mod?

The loader is only a small part of what a mod uses. Most of a mod's calls go to Minecraft itself, and each Minecraft release renames, reshapes, or removes hundreds of classes and members. Retromod repairs those one change at a time, and each repair is checked against the real game. A mod that touches more changed code needs more repairs before it starts, and a repair cannot bring back a system Minecraft replaced outright.

Create shows both limits. In a test of Create 6.0.10 for NeoForge 1.21.1 on NeoForge 26.3, Create and the libraries it bundles named 118 classes and 465 members that 26.3 removed or reshaped, and 56 of their mixin targets no longer matched. Retromod now repairs the shared problems that test found, such as bundled libraries, client-only methods on dedicated servers, and removed data generation classes. The remaining changes surface one at a time as the game reaches them.

The renderer is the part a translation cannot cover. Create draws its machines with Flywheel, its own OpenGL engine that hooks into Minecraft's world renderer. Minecraft 26.3 replaced that renderer with render passes and added a Vulkan option with no OpenGL at all, so the hooks Flywheel needs no longer exist. Running it needs a new Flywheel backend written for the 26.3 renderer, which is a port by the mod's authors.

## What does a modified-build warning mean?

The running classes do not match the embedded release hash. That can be a legitimate local build or fork. Compare the jar's SHA-256 with the value on the official download page if the change was unexpected. See [Authenticity]({{ '/authenticity' | relative_url }}).

## Where are my files written?

On Forge and NeoForge, translated mods live in `retromod-cache/translated/<loader>/<version>/`. Retromod also uses `retromod-cache/runtime/` for its own extracted code and `retromod-cache/serve/` on Forge and on NeoForge 1.20.1. On every loader, Retromod stages translation work in `retromod-cache/work/` instead of the system temp folder. Each launch works in its own folder there, named after its process id. An empty one can stay after the game closes, and the next start removes it. The file picker remembers its last folder in `retromod-cache/file-picker.properties`. `export` writes to `retromod-output/mods/`. Runtime inputs and originals use `retromod-input/`, `retromod-input/processed/`, `mods/retromod-backups/`, and the game-directory `retromod-backups/` health-recovery folder. Staged resource packs use `retromod-input/resourcepacks/`, then successful output moves to `resourcepacks/`. Staged data packs use `retromod-input/datapacks/`, with successful output in `retromod-output/datapacks/` for you to copy into a world. Successful pack sources move into the matching input folder's `processed/` subfolder.

Generated reports use `config/retromod/verify-reports/`. The normal AOT cache is `config/retromod/aot-cache/`. Full AOT state uses `retromod-cache/full-aot/`. API archives use `config/retromod/api-archive/`. CLI `transform` output defaults to a sibling jar, `batch` uses an input-folder `retromod-output/`, and `aot` uses the normal AOT cache unless you choose `--output`. The CLI initializes the standard input and backup folders in its current working directory.

## Can I use Retromod commercially?

Yes. Retromod uses the MIT license. You still need to follow the licenses of Minecraft, the loader, and every mod in your pack.

## Can I contribute?

Yes. Mapping fixes and focused redirects are good first changes. See [Contributing]({{ '/contributing' | relative_url }}).
