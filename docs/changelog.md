---
title: Changelog
nav_order: 15
description: "Highlights from Retromod releases."
---

# Changelog

This page keeps the release history readable. The [full technical changelog](https://github.com/Bownlux/Retromod/blob/main/CHANGELOG.md) lists every fix and regression test.

## 1.4.0 Snapshot Line

### Snapshot 9, unreleased

- Keeps more mods built for 26.1 working on 26.4 on every loader, by pointing their calls to removed members at rebuilt ones while a mod's own overrides of those members still run. Of 98 top Fabric mods built only for 26.1 that carry code of their own, 60 now link fully on 26.4.1, up from 26 in snapshot 8. Of 35 top NeoForge mods, 18 do, up from 7 (link surveys, December 31, 2026).
- Restores the old fuel table and fuel events for Fabric mods on 26.3 and newer.
- Restores the old flat world preset, entity loading from saved data, font ids, per-axis block walk and command argument constructors on every loader.
- Keeps old mods that ask for the bootstrap registration lookup working on 26.4 when the call comes after the registries froze.
- Fixes ResourcefulLib, rrls and Patchouli references that Retromod itself had broken on 26.4, and prevents a crash with the narrator on in old centered icon buttons.
- Keeps every class of a mod whose class names differ only in letter case on macOS and Windows, where one used to overwrite the other during translation.
- Keeps 26.1 Fabric mods that use the level extraction callbacks starting on 26.2 and newer.
- Gives old classes the interface methods 26.2 and 26.3 made abstract, such as DFU's boolean methods and `Axis.rotate`, so they no longer fail with `AbstractMethodError`.
- Routes old uses of game members 26.3 and 26.4 made private or static, such as `Entity.invulnerableTime`, to forms the game allows.
- Unseals `Holder` for Fabric mods translated with the CLI, as in-game translation already did.
- Fixes Retromod's own rebuilt density, particle and culling helpers on 26.4.1.
- Answers old GLFW key names and scancodes and shows tinyfd's file, folder and message dialogs through SDL on 26.3 and newer, and lands old keypad divide and subtract, world and menu keybinds on their keys there.
- Gives old tabs, sprite sets, enum command arguments and advancement screens the methods 26.2 to 26.4 made required, and rebuilds 26.1's full-width tab bar on 26.4.
- Repairs old calls to word-wrapped text, component patches, sign screens, item layer quads, quad material constructors, entity types and configured features that 26.2 and 26.3 reshaped.
- Fixes mods that pass a Retromod helper to a library jar they bundle, which stopped with `NoSuchMethodError`.
- Fixes Sound Physics Remastered failing on every sound on Fabric and NeoForge 26.4.1.
- Keeps more mixins of 26.1 mods working: HUD, screen and slime hooks on 26.2 and newer, sleeping position, block breaking and vine hooks on 26.3 and newer, and level rendering and Fabric furnace hooks on 26.4 and newer.
- Keeps an old keybind with no default key unbound on 26.3 and newer.
- Bridges more moved calls, such as 26.3's chat listener and overlay pause check and NeoForge's HUD heights.
- Repairs mixins whose code reaches a required library mod, such as Zoomify's HUD hook with YetAnotherConfigLib, once that library is installed.
- Relaxes Forge and NeoForge dependencies written as inline arrays, which NeoForge 26.4.1 refused after translation.

Some rebuilt members are close substitutes rather than exact ones. A rebuilt fuel builder cannot list or remove vanilla fuels, and Forge and NeoForge mods that use the old fuel table are not covered yet. Mods built for 26.2 or 26.3 and old render calls are not covered yet. For a Forge or NeoForge target, the CLI needs the loader's patched client as `--mc-jar` for the rebuilt members. A Forge or NeoForge mod that implements `Holder` itself still fails on hosts that seal it. Other GLFW calls, such as input callbacks, cursors, joysticks, the clipboard and window calls, and tinyfd's other calls still fail on 26.3 and newer. A subclass's own drawing on 26.1's tab bar does not run on 26.4, and MoreCulling still does not link on 26.4.1. Stonecutter, loom and creative tab mixins that read removed fields are still refused on 26.4. Krypton's own encryption and e4mc's login shortcuts stay off on 26.4, which replaced the login key exchange. With `write_translated_jars` set to true, Forge and NeoForge do not translate a mod again when its required library arrives later.

### Snapshot 8, December 21, 2026

- Keeps most mods built for 26.3 working on 26.4 and 26.4.1 without an update, on Fabric, Quilt and NeoForge. Of the 400 most downloaded 26.3 mods per loader on Modrinth, 389 Fabric and 375 NeoForge mods now link on 26.4.1 as fully as on 26.3, up from 198 and 195, and 16 more NeoForge mods differ only in data generation code.
- Translates NeoForge mods built for 26.3 that name a prerelease Minecraft range or only their own version, such as Balm, Waystones and Jade.
- Rebuilds what 26.4 removed or sealed for those mods: render passes and pipelines, NeoForge's client registration events and fluid types, the item dispenser API, command arguments and suggestions, and many screen, sound, fluid and world members.
- Keeps a mod's own fluids, old text fields, sign and merchant screens, list entries, commands and rule tests working on 26.4.
- Translates 26.3 mods that already claim 26.4 support, such as Particle Rain, Carry On and Ecologics, when they use something 26.4 removed.
- Translates mods built for both Forge and NeoForge, such as Collective, as NeoForge mods on NeoForge, without touching their Forge code.
- Keeps TerraBlender's registry hook, old item command arguments, ViaFabricPlus's command check, Polytone's dye color and block sound changes, and NeoForge 26.3's scroll panels, HUD layers and creative tab pages working on 26.4.
- Translates SkyBlocker, whose bundled library lists one file twice.
- Keeps more mixins of mods built for 26.3 applying on 26.4, including GUI hooks, command registration, TerraBlender, Alternate Current, FancyMenu and chat mods.
- Keeps old biome editing, map caches and fluid placement checks working as before on 26.4, which changed what these names mean without renaming them.
- Fixes render stand-ins that named 26.2's types in mods translated for 26.3.
- Keeps mods built for 26.3 that wrap their own OpenGL textures, register particles, or reload textures in the background working on 26.4.
- Lets old Fabric mods read loot tables through the old loot manager on 26.x.
- Serves more of old Fabric API on Fabric 26.3 and 26.4, including loot hooks, resource conditions, reload listeners, the transfer API, biome modifications, screen input callbacks and the old v0 modules.
- Makes the game translate each mod with its own version chain, as the CLI does, so mods built for 26.3 no longer get rewrites meant for much older mods.
- Fixes a 26.4 crash on the first frame with Bobby, and keeps more 26.3 mixins applying on 26.4, including tooltip hooks and command hooks on `Commands.performCommand`.
- Fixes 26.4 load failures where Java rejected a translated class, in command arguments, world generation and system information code, which stopped Carpet's worlds from loading.
- Fixes Polytone's block set reload, Biomes O' Plenty's blocks and Jade's data reloading on 26.4, and a REI settings screen on 26.1 and newer.
- Restores the command event hooks of Balm, CraterLib and Architectury and the `/locate` hooks of Repurposed Structures, Moogs Structure Lib and YUNG's structure mods on 26.4.
- Keeps more 26.3 hooks working on 26.4, including Flashback's chunk rendering hook and the NeoForge tooltip hooks of GlitchCore and Iceberg, and fits old Yarn mods' call-wrapping mixins to calls that gained parameters.
- Fixes Polytone block set names and old oshi platform checks on 26.4, and keeps vanilla clouds hidden under Better Clouds' clouds there.
- Restores the command source for old NeoForge command listeners on NeoForge 26.4, and Collective's client hooks for Fabric 1.20.1 and 1.21.1 on 26.3 and 26.4.
- Restores old mixin hooks on methods 26.4 moved to another class, such as those of MiniHUD, Tweakeroo, Litematica and Nerb, and Silk's client commands.
- Keeps more old mixin hooks working: Yarn selectors keep their refmap names on Fabric, Forge and NeoForge, and call wraps with MixinExtras sugar follow calls that gained parameters.
- Adds Minecraft 26.4.1 for Fabric, Quilt, Forge and NeoForge, and Forge 26.4.
- Runs old Forge mods on Forge 26.4 and 26.4.1, including their entity renderers, particles, fluids and config screens, and shows the Retromod title screen button there.
- Translates old mods for NeoForge 26.4.0.34 and later builds and for NeoForge 26.4.1, where earlier builds of this snapshot covered only NeoForge 26.4.0.0.
- Translates Forge and NeoForge mods pinned to an older patch of the running release, such as 26.4 on 26.4.1, and repairs translated mods that send game rule changes the 26.4 way.
- Adds `batch --game-registration` to compare the game's translation with the CLI's.

Mods that build 26.3's GL samplers or patch the old login handshake still need an update for 26.4. Dye colors an old mod changes are not drawn by 26.4's own renderers. Mixins whose target 26.4 removed outright, such as old container slot hooks, stay inactive. On NeoForge 26.4.0.34 and later, data generation and `Entity.revive()` still fail, so Curios and Traveler's Backpack for Forge fail when a player respawns there. Rendering engines stay on the list of mods that cannot be translated.

### Snapshot 7, December 9, 2026

- Adds Minecraft 26.4 for Fabric, Quilt and NeoForge, and carries mods built for 26.3 and older across the main 26.4 changes. Forge has no 26.4 build yet.
- Offers to load the mods Retromod just translated into the running game instead of restarting, when Hotwire is installed on Fabric.
- Leaves Fabric mods alone when they list the running Minecraft version among several.
- Answers more single members that kept otherwise working mods from loading on NeoForge and Forge 1.20.5 to 1.21.11 and on 26.x, including registry holder lookups, structure, file and chat calls, option enums, the old pack metadata read and jigsaw assembly, and stops the old screen background call from drawing a second background.
- Loads Forge 1.20.1 custom ingredients on NeoForge 1.21.11 and newer, adds old Forge login messages to a joining client's configuration, and bridges structure modifier phases and the 1.21.1 `ArmorMaterials` class on newer NeoForge.
- Repairs 1.21.1 mods that build item components with `EitherHolder`, register recipe serializers through a library, or call their own `render` helpers on 26.x.
- Carries the 1.21.2 item, potion, smithing template and block entity constructor bridges to NeoForge and Forge 1.21.2 to 1.21.11, and bridges more Forge 1.20.1 registry, recipe and armor calls on NeoForge.
- Repairs a 1.21.1 mod's own recipe types, item counting, container listeners, saved entity loading and mob overrides on newer hosts.
- Rebuilds Fabric API 1.16's `ModelAppender` on 26.x, reads the `Material` constants of Fabric 1.17 to 1.19.4 mods, and keeps a Fabric mod's own loader floor so newer Mixin features stay on.
- Keeps a mod on the names of the libraries it bundles while no newer copy is installed, and bridges more of the 1.20.5 entity, world data and mixin changes on Fabric 1.21.1 and 26.3.
- Repairs icon buttons and picture-in-picture renderers from older mods on 26.2 and newer.
- Lets old Fabric mods with their own block models, beds, record players, placement previews and entity builders start on 26.x, and rebuilds the 1.21.5 to 1.21.11 block model, quad and sprite calls on every loader.
- Sends and receives old Fabric channel packets on Fabric 1.20.5 to 1.21.11, for mods built for 1.20.4 or older such as Cardinal Components, Trinkets and AppleSkin.
- Gives old particles the group and layer 1.21.9 made abstract on every loader, rebuilds Fabric API's old living and mob entity builders on 26.2 and newer, and bridges `ContextMap.Builder` on 26.3.
- Lists the items of 1.16 to 1.19.2 mods in creative tabs again on Fabric 26.1 and newer, Forge and NeoForge, including the old vanilla tabs and Fabric API's old item group builder.
- Moves the class names of Forge mods for 1.14 to 1.16.5 onto Forge 1.20 to 1.21.11 and NeoForge 1.20.1 to 1.21.11 hosts, as 26.x hosts already did. This includes `Util`, the advancement criteria and classes 26.x removed.
- Lists the items of 1.16 to 1.19.2 Fabric mods in creative tabs on Fabric 1.20 to 1.21.11 too, as on 26.1 and newer.
- Sends `Potion` in old Forge mods to the right class: the potion for mods from 1.14, the effect for older ones.
- Draws the screens, container screens and buttons of Forge mods for 1.16 to 1.19.4 through `GuiGraphics` on Forge 1.20 to 1.21.1 and NeoForge 1.20.1 to 1.21.1.

### Snapshot 6, November 28, 2026

- Repairs about 60 more removed game members for older mods on 26.x: block shading, dimension details, sounds, difficulty, tags, NBT lists, bundles, advancements, permissions, and old packets.
- Carries more old Forge APIs to NeoForge: permissions, tags, mod info, Forge fluids, item pickup and spawn events; and old config tracker, burn time, and loot builder calls on newer Forge and NeoForge hosts.
- Repairs old screens on 26.x: text click handling, widget click and drag code, image buttons, tooltip components, window scale and frame rate calls, and sky darkness.
- Repairs old rendering calls on 26.x so more 1.20.1 and 1.21.1 mods link: text draws, item transforms, held-item and head layers, old shader code, and several removed render helpers.
- Repairs old text draws, resource listings, biome carvers, game events, villager professions, and `RegistryObject.isPresent()` for mods from older eras, and reads a 1.12.2 `mcmod.info` that is not valid JSON.
- Translates mod jars up to 1 GB without a check, checks larger jars before translating them, and asks on the title screen before translating a jar over 25 GB or one whose check fails.
- Rebuilds more removed loader events and calls that 1.20.1 and 1.21.1 mods use on NeoForge 26.x, Forge 26.2 and newer, and Fabric 26.x, including the shader, container screen and player render events, old fluid textures, and buffer menu types.
- Runs old screens built with a pose stack on 26.x, with a fallback to their widgets, and repairs more removed calls, text classes, registry fields, and Forge 1.19 events for mods from 1.12.2 to 1.21.1.
- Bridges the old armor model, texture and tint hooks, the ender mask hook and `PlayerRenderer` for 1.20.1 and 1.21.1 Forge and NeoForge mods on NeoForge 26.x and Forge 26.2 and newer.
- Moves the old Minecraft class names that Forge mods for 1.14 to 1.16.5 use to the classes NeoForge and Forge 26.x hosts have, so more of those mods link. Mods for 1.13.2 and older keep their names.
- Stops translating mods that Forge and NeoForge 1.21.1 already load as their own, such as a 1.21 mod on 1.21.1.
- Bridges more vanilla calls that 26.x removed or reshaped, such as block materials, furnace fuel times, tooltips, the attack packet, toasts and old GL calls, on every loader, and brings the ones 1.20.5 to 1.21.11 removed to NeoForge and Forge on those hosts.
- Loads more Forge 1.18 and 1.19 mods on newer hosts: old menu types, music discs, item render properties, registry events, `Random` calls and biome categories.
- Keeps more Forge 1.20.1 mods working on NeoForge 1.21.1 and newer: GeckoLib 4 models, entity model draws, HUD overlays, shield events, mod dimensions, block inventories, forced chunks, path finding and pet follow goals.
- Rebuilds more removed loader APIs: NeoForge's effect cures, creative tab entries, world workers and debug text, more renamed event members on NeoForge, Forge and Fabric 26.x, and Fabric API's old renderer, model loading and fluid handlers when the loader API runtime is on.

### Snapshot 5, November 20, 2026

- Fixes crashes from old boat items on 26.2 and newer, old saplings on 26.3, and Forge mods that ask a mod container for its event bus on Forge 26.2 and newer.
- Lets translated jars run without Retromod installed, except a few that use shared networking or loader API bridges.
- Keeps older mods' bonemealable blocks and structure pieces working on 26.3.
- Rebuilds the old profile cache, `FlyingMob`, `MossBlock`, and `Saddleable` for older mods.
- Lets Lootr start on NeoForge 26.3, and bridges the removed chunk ticket types, Fabric API's block view API, and the old nameless entity type builder.
- Lets Lootr start on Fabric 26.3, and fixes old Fabric chunk load listeners that stopped servers from starting on 26.x.
- Keeps each Fabric mod's own Fabric Loader floor, so its mixins keep the features they were built for.
- Lets YUNG's API and Better Dungeons start on NeoForge 26.3.
- Keeps old jigsaw structure code working on Minecraft 26.3.
- Disables an old mixin whose game field or method is gone, so its target loads without it instead of failing.
- Answers the weighted list calls that Minecraft 1.21.5 renamed, so older mods' spawn and loot lists work again.

- Gives blocks and items registered through a mod's own helper the registry id that 1.21.2 requires.
- Lets old tree, lake and coral features register on 26.3, and loads old cave carvers as carvers that carve nothing.
- Keeps item sub-predicates from mods built before 1.21.5 registering on 1.21.11 and newer.
- Keeps old loot table and recipe manager accessors working on 26.3.
- Rebuilds the axe, shovel and hoe interaction tables 26.3 removed, so blocks old mods add to them still strip, flatten and till on Fabric, Quilt and NeoForge.
- Places biomes from TerraBlender-based mods on 26.3, which changed how the game looks up biomes.
- Answers about 25 small client calls that old mods make and 1.21.11 to 26.3 removed, from render state and texture targets to the link screen and cycle buttons.
- Keeps translating every class when the machine is busy, and reports performance problems in the log instead of a window.
- Lets old mods that call BufferUploader and the old projection calls load on 1.21.11 and newer; their meshes are not drawn.
- Lets old world features and trees generate on 26.3, and skips with one log line a feature that needs a game method 26.3 removed instead of freezing world generation.
- Lets biome mods built on TerraBlender generate their biomes on 26.3 on Fabric as well as NeoForge.
- Keeps old model locations and block model lookups working on 26.1 and newer for NeoForge and Fabric mods.
- Answers the old model atlas lookup and the old missing model fields on 26.x, including for Fabric mods.
- Bridges several smaller removed members old biome mods use: the difficulty name, click event getters, the water-seeking mob goal, the variant holder, and the lily pad's rename.
- Keeps old sprite construction and quad sprite calls working on 1.21.11 and 26.x, and updates access wideners and transformers that opened an old constructor Retromod adapts.
- Lets old mods keep creating game objects whose constructor the game made protected, and keeps old dirt path and nether roots blocks working.
- Lets mods built on Resourceful Lib read their own recipe serializers back on 26.1 and newer, and adds the recipe book methods old Fabric and NeoForge recipes lack.
- Answers a dozen more small removed calls old mods make, from key bindings and widget clicks to item drops, toasts and pack opening.
- Lets Moonlight-based mods get past villager schedules, old loot events, registry queues and pack metadata on 26.x, and repairs mixins whose target gained a leading argument.
- Rebuilds old custom render types made from render state pieces on 26.1 to 26.3, mapped to the closest render type the game has; drawing still needs a client check.
- Bridges NeoForge's old world render stage event and the old dimension sky effects on 26.x, and extends the render type rebuild to Forge and NeoForge 1.21.11.
- Reads old block shape constants from the game at runtime, repairs more mixins whose target moved, and maps Fabric API's old entity type builder on 26.x.
- Answers more small removed calls: the lead knot sounds, the old on/off button, tooltip rendering, the account type, old minecart constructors, and Fabric's old world render position matrix.
- Keeps old block hooks (neighbor updates, removal, pick block, falling, entity contact) and common server calls working on 1.21.2 to 26.3.
- Bridges small calls the big content mods use on 1.21.11 and newer: sign text, rain checks, recipe holders and builders, model part copies, item particles, screen keys and text style lookups.
- Answers the old block color lookup on Fabric 26.x through the game's tint sources.
- Bridges another batch of common server calls on 26.x: entity type lookups, item predicates, equipment slots, container counters, boats, loot tables, custom data, teleporting, dyes and world generation rule tests.
- Answers more small removed calls (cow sounds, rising particles, collision checks, model part streams, overlay coordinates, ore and aquifer randoms, biome searches, Fabric API block appearance) and fixes a crash when an old mod's container block is replaced.
- Lets old mods read and change game rules through the old getRule calls on 1.21.11 and newer, including the renamed fire spread and inverted rules.
- Answers more small removed calls, including the old boss bar constructor Chunky uses, unsigned commands, confirm keys, label alignment, block sheets and vertex offsets, and fixes Highlighter's inventory screen mixin.
- Rebuilds the old hierarchical and ageable entity model bases on 1.21.11 and 26.x, so old mod entity models load and are posed each frame.
- Lets old mods register their own game rules on 26.x and 1.21.11, as real rules that save, show in /gamerule and run their change callbacks.
- Bridges the old graphics mode option, old option constructors, block entity component input, the block state loot condition and item hover data on 1.21.11 and 26.x.
- Bridges the old player movement input, the GUI sprite manager and the inventory camera override on 1.21.11 and 26.x.
- Rebuilds the rest of the old game rule API on 26.x and 1.21.11: the rule visitor, the full rule list, new rule sets, and old saved mod rule values carried over to their new ids.
- Repairs old mixins that wrap or hook a game call whose parameters were all removed, when the mod only passes them through.
- Fixes more blockers for Moonlight, Supplementaries, owo-lib and Deeper Darker on Fabric 26.3: wall items, jukebox songs, structure spawn lists, weighted spawn entries, elytra gliding and old text content types.
- Repairs more single removed members on 26.x, such as team colors, hover events, face shading, blending, and crafting remainders, and old game rule reads.
- Repairs old farmland blocks, ingredient list codecs, table loot modifiers, patch features, record-built foods, copied crop properties, and default component edits on 26.x.
- Repairs Fabric 1.21.1 and 1.21.11 mods that call, override, or mix into a member whose 26.x shape changed, and the camera's old up and left vectors.
- Loads old recipes that read item stacks before item components are ready, repairs old NeoForge custom ingredients in recipe data, and repairs mixins on the old farmland trample method.
- Applies the full version chain to Fabric mods with a pre-release Minecraft floor, and repairs more single removed members on 1.21.11 and 26.x.
- Repairs NeoForge 21.1 burn time reads on later NeoForge hosts, old pack supplier openPrimary calls on 26.3, and the old Sheets getters renamed in 26.1.
- Lets old mods build blocks and items before they know their registry id, as Moonlight does, and repairs old crafting remainder reads on 1.21.5 to 1.21.11 hosts.
- Repairs more of what Moonlight-based mods need on 26.x: removed cauldron interactions, structure processor registration, runtime-generated packs, old boat ids in worldgen data, and old recipe and loot data shapes.
- Repairs constructor references to bridged constructors, old cooking and stonecutter recipe constructors, early tag checks in mods built before 1.21.2, and a duplicate Fabric resource condition.
- Repairs early potion stacks, wood-swapped recipe results, villager memory and sensor lists, and old Fabric custom ingredients on 26.1 and newer.
- Drops recipe unlock advancements that name recipes a mod never ships on 26.3, and repairs old flower pot plant registration on NeoForge 26.3.
- Answers unbound tag reads like an empty tag for mods built before 1.21.2, reads old villager trade costs before item components bind, and applies Fabric load conditions to rebuilt JSON reload listeners.
- Starts carrying mods built for 1.20.1 to the newest hosts: repairs old drawing calls that stopped whole classes from converting, and about 30 removed members on Fabric, Forge, and NeoForge.
- Carries more 1.20.1 mods to the newest hosts: old chunk generators and dimensions, recipe and packet members, scroll and pick-block overrides, and Forge key, reflection, and render tick APIs on NeoForge.
- Repairs mixins on constructors whose arguments changed, more old key binding subclasses on every loader, and leaves current mods such as Essential unchanged when they are placed in retromod-input.
- Lets old rendering code load on 26.x: shader lookups, the model view stack, render targets, light levels, textures, baked quads, Fabric's built-in item renderers, and Forge HUD overlays on NeoForge. Old immediate drawing still draws nothing.

Mods built for 1.20.1 are covered in part on the newest hosts, and many still stop at a removed API that has no bridge yet. Mods built for 1.19.x and earlier are not covered yet. Supplementaries and Moonlight still do not finish starting on Fabric 26.3 or NeoForge 26.3, because Moonlight adds villager trades to a map 26.1 replaced with data-driven trades. Old immediate drawing draws nothing, and a few shared networking and loader API bridges still need Retromod installed.

### Snapshot 4, November 9, 2026

- Shows the Retromod button, screens, and restart prompt on Forge and NeoForge clients, on Minecraft 26.2 and newer, and on Fabric and Quilt 1.20 to 1.21.11.
- Repairs the Choose Mods button, makes Escape leave Retromod's screens, and saves only the setting you change.
- Opens folders and links through Minecraft itself, so launchers that sandbox the game can route them, and repairs **Open retromod-input/** on 26.3 and on Fabric before 26.1.
- Lets you drop old mod jars onto the Retromod screen, and names a jar Retromod cannot read.
- Keeps translation work in `retromod-cache/work/` instead of the system temp folder.
- Gives Forge 26.x mods the same shared repairs Fabric and NeoForge already had.
- Carries GUI, input, JOML, sound, and render repairs down to the NeoForge and Forge 1.21.x versions that made each change, so 1.21.1 mods work on 1.21.2 to 1.21.11 too.
- Drops the removed `RenderSystem` state calls on 1.21.2 to 1.21.11 hosts too, where they used to crash old mods.
- Bridges more APIs that 1.21.2 to 26.3 renamed or removed: the old NBT getters, registry lookups, keybinds, biome spawns, chunk tickets, recipe lookups by type, item names, dispense behaviors, particles, render types, boat models, furnace timers, food sounds, and the network buffer helpers 26.3 removed.
- Carries NeoForge fuel and compost data maps into the item components NeoForge 26.3 uses.
- Stops the fuzzy resolver from swapping unrelated names, such as chains turning into air.
- Reads mod metadata more like the loaders do: Fabric version arrays, prerelease ranges, multi-loader jars, and Forge dependency blocks in any order.
- Translates Forge and NeoForge mods that declare no Minecraft version, such as Clumps and Jade, by reading the version from the file name or the Forge version they require.
- Logs the cause and stack trace when a mod fails to translate, and keeps going when one shim fails.
- Writes Retromod's messages to `logs/latest.log` on Forge and NeoForge.
- Keeps `logs/latest.log` short, with step details in `logs/debug.log`, and describes what Retromod found instead of predicting that a mod will not work.
- Tries every mod you pick, whatever its complexity score. The CLI's `aot --skip-risky` brings back the old skip.
- Rebuilds the old Forge event system on Forge 26.2: old mods' own events load and are delivered by priority with cancel and result, their event subscriber classes are registered, including those listening to events Forge 26.2 moved off the mod bus such as key mappings and creative tabs, listener priorities carry over, and `DistExecutor`, `ModLoader.get()`, and the real mod list are back. Old listeners and `@SubscribeEvent` handlers can cancel Forge events again, base tick listeners hear every tick event, `unregister` works, and event results and block-break cancels reach Forge again.
- Bridges more removed Forge 26.2 APIs: the renamed interaction and sapling events, `NetworkHooks`, `ForgeMod` attributes, the biome generation builder, shield actions, old tag constants, `FakePlayer`, Forge's folder packs, code-registered enchantments, the brewing registry, villager and wandering trader trades, and capabilities with their saved data.
- Keeps old mods on Forge's own event bus and capability classes on Forge 26.x.
- Delivers old Forge handlers on parent events, such as `PlayerEvent` and `BlockEvent`, to every event below them on Forge 26.2 and 26.3, as Forge 1.20.1 did.
- Rebuilds Forge 1.20.1's HUD overlay API on Forge 26.2 and 26.3, so overlays from mods such as Jade and AppleSkin load and draw in their old places.
- Registers old Forge 1.20.1 ingredient serializers on Forge 26.2 and 26.3, so recipes with their custom ingredients can load again.
- Rebuilds Forge 1.20.1's `RenderLevelStageEvent` on Forge 26.2 and 26.3, so mods such as Carry On and Sophisticated Core load past it.
- Keeps old Forge block and item colors on Forge 26.2 and 26.3, so tinted leaves, grass, and mod items keep their colors.
- Rebuilds Forge 1.20.1's baked model API on Forge 26.2 and 26.3, so old custom block and item models draw again.
- Rebuilds Forge 1.20.1's geometry loaders and the removed `forge:` model loaders on Forge 26.2 and 26.3.
- Repairs older mods that color leaves and vines with the foliage color getters 1.21.4 removed, on every loader.
- Repairs more old mixins on 26.x, such as Patchouli's inventory button and smithing pages, TerraBlender's surface rules, and Balm's screen accessors.
- Repairs old worldgen codecs built with `KeyDispatchDataCodec` on 1.20.5 and newer, which stopped TerraBlender at startup on Forge 26.2.
- Lets JEI, Balm, Waystones, and Farmer's Delight 1.20.1 construct on Forge 26.2 by repairing stored identifiers, old `Codec.unit` calls, and `RecipeBookType.create`.
- Rebuilds Forge 1.20.1's compound and NBT ingredients and its event network channels on Forge 26.2 and 26.3, and restores `ChatFormatting.getByName`.
- Keeps TerraBlender worlds generating on 26.1 and 26.2, keeps Lootr's loot chests working, and restores the entity data serializer Carry On syncs with.
- Rebuilds the old surface rule API on 26.3, so TerraBlender and Biomes O' Plenty hand their surface rules to 26.3's world generator.
- Rebuilds the old density function API on 26.3, so TerraBlender's End biomes, Lithostitched, and Tectonic generate there.
- Repairs Farmer's Delight's flowers and skillet renderer and Patchouli's crash report line on Forge 26.2.
- Saves and loads block entities from mods built for 1.20.4 or older on 1.21.6 and newer, keeps Forge's block entity persistent data, and upgrades their old item stacks with Minecraft's own data fixer. Their data was dropped at every reload before.
- Keeps an add-on working when it passes an old tool tier or another rebuilt interface to two translated libraries.
- Repairs old Forge render, scroll, key, and advancement event members on Forge 26.x and NeoForge, and old `Registry.getTags()` calls on 1.21.2 and newer.
- Judges whether a mod was built before a change by the newest version its jar shows, not only its declared minimum.
- Restores old item strings with NBT, the animal food fields that became item tags, `Villager.WANTED_ITEMS`, chest shapes, and advancement triggers that implement the trigger interface themselves.
- Lets older mods build item stacks before a world loads on 26.1 and newer. Each stack picks up the item's default data once a world loads.
- Lets old player and mob render layers load and draw on 26.x on every loader, so mods such as Sophisticated Backpacks and Curios get past adding their layers.
- Draws old block entity renderers, such as Farmer's Delight's stove and Waystones' stones, a mod's own entity renderers, and the items they draw, on 26.1 to 26.3 on every loader.
- Draws items that old mods render through `ItemRenderer.getModel` and a model, such as Farmer's Delight's cutting board, on 26.1 to 26.3 on every loader, inside the renderers Retromod runs.
- Rebuilds `BlockRenderDispatcher` and `Minecraft.getBlockRenderer()` on 26.1 to 26.3, so code that reads block models in a reload listener no longer stops there. On Forge 26.2 and 26.3, Sophisticated Backpacks builds its backpack shapes again.
- Rebuilds NeoForge's old dynamic model classes and model data calls on NeoForge 26.x, so mods whose models are built on them load again. Old geometry loaders still do not run there.
- Rebuilds `ItemProperties` for old mods on every 26.x loader and NeoForge 1.21.11, so their items load and switch models on their own properties again.
- Keeps old block and item color handlers working on NeoForge 26.1 to 26.3, for NeoForge 1.21.1 mods and Forge 1.20.1 mods running there.
- Repairs old mods' loot types and structure processor types on 26.x, so worlds that use their loot tables and structures open.
- Repairs older mods' conditional loot functions on 26.3, which changed a function's condition list to one condition.
- Rebuilds the single loot entry base that 26.3 removed, so custom loot entries from mods built for 1.20.5 to 26.2 load and roll on every loader.
- Gives mods built before 1.20.5 their loot table ids back on newer hosts, which old configs and loot modifiers read when a world starts.
- Restores the death loot table old mobs choose for themselves, from 1.20.5 through 26.3.
- Repairs more old loot and registry code on 26.3, including loot context parameters, removed loot entry types, removed built-in registries, and the renamed feature registry, which libraries such as Moonlight and Bookshelf use.
- Keeps command contexts and registry providers that old mods build themselves working on newer hosts, so worlds with those mods open again.
- Runs old reload listeners on newer hosts on every loader, including GeckoLib 4's model and animation loading, and answers Forge's environment checks for Forge mods on NeoForge.
- Keeps GeckoLib 4's own classes, and the mods translated with it, on GeckoLib 4's names on 26.1 to 26.3.
- Rebuilds GeckoLib 4's animated and glowing textures and its other missing members on Forge and NeoForge 1.21.11 and on 26.x.
- Keeps NeoForge 1.21.1 mods' common and server configs working on NeoForge 26.3 under their old file names.
- Removes client-only code from older mods on NeoForge dedicated servers again, marks those jars so clients and export leave them out, and reads a mod's bundled libraries when it rebuilds stack frames.
- Translates Forge mods for NeoForge offline the same way the game does, and adds `--host-jar` so offline checks can read the loader's own classes.
- Keeps a mixin aimed at a game class that 26.3 turned into an interface from stopping the game, and loads old placement modifiers and block state providers on 26.3.
- Lets more NeoForge 1.21.1 mods start on NeoForge 26.3: two-way packets, chorus fruit and interaction events, command colors, container slots, spawn probabilities, and items registered through `BuiltInRegistries`, and stops NeoForge 26.3 refusing translated jars over Mixin's placeholder package.
- Keeps mods' own data and resource packs, such as YUNG's API, Moonlight, KubeJS, and Quark, loading as packs on 26.3.
- Keeps worlds with older biome mods, such as Terralith and Biomes O' Plenty, loading on 26.3 after the grass patch rebuild.
- Reads the Minecraft tag keys 26.1 to 26.3 renamed under their new names, and stops guessing removed tags from similar names.
- Lets older mods that add their own data or resource pack, such as YUNG's API, Moonlight, and Quark, get past pack discovery on 26.3.
- Lets older mods that read the game's pack format, or build their own data pack, load on 1.21.11 and newer.
- Rebuilds the composter's chance table on 26.3 for older mods, such as YUNG's API.
- Rebuilds NeoForge's old brewing registration event on NeoForge 26.3.
- Keeps custom biome sources from older mods working on 26.3.
- Fixes more world-stopping data from 1.21.x mods on 26.3: biome feature order, number providers, ids without a namespace, smithing recipes, spawn egg data, and advancement icons from absent mods.
- Repairs more old mixins whose target method changed a parameter, and removes the few that would stop the game, such as Moonlight's world generation hook on 26.3.
- Lets mods that make their own chunk ticket types, such as Chunky, start on 1.21.5 and newer.
- Keeps the Graphics API on OpenGL from the first start of a fresh install.
- Stops a few wrong guesses for renamed fields, such as reading a removed tooltip setting as the tool component.
- Repairs Forge item and fluid handlers, recipe wrappers, and their saved data for Forge mods on NeoForge.
- Renames the Minecraft names Mojang changed after 1.21 in older NeoForge and Forge mods, and keeps the old build height getters' meaning.
- Lets Forge mods' mixins apply again on NeoForge 1.21.9 and newer.
- Rebuilds signs, beds, and many removed entity, inventory, and item calls for 1.21.x mods on 1.21.11 and 26.x.
- Draws old 1.21.x screens, list rows, buttons, and key checks on 26.x on every loader.
- Keeps older structure processors, placement types, and several worldgen calls working on 26.2 and 26.3.
- Points more old mixins at Minecraft methods 26.x renamed, such as `resizeDisplay` and the GUI `render` methods that became `extract`.
- Keeps older mods loading on NeoForge 1.21.11 and 26.x dedicated servers when a shared class names a client class.
- Stops renaming Architectury's own networking methods on 26.1 and newer, which stopped Architectury and the mods built on it at startup.
- Updates 1.21.x worldgen, loot conditions, entity predicates, attributes, wolf variants, and item components that 1.21.2 to 26.3 renamed or rebuilt, so more data mods load on 26.3.
- Updates worldgen in pack overlays and keeps a feature's loader conditions.
- Repairs Forge 1.21 networking, display tests, and mod containers for Forge mods on NeoForge.
- Stops moving EMI, Trinkets 3, and MixinExtras `@WrapWithCondition` class names that current releases still ship, and moves Sodium, Iris, Cardinal Components, and Curios names only when the installed library dropped them.
- Repairs more old `@Inject` handlers whose target gained or lost parameters, such as Balm's resource loading handler, and points their refmap entries at the new method.
- Fixes translation bugs found on 26.3 servers: classes that failed verification, broken version ranges, Fabric access wideners with other file names, exact Java versions, and jars that bundle large or repeated entries.
- Rebuilds the old `VertexConsumer` calls on every loader from 1.21, and keeps GeckoLib 4's entity renderers drawing on 26.x.
- Repairs old custom block models on Forge 26.2 and 26.3, old model element code on 26.1 and newer, and old item models that mix block and item textures on 1.21.11 and newer.
- Loads, matches, and crafts recipes that Forge 1.20.1 mods read with their own serializers on Forge and NeoForge from 1.21.2 through 26.3, and fixes a startup crash from Forge tags that listed their own `c:` twin.
- Lets NeoForge load more Forge 1.20.1 mods: newer MCreator mods, listeners on parent events, old version checks, tick sides, and configs a mod opens itself.
- Keeps GeckoLib 4 mods on their old package names on 1.21.5 to 1.21.11, where GeckoLib still uses them.
- Runs on every supported loader's ASM, back to ASM 9.5, and explains clearly when a Fabric or Quilt loader is too old for 26.x.
- Repairs the 1.20.5 to 1.21 gameplay changes old mods hit during play: arrows, mob effects, death loot, world data saving, item tag calls, scores, and more, on Forge and NeoForge, and on Fabric from 26.1.
- Gives old mods that read the enchantment registry Minecraft removed in 1.21 the loaded world's enchantments on every loader.
- Repairs old mods that read and write text as JSON on NeoForge and Forge from 1.20.5 and on Fabric and Quilt from 26.1, keeping click and hover events written before 1.21.5.
- Repairs old biome, structure, and loot modifier serializers on NeoForge and Forge, and updates old biomes' carver lists, so worlds with those mods load again.
- Repairs Forge 1.20.1 arm poses on Forge 26.2 and 26.3, `Minecraft.getFrameTime()` on every loader from 1.21, and old JSON text on Fabric and Quilt 1.20.3 to 1.21.11.
- Rebuilds `TextureAtlasHolder`, so mods with their own sprite atlas, such as JEI, start on 1.21.11 and newer.
- Draws old item renderers on Forge 26.2 and 26.3 and on NeoForge 26.1 to 26.3, and keeps the flat icon when one fails.
- Lets Farmer's Delight, Lootr, Sophisticated Backpacks, Patchouli, Waystones, and Balm register their content on Forge 26.2.
- Lets an old class load when it overrides a method Minecraft has since made final, and restores the old `DataResult.getOrThrow` and tool tier enums.
- Repairs `Material` in old client mods on 26.1 and newer.
- Prevents a startup crash on 26.1 and newer when an older mod's Mixin builds an item stack in a static field, as Carry On does.
- Repairs the NBT reads and item stack save and load methods that 1.21.5 and 1.21.6 changed, for every loader.
- Calls old block entity and entity save overrides again on 1.21.6 and newer, and repairs old `Level` subclasses.
- Restores many smaller members old mods call, such as `new ChunkPos(pos)`, `I18n.exists`, `getServer()`, and the old `InteractionResult` factories.
- Repairs more older Fabric mods on 1.21.6 to 1.21.11: permission checks, game rules, `ServerPlayer.server`, and keybinds.
- Changes the CLI's default target to 26.3, honors every `--target-loader`, and brings `aot` and `prepare` output in line with `transform`.
- Gives each redirect the same target offline as in a running game, and repairs old `RenderType` getters and Fabric placement modifiers on 26.1 and newer.
- Ships the license texts of the libraries and mapping data Retromod bundles inside its jars.

Names the fuzzy resolver used to guess wrongly, such as `Entity.kill()`, now fail when they run until each gets its own bridge. Fabric and Quilt 1.20.5 to 1.21.11 still lack several of these bridges. The CLI applies the Forge-only repairs only with `--target-loader forge`. Old HUD overlays on Forge 26.2 and 26.3 draw only as far as the GUI drawing bridges cover their calls. Custom ingredients that depend on Forge 1.20.1's `Ingredient` internals, such as Farmer's Delight's, still fail, and their recipes are skipped. What old mods draw from `RenderLevelStageEvent` does not reach the screen yet. Old item colors do not reach items drawn by a custom model loader yet. An old override of a method Minecraft made final no longer runs when Minecraft calls it, except where Retromod routes it through a hook. Lithostitched's `sample_density`, which Tectonic uses for underground rivers, still fails on 26.3. JEI 1.20.1 still needs a real port on 26.x, because the client has no recipe manager there. Block entities from old Fabric and Quilt mods still lose their data at reload. Carry On's synced data is not restored on Fabric yet. Old item renderers that call other removed rendering APIs show their flat icon, without enchantment glint. Old feature classes cannot load on 26.3, which rebuilt world features. A launcher sandbox that keeps `mods/` read-only blocks every install except in-place loading on Forge and NeoForge. Pre-launch windows on Fabric and Quilt show links instead of opening them. Dropping jars needs the Retromod screen, which does not open on Forge 1.20 to 1.20.4 or NeoForge 1.20.1. Writing a mod's own compound or strict NBT ingredient still fails, and old Forge event network channels deliver nothing on NeoForge. `RenderLivingEvent.getEntity()` returns null for an entity drawn outside the level, such as a spawner's display mob, and still fails on NeoForge 1.21.2 to 1.21.8. An item stack an older mod builds before a world loads has none of the item's default data until then, so it reports a maximum stack size of 1. On NeoForge and Fabric, an item whose model a mod builds in code, such as Sophisticated Backpacks' backpack, is not drawn yet, and Carry On's carried blocks are not drawn on any loader. Old reload listeners that wrap Minecraft's model or particle managers, and mixins into a vanilla listener's old reload, still fail on 26.x. GeckoLib 4 armor is not drawn on 1.21.11 and newer, and Embeddium and Oculus vertex consumers are not adapted. Recipes read through a 1.20.1 serializer do not appear in the recipe book. Some 1.21.x data still stops a 26.3 world: variant entity predicates, removed float providers, ids without a namespace, and a 1.21.1 biome feature order that differs from 26.3. Mixins on methods that 26.x moved to another class or split in two still need a port. Old GUI code on 26.x keeps only the 2D part of its pose stack, and a few private draw helpers are not bridged yet.

### Snapshot 3.2, October 31, 2026

- Fixes networking for Forge 1.20.2 and newer mods on Forge 26.x, which snapshot 3.1 broke.
- Translates mods that ship a module descriptor, such as JEI, spark, and Kiwi, on 26.x hosts.
- Keeps registry lookups (`Registry.getOptional`) working in translated NeoForge and Fabric mods on newer hosts.
- Keeps the old identifier Gson adapter working on 26.x, which stopped mods such as Jade from loading.

### Snapshot 3.1, October 30, 2026

- Translates old Forge mods on Forge 1.20, 1.20.2, 1.20.3, and 1.20.4, which run SRG names with their own numbering.
- Names thousands more Forge SRG ids exactly, including ids from 1.14.4 to 1.16.4 mods, and corrects old 1.12.2 names.
- Checks the Fabric intermediary table against the 26.x game jars: removes 751 wrong lambda entries, corrects 110 names, and adds 158 ids.
- Adds moves for classes that 26.1 moved after 1.21.1 added them, for every loader.
- Follows more classes and tag constants that 26.2 and 26.3 renamed, and moves trim palettes in resource packs.
- Renames the vanilla tags that 26.1 to 26.3 renamed, in mod code and data, and writes the dye recipe 26.1 needs for armor a mod made dyeable.
- Keeps custom advancement triggers working on 26.3, and follows the registry keys 26.3 reused for other registries.
- Follows classes that 26.1 and 26.2 both moved on NeoForge and Forge 26.2 and newer, and NeoForge 1.21.1 classes and members that later NeoForge releases moved or renamed.
- Keeps NeoForge 1.21.1 loot modifiers working on 26.2 and 26.3.
- Rebuilds more of the old Forge API on Forge 26.x: the mod lists, which became static, the tick events, which split into Pre and Post events, `SimpleChannel` networking, mod bus listeners added with a lambda, `Rarity.create`, and the old attribute operation names.
- Writes the `pack.mcmeta` Forge 26.x needs into a translated jar, so its data loads and game events keep running.
- Keeps advancement triggers built before 1.20.2 working on 26.x, and keeps a 1.20.1 recipe serializer from stopping a Forge 26.x world from loading.
- Serves old Fabric API stripping, tilling, flattening, composting, and fuel registrations on 26.3 through its new block transformers and item components.
- Serves old Fabric API villager trades and brewing recipes on 26.x, and keeps the per-state copper constants working on 26.2 and newer.
- Runs 1.20.1 recipes, advancement triggers, and loot serializers on newer hosts, and gets Fossils and Archaeology started on a NeoForge 1.21.1 server.
- Leaves TerraBlender 1.21.1 and similar native mods untranslated.
- Runs Forge 1.19.4 creative tab events on Forge 1.20 and newer, and gets Super Mario Mania started on a Forge 1.20.1 server.
- Keeps 1.21.1 explosion subclasses working on 1.21.2 and newer, and 1.21.1 armor materials, recipe lookups, and NeoForge item, fluid, and energy handlers working on 26.2. ProjectE starts on a NeoForge 26.2 server.
- Rebuilds the NeoForge item, fluid, and energy handler APIs that 26.3 removed, and the brewing table it replaced with recipes. ProjectE starts on a NeoForge 26.3 server.
- Reads old block state keys in a mod's own data files on 26.3.
- Bridges game rules, a renamed recipe serializer, reload events, and old handler capabilities on NeoForge 1.21.11, and game rules and the serializer on Forge 1.21.11.
- Frames mod and Minecraft classes correctly in the offline CLI when it has the target game jar.
- Starts on NeoForge 1.20.5 and 1.20.6, and opens Retromod's entry in the NeoForge 1.20.2 and 1.20.3 mod list.
- Loads entities that override the eye height 1.20.5 made final, and maps Forge biome modifiers to NeoForge.
- Updates ASM to 9.11.1 and SLF4J to 2.0.20, and updates the German translation.

Old trades apply from a world's second start. The 1.20.1 recipe bridge covers 1.20.5 to 1.21.1 only, so old recipe classes still fail on 26.x. Old Forge mods on Forge 26.2 still fail on cancellable events, attached capabilities, and render events, and `Rarity.create` falls back to a vanilla rarity there. Old compost chances round to the nearest vanilla tier. Forge 1.19.4 screens still fail when opened on 1.20 and newer. The rebuilt NeoForge handler APIs are copied into each translated jar, so two old mods that hand handlers to each other outside capabilities see different classes. ProjectE still stops on NeoForge 1.21.2 to 1.21.11, where the block id and attachment bridges are not registered yet. A 1.21 Fabric mod that builds a single-item recipe serializer still fails on 26.x. ProjectE's client still fails on 26.x, which rebuilt the renderer it draws with.

### Snapshot 2, October 18, 2026

- Loads old Forge and NeoForge mods straight from `mods/` without changing the files, from a translation cache. Set `write_translated_jars` to `true` to get the snapshot 1 behavior back.
- Adds the CLI `export` command to copy translated mods out for sharing.
- Fixes more reported mods: library addons now link to their library's rebuilt classes, and Chef's Delight, Tiny Dragons, Minepathy, and Farmer's Delight addons get further on newer versions.
- Starts a Fabric API runtime for 26.x hosts that gives old Fabric API calls a working version: networking, render layers and colors, and HUD, screen and tooltip events. It is on in snapshots and can be turned off with `loader_api_runtime`.
- Loads Retromod on Forge 1.20 and on NeoForge 1.20.1 to 1.20.4.
- Translates the resources inside old mod jars: data folders, language files, blockstates, models, textures, item definitions, recipes, loot tables, and advancements.
- Runs the same resource steps on every loader and in the CLI, AOT compiler, and nested jars.
- Keeps a copied recipe, loot table, or advancement out of the game until its format is current for the host.
- Converts Forge 1.12 recipes, ore dictionary ingredients, and item ids with data values.
- Moves a Forge mod's biome, structure, and loot modifiers to NeoForge's names.
- Registers blocks and items that multiloader mods build in one class and register from another.
- Answers GLFW input and clock calls on 26.3, which replaced GLFW with SDL.
- Keeps older mobs working on 1.21.2 and newer: tempt goals, breeding, spawn setup, arm swings, the mob's own overrides, and their names and drops.
- Keeps MCreator food blocks, commands, item drops, damage, and advancement calls working on 26.x.

### Snapshot 1, October 10, 2026

- Keeps older blocks' right-click actions working on 1.20.5 and newer, on every loader.
- Gives older Fabric blocks their registry id on 26.x when a mod builds the block before naming it.
- Restores old loot condition access on 26.3, which moved those conditions behind holders.
- Rebuilds armor, horse armor, and tools from mods written before they became item components, on 26.x and on NeoForge and Forge from 1.21.5. They protect, deal damage, and mine again, and their textures are moved to where the current renderer looks.
- Registers older Fabric items and blocks that are built into fields and named later.
- Moves more simple 1.12.2 Forge mods past pre-init on NeoForge 1.21.1, including Forge's save data fixer, the old static registries, blocks on changed parent blocks, and commands.
- Builds old axes, shovels, and hoes on 26.1 and 26.2, and keeps dyeable armor's color.
- Rewrites older worldgen data for 26.3, and keeps a mod's own worldgen features working there.
- Restores code-registered worldgen and creative tabs from pre-1.19.3 mods on NeoForge.
- Rewrites old dimension types, trees, and number providers for their current formats.
- Keeps a Forge mod loading on NeoForge when it listens for a removed event or marks members client-only.
- Rewrites old noise settings and density functions, so a mod dimension with its own terrain loads on 26.x.
- Restores code-built biomes and the code-registered worldgen pack on NeoForge from 1.20.5, with the biomes' fog, sky, and water colors, particles, sounds, and music.
- Applies the 1.21 to 1.21.11 data format changes on those hosts, so older dimensions load there too.
- Adds villager and wandering trader trades from the removed trade events on NeoForge 26.x. They apply from the second start.
- Carries the teleporter bridge for older Forge mods to 1.21.2 and newer.
- Builds 1.12.2 armor and MCreator 1.12 items on NeoForge 1.21.1.
- Rebuilds enchantments that 1.12.2 and 1.20.1 mods define in code, on NeoForge and Forge from 1.21, as data pack enchantments.
- Restores brewing recipes, painting variants, spawn placements, and biome spawns from older mods on 26.x.
- Carries older Forge mods' HUD drawing, armor layers, entity textures, and particles to 26.x.
- Maps about a thousand more 1.12.2 classes to their current names and adds stand-ins that large content mods share, so more large 1.12.2 mods start on NeoForge 1.21.1 and 26.3.
- Loads mods that define a world type from before 1.16, without offering the world type.
- Bridges many Forge 1.20.1 calls that MCreator mods share on NeoForge, including tab contents, commands, flower blocks, and mob experience drops.
- Converts Forge jars that also carry a leftover NeoForge metadata file, and jars whose file name starts with a digit.
- Names key binding categories that older mods gave as a plain string on 1.21.9 and newer.
- Leaves Sodium, Iris, Embeddium, Oculus, and Rubidium unconverted, so the loader asks for the right version instead of crashing.
- Loads older loot table rolls and worldgen patches on 26.3, and registers older Fabric items that are only built when a setting is on.

The old right-click action is no longer asked about the off hand. The armor and tool rebuild does not apply to Fabric from 1.21.2 to 1.21.11. A rebuilt enchantment keeps its levels but not the effects its old class ran in code, and Fabric mods' enchantments are not rebuilt. Fabric mods lose trades added through Fabric API's removed trade helper. Old screens on 26.x draw only their widgets. Large 1.12.2 mods now start, but their tile entities, dimensions, world generation, GUIs, and rendering do not run yet. World types from before 1.16 are not offered.

## 1.3.4, October 9, 2026

- Opens Forge mods' menu screens on NeoForge clients, which stopped loading with `IllegalAccessError`.
- Brings the 26.1 render, text, keybind, and GUI bridges to Forge 1.21.x mods on Forge 26.x.
- Fixes `NoSuchFieldError` for Forge mods that read the tool actions Forge removed on 26.3.
- Converts old Forge global loot modifiers to 26.3's format.
- Keeps older food code from crashing on 1.21.2 and newer.
- Fixes Fabric mods that bundle Porting Lib on 26.2 and 26.3, where `Holder` became sealed.
- Follows 26.3's renamed piston behaviors and its new resource listing filter.

The armor, tool, GUI, and worldgen bridges for older Forge mods still stop before the newest Minecraft versions. Carrying them to 26.3 is planned for 1.4.0. On 26.3, a few of Porting Lib's loot mixins still fail to apply, because 26.3 rebuilt those loot internals.

## 1.3.3, October 7, 2026

- Delivers Forge mods' network messages between client and server on NeoForge.
- Bridges Forge configs, menus, capabilities, custom registries, client extensions, brewing recipes, and more of Forge's events for Forge mods on NeoForge.
- Runs the lifecycle and event bus of 1.12.2 Forge mods, so simple 1.12.2 content mods register their blocks and items.
- Restores the worldgen, creative tabs, natural spawns, and rendering math that 1.16 to 1.19 Forge mods rely on.
- Loads more 1.19.2 Forge content mods on 1.20.1: sounds, buttons, doors, armor, damage sources, explosions, and blocks built from `Material`.
- Lets 1.18.2 GeckoLib 3 mods run beside GeckoLib 4 on Forge 1.20.1.
- Keeps mods' overrides of Minecraft methods working on Forge 1.20.1, where they were silently never called.
- Repairs mods built before 1.20.5 on newer hosts: armor materials, food, tools, attributes, mob effects, entity data, saplings, and block entity saving.
- Repairs older Fabric mods on Fabric 1.20.5 to 1.21.x: Mixin accessors, item stack tags, particles, armor, packs, and Fabric API networking and loot callbacks.
- Repairs 1.21.x Fabric mods on 26.x: library-registered blocks, chests, leaves, food effects, recipes, saved data, particles, world render events, baked quads, and HUD and first-person mixins.
- Keeps parallel transforms deterministic, so a mod no longer comes out partly untranslated on an unlucky launch.
- Fixes a boot `ResolutionException` when a Forge mod bundles its own MixinExtras on NeoForge.
- Keeps old Fabric mods' keybinds from disappearing in sorted keybind lists on 26.x.
- Reports a missing Fabric Language Kotlin by name instead of closing the game without a crash report.
- Fixes doors dropping twice, and other wrong drops from older mods, on 26.3, which changed its loot format.

Several large mods still stop at a later failure, including mods that register enchantments in code, which 1.21 made data-driven. 1.12.2 mods register their content, but 1.12 world generation, commands, GUIs, fluids, and networking do not run. Client rendering is the least tested part of this release, and some 26.2 renderer features, such as custom vehicle geometry, still do not draw.

## 1.3.2, September 30, 2026

- Adds Forge 26.3.
- Fixes a startup `VerifyError` for 1.21.6 to 1.21.11 Fabric mods that draw text on 26.x.
- Follows 26.3's new key numbering, so old keybinds land on the right keys, and fixes the keybind and `isKeyDown` crashes 26.3 caused.
- Keeps item tooltips from mods built before 1.21.5.
- Fixes custom swords, tools, and armor on 1.21.5 and newer, and removed item classes such as music discs on 1.21 through 1.21.11.
- Fixes `Block id not set` for NeoForge mods that use `DeferredRegister.createBlocks`.
- Fixes a `VerifyError` in the published jars from Retromod's own Gson relocation.
- Starts on NeoForge 1.21.1 again. The published 1.3.x jars stopped the game there before it wrote a log.
- Fixes a `NoSuchMethodError` on `getDist` for Forge mods on NeoForge 1.21.1.
- Keeps a mod's optional NeoForge companion from being treated as required.
- Fixes `@Accessor` and `@Invoker` failures in Forge mods on Mojang-named hosts, and `new Identifier(String)` in Fabric mods on 1.21 and newer.
- Fixes an `AbstractMethodError` in Fabric mods that register a HUD element or a similar callback as a lambda on 26.x.
- Fixes NeoForge keybinds with a conflict context on 26.x, and a creative tab crash on newer Forge.
- Lists a mod's keybinds under its own category again instead of Miscellaneous.
- Loads mods whose sibling dependency or loader version was written for the old version.

A mod that compares raw key codes itself still needs a port on 26.3. A custom tool tier that implements `Tier` still fails, because `Tier` became a record at 1.21.2.

## 1.3.1, September 16, 2026

- Fabric mods that add blocks or items now load on 26.x. This was the single biggest reason a Fabric mod would not start, and it affected every one of them that adds content.
- Translates `GlassBlock` to `TransparentBlock`, which a mod naming the modern spelling still needed.
- The `gaps` command no longer claims it ignored `--target`.
- Fixes `Block id not set` for NeoForge mods transformed in-game on 26.x.
- Fixes a crash on right click with 1.21.1 NeoForge and Forge mods that use `ItemInteractionResult`.
- Lets 26.3 worlds load with mods that ship pre-1.21.2 recipes or recipe advancements.
- Keeps 1.21.1 block item names, and restores block overrides such as `updateShape` so connected blocks connect again.

A Fabric mod can still fail for other reasons. A removed Fabric API class is a rewritten API rather than a rename, and `Feature` became an interface at 26.3, so a worldgen mod extending it needs a real port.

## 1.3.0, September 15, 2026

The deleted-base-class update:

- Added Minecraft 26.3 support for Fabric and NeoForge on release day. Forge follows when Forge ships a 26.3 build.
- Loads mods that extend a class Minecraft deleted, across tools, armour, music discs, screens and more.
- Fixed rendering in most translated mods. A bridge for one JEI method had been rewriting every `PoseStack` in the mod.
- Brought Forge, NeoForge and Fabric level on repairs that had been running on only one of them, including game rules and every removed base class.
- Corrected 40 mappings that sent a Fabric mod to the wrong class, and audited the class-move table against the game's own files.
- Made Mixin signature repair exact: it retypes only a uniquely proven change and refuses everything ambiguous.

A mod built on the old entity or item rendering still needs a real port, because 26.x rebuilt both around render states. Retromod names the missing class rather than guessing at a replacement. One 26.3 change lands the same way: `Feature` became an interface, so a worldgen mod that extends it needs a port too.

## 1.3.0 Release Candidates

### Release Candidate 2, September 13, 2026

- Creates a creative tab again for a mod built before 1.19.3, which previously stopped the whole mod from loading.
- Reads which side a NeoForge mod is running on again, on every host from 1.21.9 up.
- Stops rewriting the NeoForge item, fluid and energy handler interfaces, which the 1.21.9 Transfer API rework kept rather than removed. Rewriting them broke mods that were working, on the command line and in ahead-of-time builds.
- Loads a mod with custom tools or armour on 26.x. Minecraft removed the classes those mods extend, so they stopped before running any of their own code.
- Restores the translation for `GameRules`, so a mod that reads a game rule works again.
- Reads pack formats on a pre-release host, instead of turning pack transformation off for the session.
- Reads game rules again on NeoForge and Forge. Minecraft renamed all 46 of them at 26.1, and the repair for that had been running only on Fabric.
- Rebases a removed base class on Forge too, which had been missing that repair entirely in game.
- Loads a mod that extends the inventory screen with the potion effect panel, or the projectile dispenser behaviour.
- Stops reporting that a mod cannot load when it transforms fine. Mods with custom advancement triggers were all being reported that way.
- Fixes rendering in most mods. A bridge for one JEI method was rewriting every `PoseStack` in the mod, which broke drawing code that had nothing to do with JEI.

A bridged creative tab appears with its name and icon and starts empty, because what fills a tab changed at the same time. That bridge is Forge only. The block outline render event removed in 1.21.9 still has no replacement, so a mod using it needs a real port.

### Release Candidate 1, September 8, 2026

- Loads a mod that extends a Minecraft class the game deleted, such as an older music disc, instead of pointing it at the nearest surviving name and failing at class load.
- Reports a superclass the host cannot accept, naming the mod class and the class move that produced it, rather than leaving a crash with no mention of Retromod.
- Fixes a crash where a translated mod failed with `must be Methodref constant` on a call to `Lifecycle`.
- Reads whether a call target is an interface from the installed Minecraft version instead of a fixed list, so the answer is right on every supported version.
- Transforms a NeoForge mod that pins its version through the loader rather than through a `minecraft` dependency. Those mods used to be skipped silently.

- Finds an installed copy of the target Minecraft version for offline transforms, so `--mc-jar` is only needed to choose a specific one.

- Renames a texture's animation metadata even when a pack replaces only the animation and not the texture, from ttaute's resource-pack test in [pull request 238](https://github.com/Bownlux/Retromod/pull/238#issuecomment-5552837060).
- Fixes entity animation mods on 26.x, where every keyframe a mod built failed to link because a parameter type widened to an interface.
- Tracks Minecraft 26.3 through its second pre-release, and accepts a pre-release jar when targeting the version it belongs to.
- Corrects 40 mappings that sent a Fabric mod to the wrong class, where Minecraft had renamed a class and later reused its old name for something else.
- Corrects eight class renames that pointed at the wrong class, found by auditing every row against the game's own files. Five now name the real successor and three are removed because the old class has none.
- Fixes a generated Mixin bridge that declared too little stack space, which stopped the affected mods from loading.
- Refuses malformed mod metadata and bytecode instead of working from it, so a damaged jar fails cleanly.
- Fixes SRG name remapping for 1.12.2 mods, where two mapping tables overlapped and the less reliable one was winning, producing member names that do not exist on modern Minecraft.

A converted music disc registers and does not play in a jukebox. That now comes from a data component and a datapack entry an older mod does not ship. An offline transform reads the host from an installed jar, or from `--mc-jar`. With neither, the checks fall back to Retromod's tables.

## 1.3.0 Snapshot Line

### Snapshot 10, August 25, 2026

- Adds an offline `resourcepack` CLI command for updating one resource pack without launching Minecraft.
- Validates texture mappings before release and keeps same-named block and item textures separate.
- Updates renamed entity textures from pre-1.13 packs, including boats, beds, end crystals, snow golems, and llamas.
- Applies later texture moves in version order through 26.2, including equipment, armor trims, GUI slots, and reorganized entity textures.
- Repairs a Mixin handler that reads a local variable from the method it hooks when Minecraft added a parameter to that method.
- Leaves a Mixin handler alone when its body uses something Minecraft removed, instead of repairing it into a later crash.
- Adds Minecraft 26.3 support, which repackaged the rendering library and renamed several vanilla classes.
- Accepts Minecraft's snapshot version names, so a 26.3 snapshot is recognized as 26.3.
- Follows a 26.3 entity method that gained a parameter, without disturbing the same method on 26.2.
- Updates mods that use GeckoLib for its move to a new package in GeckoLib 5, which otherwise left them crashing on their first animated item.
- Fixes a NeoForge crash where a translated mod failed on startup with `IncompatibleClassChangeError` because loader state stopped being static.
- Renames 413 block and item textures when converting a pre-1.13 pack, derived from the game's own files, where the previous list covered 9.
- Covers 219 later texture moves through 26.2, including the sign textures 26.2 moved into the block folder.
- Updates a converted pack's own models so they point at the textures that moved, instead of leaving missing textures.
- Converts textures for every namespace in a pack, so a pack that also skins mods converts fully.
- Keeps the current file when a pack ships a texture on both the old and the new path.

The command moves textures only when a version boundary has one verified successor. It does not port arbitrary models, shaders, overlays, OptiFine formats, or custom rendering code.

A handler that reads a local of the same type as the added parameter is still left alone, because either variable would match. Mods disabled by the Mixin blocklist were re-checked against 26.2 and all of them still need a source port.

26.3 support covers class moves, not the rendering API changes that came with them. OpenGL has not been removed in 26.3, so Retromod still selects it for translated mods.

26.3 removed the worldgen configuration classes and the last hardcoded item classes outright, so mods built on either need a real port.

The resource pack fixes came out of a conversation with ttaute, whose texture tables are in review.

### Snapshot 9, August 23, 2026

- Moves a one-target, accessor-only Mixin when an exact owner-scoped redirect and unchanged descriptor prove the new field owner.
- Repairs legacy block random-tick setters after the field moved to `BlockBehaviour` and became final, then refreshes every cached block state after a proven setter call.
- Updates 48 same-contract `GameRules` constants whose Fabric names otherwise expand to retired `RULE_*` spellings on 26.1 and newer.
- Transforms explicit `aot` and `batch` inputs whose metadata omits a source Minecraft version, using only matching-loader shims available on the target host.
- Prevents one-sided Fabric constraints such as `<26.2`, `<=26.2`, and `>26.2` from being mistaken for native target declarations.
- Uses the detected host version for transforms started from the in-game compatibility screen.
- Keeps parallel class analysis on an immutable copy of the input instead of files that other workers are replacing.
- Preserves bundled MixinExtras implementations so nested-jar transforms cannot disable their bootstrap.
- Applies matching API bridges in known-source CLI and AOT output, including explicit same-version transforms.
- Updates staged resource and data packs through 26.2 on Fabric, Quilt, Forge, and NeoForge. Data packs run compatible 26.x content migration when needed, while legacy resource packs run item-definition and content migration only during an actual format upgrade.
- Reads the Minecraft dependency from `quilt.mod.json` and keeps it authoritative when Fabric metadata is also present. The shared Fabric artifact uses entrypoint contracts Quilt Loader can invoke, so there is no separate Quilt jar.
- Keeps Windows and Unix release builds on the same version, Minecraft matrix, integrity checks, artifact counts, and checksum output.
- Updates JUnit Jupiter to 6.1.3 and the release publisher's `charset-normalizer` to 3.5.1.

Retromod refuses conflicting, mixed-purpose, or ambiguous accessor moves. Automatic scans still leave unknown-version native mods alone. Malformed, newer-only, overlay-based, or conflicting packs stay staged. The changed fire-tick rule and three inverted boolean rules also stay untouched because they need value-aware adapters.

### Snapshot 8, August 17, 2026

A maintenance build. Updates the bytecode library behind every transform, along with logging and build tooling. Nothing changes about which mods translate or which Minecraft versions are supported, and the same jar still runs on Java 17, 21, and 25.

Retromod still builds against the oldest Fabric loader it accepts, so it cannot call an API that an older loader lacks.

Because the change reaches every transform, this build was checked by re-translating mods from scratch on 26.2 Fabric and 26.2 NeoForge clients.

### Snapshot 7, August 12, 2026

- Fixed parameter-capturing Fabric mixins whose annotation keeps a Yarn source selector while the refmap alone identifies the changed target method.
- Carries an exact, unique target parameter-addition proof from refmap remapping into the matching class repair, while preserving the source selector that Mixin expects.
- Repairs `@ModifyReturnValue` and `@ModifyExpressionValue` handlers that capture the complete old target argument list when a proven target change only adds parameters.
- Keeps value-only handlers unchanged and refuses partial, extra, ambiguous, or semantic captures instead of guessing a layout.
- Refuses ambiguous targets, `remap = false`, unsafe parameter annotations, staticness mismatches, and owner mismatches instead of guessing.
- Uses the same repair context for runtime transforms, the CLI, normal and full AOT, and nested jars.
- Recursively transforms Fabric libraries bundled inside other libraries, including their classes, mixins, refmaps, access wideners, and generated helpers.
- Keeps nested helper names unique across the complete archive chain. Runtime recursion is capped at four levels below the outer mod.
- Uses the exact `--mc-jar` index for CLI verification, removing false missing-class reports for current Minecraft classes that are not on the standalone CLI classpath.
- Checks game-owned links inside recursively bundled libraries against the exact target, while intentionally ignoring their optional third-party integrations.
- Keeps DataFixerUpper, SLF4J, Gson, and other Minecraft runtime libraries outside the client jar from appearing as false missing-class issues in executable CLI reports.
- Adapts legacy `super.keyPressed(key, scanCode, modifiers)` calls to construct the 26.x `KeyEvent`, while preserving direct-superclass invocation semantics.
- Recognizes Fabric `mixin.<modid>.json` configs so every listed mixin receives selector repair on official-name hosts.
- Keeps rebuilt Fabric stack-map frames precise when a mod-owned class reaches its Minecraft ancestor through remapped hierarchy names, fixing the Revamped Phantoms `Shockwave` verifier failure.
- Bridges Revamped Phantoms' remaining 26.x entity registration, tag, damage, targeting, nearby-query, and camera links with exact 26.1 and 26.2 API shapes.
- Lets narrowly matched legacy entity renderers satisfy the modern render-state contract without a linkage crash. Their old custom geometry may remain invisible until it receives a real submit-pipeline port.
- Keeps `mixins.<modid>.refmap.json` resources on the CLI refmap path in outer and nested jars.
- Completes AutoClicky's 26.x client calls and GUI input and render bridges, and verifies the exact jar through stable 26.2 client startup.
- Repairs Double Hotbar's complete seven-handler HUD mixin for the 26.1 extraction renames and the 26.2 `Gui` to `Hud` move.
- Repairs inherited intermediary method calls when an exact jar or host hierarchy proves the mod-owned caller is a subclass, fixing ENGRAM's remaining entity world calls.
- Disables ENGRAM's paired optional screenshot mixins together on the verified 1.21.11 host instead of leaving a delayed accessor crash.
- Prevents an old Fabric API staged with a bundle from being translated into a duplicate of the host API.
- Uses Mojang runtime member names for Forge 1.20.6 and newer, fixing CoFH Core's reported Forge 1.21.1 mixin shadow.
- Adapts the removed Forge 1.20.1 channel builder and payload context to Forge 1.20.6 through 1.21.x. Forge 26.x needs a separate event-listener adapter.
- Keeps Forge-only distribution markers on Forge instead of moving them into the NeoForge package.
- Normalizes legacy class-only AccessTransformer descriptor syntax, fixing Mana and Artifice's NeoForge discovery error.
- Repairs Management Wanted's reported abstract tick listeners and several early Forge-to-NeoForge companion links, including promoted loader metadata and discarded message-registration results.
- Clarifies that version-incompatible Forge and NeoForge jars must start in `retromod-input/` or be prepared with the CLI.
- Uses each loader's selected side so a merged Forge server jar cannot make a dedicated server look like a client.

CoFH Core now passes its reported mixin failure and its next removed networking-builder failure on Forge 1.21.1. It is not fully compatible: Minecraft 1.21 replaced subclassed enchantment objects and their static registry with a final, data-driven system, which needs a manual data and behavior port.

The Medieval Origins bundle no longer risks installing a translated duplicate of Fabric API. A full bundle result still requires its matching Origins pre-release plus the missing Spell Engine and Icarus dependencies.

Management Wanted's reported tick-event crash is fixed in the exact three-jar bundle. Complete compatibility remains unconfirmed because its companions still depend on deeper Forge networking and lifecycle behavior, and the current packet bridge does not replay delivery.

### Snapshot 6, August 11, 2026

- Added automatic mixin translation for unique target changes that only add parameters. It covers common `@Inject`, `@Redirect`, `WrapOperation`, `@Overwrite`, invoker, and Fabric refmap cases while refusing ambiguous or semantic changes.
- Added `--mc-jar <target.jar>` to offline `transform`, `batch`, and `aot` commands so they can make the same exact host-method decisions as loader transforms and infer the matching target version.
- Rejected explicit `--target` values that disagree with the version inside `--mc-jar`, preventing mismatched shim and host-method decisions.
- Applied batch verification to unchanged copies as well as transformed outputs.
- Applied documented config defaults during the first Fabric pre-launch, honored `polyfills_enabled` on every loader, and kept manual, reserved, and future config fields when the in-game screen saves.
- Preserved handler parameter annotations, type annotations, local metadata, and stack frames when automatic translation inserts parameters.
- Fixed Dynamic FPS mixins for the added `SoundEngine.play` parameter and the renamed `Window` handle getter. Patch-zero source versions such as `1.21.0` now receive the full shim chain.
- Fixed No Chat Reports mixins for the removed simple-options screen superclass and client command parser invoker.
- Fixed legacy Fabric client tick callbacks registering through an inaccessible event implementation, which left old listeners inert on current Java.
- Fixed legacy overlay getter and setter calls after they moved behind `Minecraft.gui` on 26.2. Chat Bubbles now reaches the title screen, but its removed chat listener and player renderer keep the bubble feature unsupported.
- Removed a stale shim that changed the live `BlockState.getBlock()` call to a nonexistent method.
- Made mixin shadow, accessor, and explicit field selectors owner-aware so a same-named field on another Minecraft class cannot be renamed accidentally.
- Kept constructors out of ordinary fuzzy method repair and migrated fifteen legacy shim registrations to the dedicated constructor path.
- Made generated static Mixin helpers private so current Mixin accepts the bridged Pose constructor and worldgen codec registrars.
- Fixed relocated item-group, server-world, and model-layer callbacks using a different interface identity from Fabric's listener arrays and delayed provider invocation.
- Isolated generated helpers per mod and per nested library across Fabric, CLI, and AOT, while keeping older transformed callback holders compatible.
- Gave each translated legacy HUD callback a unique layer id so multiple mods can render their overlays together.
- Isolated Fabric intermediary and Forge SRG member maps between jars in mixed-loader batches, including standalone AOT and `batch --aot`.
- Extended Forge and NeoForge refmap repair through AOT output and nested jars without changing Fabric intermediary sections.
- Added owner-and-descriptor-aware old-SRG to Forge 1.20.1 target-SRG mapping, covering more than 69,000 exact method and field entries.
- Fixed Forge mixin refmaps keeping old class owners and member names after the mixin class itself was transformed.
- Fixed the removed `BlockBehaviour.Properties.noDrops()` call used by older Forge mods.
- Improved compatibility analysis to identify eager legacy Forge registry entries that require a `DeferredRegister` lifecycle migration.
- Restored NeoForge 26.1 and 26.1.1 release artifacts. The release matrix now requires 69 outputs: 23 Fabric, 23 Forge, 22 NeoForge, and one CLI jar.
- Regenerated `SHA256SUMS.txt` from the current release matrix and required one checksum for every published jar.
- Fixed self-hash verification from launcher paths containing encoded spaces, such as macOS `Application Support`.

YUNG's Better Portals 0.3.9 now passes its reported missing-class failure, old SRG calls, mixin parsing, and `noDrops()` construction call on a real Forge 1.20.1 client. Its next blocker is structural: it creates blocks, fluids, and items in static initializers after modern Forge has frozen the registry. Snapshot 6 reports that limitation clearly. A full fix needs a registry lifecycle port.

The automatic mixin work was checked against the exact No Chat Reports, Simple Voice Chat, Mouse Tweaks, and Dynamic FPS jars, plus a Fabric mixin compiled for 1.20.1. Signature changes that replace or remove parameters, change return values, depend on captured locals, or have more than one possible host target still require a reviewed repair. In snapshot 6, a handler that captured old parameters also remained unchanged when only its refmap, not its annotation text, related a Yarn source name to the current Mojang name. Snapshot 7 fixes that case.

### Snapshot 5, August 10, 2026

- Fixed mod-owned stack-frame merges in the standalone CLI, full AOT worker pool, and recursively nested libraries. Each transform now reads the hierarchy from the jar it is actually rewriting.
- Fixed Patchouli 1.20.1 on Fabric 1.21.11 across its recipe accessors, screen hierarchy, sound accessor, item setup, and old Gson registration. Replaced APIs for ghost buffers, resource-pack books, the animated guide-book model, and its completion predicate are disabled safely. Built-in books and normal rendering remain available.
- Fixed constructor transforms repeatedly spilling unmatched overloads and falsely hitting the five-pass redirect-cycle cap. The Arcanus report now transforms without any cap warnings.
- Fixed ENGRAM 0.8 on Fabric 1.21.11 by translating its entity registration, moved player accessor, attribute holders, raw networking channels, world render event, and verifier-sensitive frames. Its optional offscreen screenshot helper still logs a soft warning for a removed render-hand field.
- Fixed Old 2D Items crashing on Fabric 26.2 by translating its removed render-pipeline builder chain, renamed entity vertex format, and legacy custom shader interface.
- Fixed Pathmind aborting its Fabric client initializer after world tick fields became level tick fields and C2S networking events became serverbound events, plus its custom title button crashing the first menu frame after an offline transform.
- Fixed Caelum's removed NeoForge client reload event and registration call, including packaging its required bridge into offline output jars.
- Fixed exact NeoForge Minecraft ranges such as `[1.21.1]` remaining too strict after an offline transform.
- Fixed mod-owned stack-frame merges in Fabric entrypoint wrapping, Forge and NeoForge transforms, and AOT compilation.
- Added a Forge tick-event split bridge for mods whose listeners were rejected after NeoForge made the shared event abstract.
- Fixed old Forge jars with no explicit Minecraft dependency being misidentified and then receiving no shim chain on patch targets such as Forge 1.20.1.
- Restored offline SRG member remapping for Forge and NeoForge mods targeting the unobfuscated 26.x namespace.
- Added release consistency checks so the CLI, AOT cache, presence packet, POM, build script, badge, and changelog cannot silently disagree on the snapshot version.
- Fixed the release script building all 67 distribution jars twice.

### Snapshot 4, August 2, 2026

- Added real mixin bridges for legacy `MobEffect` shadows and custom `Pose` constructor invokers.
- Added a mixin bridge so custom tree decorators, placers, feature sizes, and block state providers register again.
- Fixed a mod's config screen crashing when its config library moved its own API out from under it.
- Fixed a HUD mixin being rejected because it shadowed a method the HUD rework removed.
- Fixed a Forge client tick event that was mapped to a class NeoForge does not have.
- Fixed mixin member repairs that never reached Fabric mods at runtime because they ran before the name remap.
- Fixed precompiled (AOT) mods losing every mixin, because their selectors were never remapped.
- Fixed precompiled mods skipping the refmap, access widener, and datapack repairs the other paths run.
- Fixed mixins inside a bundled library never being repaired.
- Fixed mods whose mixin config is named `modid.mixin.json` getting no mixin repairs at all.
- Fixed `retromod aot --output` being ignored.
- Added Fabric load-time regression mixins for the new repairs.
- Improved bare selector renames and expanded method-level mixin discovery.
- Expanded Forge SRG mappings and completed more 26.x class moves.
- Fixed frame rebuilding for mod-owned class hierarchies and two loader migration gaps.
- Updated CurseForge publishing and compatibility-report storage.

Some reported mods are improved but not finished. Species 2.3 still has a criterion API gap, Double Hotbar's second hotbar needs a real port because 26.x moved hotbar drawing out of the class it hooks, and a Forge mod that listens for tick events still will not start on NeoForge. The full changelog explains each one.

### Snapshot 3, July 25, 2026

- Brought offline Fabric transforms in line with runtime behavior.
- Fixed nested intermediary class names and several 26.x method and descriptor changes.
- Expanded SRG-to-Mojang coverage through Forge 1.21.8.
- Repaired bare-name mixin selectors using their declared target owner.
- Fixed stack-map frame merges for classes owned by the mod being transformed.
- Added more 26.2 class moves, signature guards, and small removed-API replacements.

This snapshot remains in development. Check the full changelog for individual mod reports and known limitations.

### Snapshot 2, July 14, 2026

- Added world-generation mixin repairs for selected 1.21.5 changes.
- Fixed the registry value getter rename used by structure mods.
- Added trailing-parameter mixin handler repair.
- Introduced mixin discovery and ranking tools for corpus work.

### Snapshot 1, July 11, 2026

- Started repairing mixin handler signatures instead of only disabling bad handlers.
- Added the ValueIO save-data adapter.
- Extended selector remapping to every loader and the CLI.

## 1.2.0, July 9, 2026

The general compatibility update:

- Added Forge 26.2 support and the EventBus 6-to-7 bridge.
- Built the first broad Forge-to-NeoForge migration layer.
- Improved 26.x world generation and jar-in-jar transformation.
- Added a transform-level baseline for Forge 1.12.2 mods.
- Expanded support for old Fabric mods on pre-26.1 hosts.
- Launched Probe and strengthened the community compatibility database.

## 1.1.0, June 17, 2026

- Added first-day Minecraft 26.2 support for Fabric and NeoForge.
- Added many Fabric event and functional-interface bridges.
- Added automatic OpenGL preference for translated mods on 26.2.
- Expanded class moves, polyfills, and loader-specific redirects.
- Launched the compatibility database.

## 1.0.1, May 26, 2026

A small maintenance release after 1.0.0. It corrected early packaging and compatibility issues without changing the overall workflow.

## 1.0.0, May 25, 2026

The first stable release:

- Runtime transformation on Fabric, NeoForge, and Forge
- Version shims and removed-API polyfills
- Metadata patching and backups
- AOT caching, CLI tools, and transform verification
- In-game mod selection and settings

Earlier beta and release-candidate details remain in the [full changelog](https://github.com/Bownlux/Retromod/blob/main/CHANGELOG.md).
