---
title: Mods That Can't Be Translated
nav_order: 14
---

# Mods That Can't Be Translated

Retromod can redirect renamed bytecode and provide small compatibility bridges. It cannot recreate a subsystem that Minecraft or a loader completely redesigned.

## Usually Out of Scope

- Native JNI or JNA code tied to a specific game ABI
- Custom rendering engines and shader pipelines
- Coremods with their own bytecode transformers
- Modified or proprietary mixin frameworks
- Direct GPU buffer and command manipulation
- Features built around deleted worldgen, registry, or rendering models

These need a manual port from the mod author.

## Common Examples

| Mod or family | Main reason |
|---|---|
| Code that builds vanilla features on Minecraft 26.3 | 26.3 removed the worldgen configuration classes, so code that constructs `Feature.TREE`, `OreConfiguration`, or another vanilla feature configuration has nothing to bind to. A mod's own feature types and its worldgen data are converted |
| Custom beds and signs on Minecraft 26.3 | 26.3 removed `BedItem` and `SignItem`, finishing the move to data-driven items. Tools that extend the removed `AxeItem`, `HoeItem`, or `ShovelItem` are rebuilt on item components |
| Create and Flywheel | Flywheel draws with its own OpenGL engine inside Minecraft's world renderer, which 26.3 replaced with render passes and a Vulkan option. Create 6 for 1.21.1 also uses hundreds of classes and members that 26.3 removed or reshaped |
| Custom block sounds on Minecraft 26.4 | 26.4 made block sounds a data-driven registry and removed `SoundType`. Retromod maps the vanilla sound types to their sets, but a mod's own sound type has no registry entry, so its blocks keep the sounds their properties already had, stone for new properties and wood for a door, sign or other wood or set type, unless all five of its sounds match a vanilla set. A block that overrides `getSoundType` plays its properties' sounds, and NeoForge mods that use `DeferredSoundType` do not load |
| Custom fluids on Minecraft 26.4 | 26.4 builds each fluid from properties passed to its constructor instead of methods the fluid overrides, so a mod's own fluids do not load |
| Custom dispenser behaviors on Minecraft 26.4 | 26.4 removed the item dispenser behavior API, including `DispenserBlock.registerBehavior` and `DefaultDispenseItemBehavior`, and reads an item's behaviors from a data component. Old mods that register their own dispenser behaviors do not load on 26.4 yet |
| NeoForge client setup on NeoForge 26.4 | NeoForge 26.4 replaced its client registration events, such as menu screens, entity renderers, and particle providers, with client registries, and `FluidType` with new fluid properties. Old NeoForge mods that register through them do not load on NeoForge 26.4 yet |
| OptiFine | Proprietary coremod and renderer replacement |
| VIC's Modern Warfare 1.12.2 | An FML core plugin rewrites the 1.12.2 camera, player model, and held-item renderers. Modern loaders never run core plugins, and those renderer classes no longer exist |
| Veil and Veil-based mods | Custom rendering and post-processing pipeline |
| Shimmer | Its bloom and colored lights hook the 1.20.1 OpenGL shader programs, post chains, render targets, and chunk vertex data, which later versions replaced with render pipelines. On 26.x it loads and writes its config, but draws no effects |
| Sodium, Iris, Embeddium | Version-specific renderer mixins. Partial loading may still happen |
| Chat Bubbles 1.0.1 | Replaces the deleted player renderer and injects into a removed chat listener. It can reach the menu, but bubbles need a manual renderer port |
| Applied Energistics 2 | Broad networking, storage, and platform integration |
| Tinkers' Construct | Version-specific material, data, and rendering systems |
| IndustrialCraft and older Thaumcraft | Deep integration with deleted game systems |
| CoFH and Thermal across the 1.20.1 to 1.21 enchantment change | Custom enchantment subclasses and eager enchantment registration target a system that became final and data-driven |

This list describes broad compatibility, not a judgment about those projects.

## Minecraft 26.3 Worldgen and Items

26.3 deleted most of the worldgen configuration system rather than moving it. `FeatureConfiguration`
and its roughly forty subclasses, `ConfiguredFeature`, `SurfaceSystem`, `BlockStateProviderType`,
`PlacementModifierType`, and the carver configuration classes are gone. Retromod converts a mod's
worldgen data to the 26.3 format, keeps the mod's own feature types working, and follows the rename
of `SurfaceRules` to `MaterialRules`. Code that constructs vanilla features itself, such as
`Feature.TREE` with a `TreeConfiguration` or an `OreConfiguration`, has no successor to redirect to
and still needs a port. A code-built biome that uses them falls back to a plain biome.

Some neighbours only moved and are handled automatically: `DensityFunction` and `DensityFunctions`
are now in `world/level/levelgen/densityfunction/`, and `RegistryCodecs` and `HolderSetCodec` are in
`core/registries/codec/`.

26.3 also finished the data-driven item migration by removing `AxeItem`, `HoeItem`, `ShovelItem`,
`BedItem`, and `SignItem`. `PickaxeItem` and `SwordItem` had already gone in an earlier version.
Retromod rebuilds old tools and armor on item components, so a tool that extends one of the removed
tool classes keeps working. Beds and signs that extend `BedItem` or `SignItem` still need porting.

## Large Version Jumps

Minecraft 1.13's flattening replaced major block, item, command, and registry APIs. Retromod runs the lifecycle and event bus of 1.12.2 Forge mods and registers their blocks and items, so some simple content mods load. 1.12 world generation, commands, GUIs, fluids, and networking are inactive stand-ins, so most larger 1.12.2 mods still need a real port.

Old Forge mods on modern NeoForge face another large API migration. Retromod bridges common 1.20.1 Forge registration, event-bus, networking, config, menu, capability, and custom registry paths. This is partial compatibility, not a complete Forge runtime. Data generation, rendering internals, or other deep Forge internals can still need a manual port. Use a Forge host when a mod depends heavily on those systems.

Forge 1.21 also uses Mojang member names at runtime. Retromod can decode older SRG references and bridge the earlier networking surface. Minecraft 1.21 made enchantments data-driven, and Retromod rebuilds an enchantment a Forge or NeoForge mod defines in code as data with its levels, costs, and flags. What the old class did in code, such as `doPostAttack`, does not run, so an enchantment whose effect lives there still needs a port.

Fabric mods use intermediary names. On 26.1 and newer hosts, Retromod maps that namespace to Mojang names before applying later repairs. On pre-26.1 Fabric hosts, that global remap must stay off because the runtime is still intermediary-named. Retromod has curated intermediary bridges for common old text, entity, material, identifier, model, and entity-type changes, including real 1.16.5 to 1.20.1 launch coverage. It is not a complete translation of every redesigned pre-26 API.

## Mixins

A mixin can survive a class or method rename. With an exact target Minecraft jar, Retromod can also repair a uniquely proven method change when parameters were only added in a safe shape. It can repair selected zero-capture injections and exact-prefix captures without guessing.

Retromod also accepts a host change the handler never observes: a trailing parameter it does not read that was added or removed, a gained return value, or a target that became static. It refuses ambiguous overloads, constructors, reordered parameters, removed parameters the handler reads, return-type changes it depends on, semantic local captures, unsafe parameter annotations, and `remap = false` scopes. A target whose body or local-variable layout was redesigned normally needs a manual port.

Retromod may disable one known-broken handler so the rest of a mod can load. That means the mod is usable with a missing feature, not fully compatible.

FastQuit 3.0.0 is not currently claimed compatible with Minecraft 26.2. Its level-storage mixin spans save methods whose parameters and meaning changed. Rewriting only its shadow declarations would risk save behavior, so Retromod leaves this case for a tested semantic bridge.

## Check Before Deciding

Look in the [compatibility database]({{ '/compatdb' | relative_url }}) and test the exact mod version. Some lighter addons work even when their larger ecosystem does not.

If a listed mod works for you, submit a compatibility report with the versions, loader, and features tested.
