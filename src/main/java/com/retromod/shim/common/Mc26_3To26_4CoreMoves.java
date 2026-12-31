/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Maps the vanilla classes and members 26.4 moved, renamed or removed, for every loader. */
public final class Mc26_3To26_4CoreMoves {

    static final String MTH = "net/minecraft/util/Mth";
    static final String LEGACY_MTH = RebuiltApiClasses.ROOT + "minecraft/util/LegacyMth";
    static final String SOUND_HOLDERS = RebuiltApiClasses.ROOT + "minecraft/sounds/LegacySoundHolders";
    static final String GUI_EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    static final String GUI_PIPELINES = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyGuiPipelines";
    private static final String OLD_PIPELINE = "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;";
    private static final String PIPELINE = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";

    private Mc26_3To26_4CoreMoves() {}

    /** Registers every 26.4 change, through each loader's own shim since ShimRegistry searches per loader. */
    public static void register(RetromodTransformer t) {
        // A mod's mixin of a member 26.4 removed may reach it through the same bridge as the mod's own code.
        t.registerAlsoForMixins(() -> registerStep(t));
    }

    private static void registerStep(RetromodTransformer t) {
        // Retromod's own rebuilt classes are compiled against 26.3's members, so they take these repairs too.
        t.registerAlsoForHostCode(() -> registerAll(t));
        t.registerHostCodeAdapter(LegacyGuiExtract264Adapter.FLAG, LegacyGuiExtract264Adapter::apply);
        LegacyCommands264.register(t);
        // Most argument types became singletons with a private constructor.
        LegacyArgumentSingletons264.register(t);
        // An old hook on a method 26.4 moved to another class follows it into a new mixin.
        LegacyMovedMethods264.register(t);
        LegacyLinkGaps264.register(t);
        LegacyArgumentsAndFields264.register(t);
        LegacySilentRenames264.register(t);
        LegacyPrivateFieldRenames264.register(t);
        // SpriteSet.size and StringRepresentableArgument.type became abstract; old sprite sets and enum arguments get them.
        LegacyAddedAbstractMethods.register(t, "26.4");
    }

    private static void registerAll(RetromodTransformer t) {
        // The class moves come from the 26.3 and 26.4 client jars. Each old name is in 26.3 and not
        // 26.4, each new name the reverse, and each pairing has the same simple name and is the only
        // 26.4 class with it. A move restores linkage, not behavior.
        registerRenderLibraryMovesBack(t);
        registerVanillaMoves(t);
        registerClamp(t);
        // Screen and widget render methods take only the extractor, which now carries the mouse and tick.
        LegacyGuiExtract264Adapter.register(t);
        registerGuiPipelines(t);
        registerSoundHolders(t);
        LegacyMembers264.register(t);
        LegacyHostLibraries264.register(t);
        registerTextures(t);
        registerSoundTypes(t);
        LegacyBlockSoundEvents264.register(t);
        registerDyeColors(t);
        LegacyTabTitle264Adapter.register(t);
        registerHoveredSlot(t);
        LegacyHostMembers264.register(t);
        LegacyOldGui264.register(t);
        LegacyRenderPipelines264.register(t);
        LegacyWorldContent264.register(t);
        LegacyRenderLowLevel264.register(t);
    }

    // The hovered slot became a protected widget getter; the old field goes through the rebuilt reader, and a screen
    // that works out its own hovered slot writes it there.
    private static void registerHoveredSlot(RetromodTransformer t) {
        String hovered = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/inventory/LegacyHoveredSlot";
        RebuiltApiClasses.registerTree(t, hovered);
        String screen = "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen";
        String slot = "Lnet/minecraft/world/inventory/Slot;";
        t.registerTypedFieldStaticBridge(screen, "hoveredSlot", slot, hovered, "hoveredSlot", "(L" + screen + ";)" + slot,
                "setHoveredSlot", "(L" + screen + ";" + slot + ")V");
    }

    // DyeColor lost its color getters; 26.4 keeps the same values in tables keyed by dye.
    private static void registerDyeColors(RetromodTransformer t) {
        String dye = "net/minecraft/world/item/DyeColor";
        String colors = RebuiltApiClasses.ROOT + "minecraft/world/item/LegacyDyeColors";
        RebuiltApiClasses.registerTree(t, colors);
        String lDye = "L" + dye + ";";
        String mapColor = "Lnet/minecraft/world/level/material/MapColor;";
        String[][] getters = {
            {"getTextureDiffuseColor", "I", "textureDiffuseColor"}, {"getFireworkColor", "I", "fireworkColor"},
            {"getTextColor", "I", "textColor"}, {"getMapColor", mapColor, "mapColor"},
            {"getTerracottaColor", mapColor, "terracottaColor"},
        };
        for (String[] getter : getters) {
            t.registerMethodRedirect(dye, getter[0], "()" + getter[1], colors, getter[2], "(" + lDye + ")" + getter[1], true);
        }
        t.registerMethodRedirect(dye, "byFireworkColor", "(I)" + lDye, colors, "byFireworkColor", "(I)" + lDye);
    }

    // Block sounds became data-driven sets named by key; the rebuilt SoundType carries the key for each old constant.
    private static void registerSoundTypes(RetromodTransformer t) {
        String host = "net/minecraft/world/level/block/SoundType";
        String rebuilt = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType";
        RebuiltApiClasses.registerTree(t, rebuilt);
        t.registerClassRedirect(host, rebuilt);
        String properties = "net/minecraft/world/level/block/state/BlockBehaviour$Properties";
        String state = "net/minecraft/world/level/block/state/BlockState";
        String lRebuilt = "L" + rebuilt + ";";
        String placeArgs = "Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;";
        // A call compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        for (String type : new String[] {"L" + host + ";", lRebuilt}) {
            t.registerMethodRedirect(properties, "sound", "(" + type + ")L" + properties + ";", rebuilt, "sound",
                    "(L" + properties + ";" + lRebuilt + ")L" + properties + ";", true);
            t.registerMethodRedirect(state, "getSoundType", "()" + type, rebuilt, "of", "(L" + state + ";)" + lRebuilt, true);
            // NeoForge's level-aware form, gone in NeoForge 26.4.
            t.registerMethodRedirect(state, "getSoundType", "(" + placeArgs + ")" + type, rebuilt, "of",
                    "(L" + state + ";" + placeArgs + ")" + lRebuilt, true);
        }
    }

    // 26.4 replaced the texture classes with texture providers and handles; the old classes are rebuilt on top.
    private static void registerTextures(RetromodTransformer t) {
        String host = "net/minecraft/client/renderer/texture/";
        String rebuilt = RebuiltApiClasses.ROOT + "minecraft/client/renderer/texture/";
        String[][] classes = {
            {"AbstractTexture", "LegacyAbstractTexture"}, {"DynamicTexture", "LegacyDynamicTexture"},
            {"ReloadableTexture", "LegacyReloadableTexture"}, {"SimpleTexture", "LegacySimpleTexture"},
        };
        for (String[] pair : classes) {
            RebuiltApiClasses.registerTree(t, rebuilt + pair[1]);
            t.registerClassRedirect(host + pair[0], rebuilt + pair[1]);
        }
        String textures = rebuilt + "LegacyTextures";
        RebuiltApiClasses.registerTree(t, textures);
        String manager = host + "TextureManager";
        String lManager = "L" + manager + ";";
        String id = "Lnet/minecraft/resources/Identifier;";
        String abstractTexture = "L" + rebuilt + "LegacyAbstractTexture;";
        String reloadable = "L" + rebuilt + "LegacyReloadableTexture;";
        // A call compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        for (String[] names : new String[][] {{host + "AbstractTexture", host + "ReloadableTexture"},
                {rebuilt + "LegacyAbstractTexture", rebuilt + "LegacyReloadableTexture"}}) {
            String oldAbstract = "L" + names[0] + ";";
            String oldReloadable = "L" + names[1] + ";";
            // Object, because the texture can be a TextureAtlas, which 26.4 made no texture.
            t.registerMethodRedirect(manager, "register", "(" + id + oldAbstract + ")V", textures, "register",
                    "(" + lManager + id + "Ljava/lang/Object;)V", true);
            t.registerMethodRedirect(manager, "getTexture", "(" + id + ")" + oldAbstract, textures, "getTexture",
                    "(" + lManager + id + ")" + abstractTexture, true);
            t.registerMethodRedirect(manager, "registerAndLoad", "(" + id + oldReloadable + ")V", textures, "registerAndLoad",
                    "(" + lManager + id + reloadable + ")V", true);
        }
        t.registerMethodRedirect(manager, "registerForNextReload", "(" + id + ")V", textures, "registerForNextReload",
                "(" + lManager + id + ")V", true);
        t.registerMethodRedirect(manager, "release", "(" + id + ")V", textures, "release", "(" + lManager + id + ")V", true);
        String encoder = "com/mojang/renderpearl/api/commands/CommandEncoder";
        String gpuTexture = "Lcom/mojang/renderpearl/api/textures/GpuTexture;";
        String image = "Lcom/mojang/blaze3d/platform/NativeImage;";
        t.registerMethodRedirect(encoder, "writeToTexture", "(" + gpuTexture + image + ")V", textures, "writeToTexture",
                "(L" + encoder + ";" + gpuTexture + image + ")V", true);
    }

    // SoundEvents declares its registered sounds as Holder instead of Holder.Reference; old reads get the reference back.
    private static void registerSoundHolders(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SOUND_HOLDERS);
        t.registerStaticFieldTypeDrift("net/minecraft/sounds/SoundEvents", "Lnet/minecraft/core/Holder$Reference;",
                "Lnet/minecraft/core/Holder;", SOUND_HOLDERS, "reference",
                "(Lnet/minecraft/core/Holder;)Lnet/minecraft/core/Holder$Reference;");
    }

    // GUI draws take a GuiPipeline, and the GUI pipelines left RenderPipelines for GuiPipeline's own constants.
    private static void registerGuiPipelines(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, GUI_PIPELINES);
        String id = "Lnet/minecraft/resources/Identifier;";
        String sprite = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;";
        String setup = "Lnet/minecraft/client/gui/render/TextureSetup;";
        String[][] calls = {
            {"blit", id + "IIFFIIII"}, {"blit", id + "IIFFIIIII"}, {"blit", id + "IIFFIIIIII"}, {"blit", id + "IIFFIIIIIII"},
            {"blitSprite", sprite + "IIII"}, {"blitSprite", sprite + "IIIII"},
            {"blitSprite", id + "IIII"}, {"blitSprite", id + "IIIIF"}, {"blitSprite", id + "IIIII"},
            {"blitSprite", id + "IIIIIIII"}, {"blitSprite", id + "IIIIIIIII"},
            {"fill", "IIIII"}, {"fill", setup + "IIII"},
        };
        for (String[] call : calls) {
            String helperDesc = "(L" + GUI_EXTRACTOR + ";" + PIPELINE + call[1] + ")V";
            // A call compiled against 26.3 names the moved pipeline class; after the move back it names the restored one.
            for (String pipeline : new String[] {OLD_PIPELINE, PIPELINE}) {
                t.registerMethodRedirect(GUI_EXTRACTOR, call[0], "(" + pipeline + call[1] + ")V",
                        GUI_PIPELINES, call[0], helperDesc, true);
            }
        }
        String[][] constants = {
            {"GUI", "gui"}, {"GUI_INVERT", "guiInvert"}, {"GUI_TEXT_HIGHLIGHT", "guiTextHighlight"},
            {"GUI_TEXTURED", "guiTextured"}, {"GUI_TEXTURED_PREMULTIPLIED_ALPHA", "guiTexturedPremultipliedAlpha"},
            {"GUI_OPAQUE_TEXTURED_BACKGROUND", "guiOpaqueTexturedBackground"}, {"GUI_NAUSEA_OVERLAY", "guiNauseaOverlay"},
            {"GUI_TEXT", "guiText"}, {"GUI_TEXT_GRAYSCALE", "guiTextGrayscale"},
        };
        for (String owner : new String[] {"net/minecraft/client/renderer/RenderPipelines",
                "net/minecraft/client/renderer/pipeline/RenderPipelines"}) {
            for (String[] constant : constants) {
                t.registerStandInStaticFieldBridge(owner, constant[0], GUI_PIPELINES, constant[1], "()" + PIPELINE);
            }
        }
    }

    // 26.3 moved these from blaze3d to renderpearl and 26.4 moved them back to the same names.
    private static void registerRenderLibraryMovesBack(RetromodTransformer t) {
        t.registerClassMoveBack("com/mojang/renderpearl/api/pipeline/RenderPipeline",
                "com/mojang/blaze3d/pipeline/RenderPipeline");
        t.registerClassMoveBack("com/mojang/renderpearl/api/pipeline/RenderPipeline$Builder",
                "com/mojang/blaze3d/pipeline/RenderPipeline$Builder");
        t.registerClassMoveBack("com/mojang/renderpearl/api/pipeline/RenderPipeline$Snippet",
                "com/mojang/blaze3d/pipeline/RenderPipeline$Snippet");
        t.registerClassMoveBack("com/mojang/renderpearl/api/vertex/VertexFormat",
                "com/mojang/blaze3d/vertex/VertexFormat");
        t.registerClassMoveBack("com/mojang/renderpearl/api/vertex/VertexFormat$Builder",
                "com/mojang/blaze3d/vertex/VertexFormat$Builder");
        t.registerClassMoveBack("com/mojang/renderpearl/api/vertex/VertexFormatElement",
                "com/mojang/blaze3d/vertex/VertexFormatElement");
    }

    private static void registerVanillaMoves(RetromodTransformer t) {
        t.registerClassRedirect("com/mojang/blaze3d/systems/ScissorState", "com/mojang/renderpearl/util/ScissorState");
        t.registerClassRedirect("com/mojang/renderpearl/api/pipeline/ShaderSource",
                "com/mojang/blaze3d/pipeline/ShaderSource");
        t.registerClassRedirect("com/mojang/renderpearl/api/pipeline/ShaderSource$CachedIncludeSource",
                "com/mojang/blaze3d/pipeline/ShaderSource$CachedIncludeSource");
        String spv = "com/mojang/renderpearl/backend/api/SpvModule";
        String spvNew = "com/mojang/renderpearl/api/pipeline/SpvModule";
        for (String suffix : new String[] {"", "$Reflection", "$Reflection$Descriptor", "$Reflection$InterfaceVariable",
                "$Reflection$PushConstant", "$Reflection$Type"}) {
            t.registerClassRedirect(spv + suffix, spvNew + suffix);
        }
        t.registerClassRedirect("com/mojang/renderpearl/frontend/shaders/GlslCompiler",
                "com/mojang/blaze3d/pipeline/GlslCompiler");
        t.registerClassRedirect("com/mojang/renderpearl/frontend/shaders/PipelineBuilder",
                "com/mojang/blaze3d/pipeline/PipelineBuilder");
        t.registerClassRedirect("net/minecraft/client/renderer/RenderPipelines",
                "net/minecraft/client/renderer/pipeline/RenderPipelines");
        t.registerClassRedirect("net/minecraft/commands/synchronization/ArgumentUtils", "net/minecraft/commands/ArgumentUtils");
        t.registerClassRedirect("net/minecraft/commands/synchronization/SuggestionProviders",
                "net/minecraft/commands/suggestions/SuggestionProviders");
        String packs = "net/minecraft/server/packs/";
        String server = "net/minecraft/client/resources/server/";
        for (String name : new String[] {"DownloadCacheCleaner", "DownloadCacheCleaner$1",
                "DownloadCacheCleaner$PathAndPriority", "DownloadCacheCleaner$PathAndTime", "DownloadQueue",
                "DownloadQueue$BatchConfig", "DownloadQueue$BatchResult", "DownloadQueue$DownloadRequest",
                "DownloadQueue$FileInfoEntry", "DownloadQueue$LogEntry"}) {
            t.registerClassRedirect(packs + name, server + name);
        }
        t.registerClassRedirect("net/minecraft/util/CryptException", "net/minecraft/util/crypto/CryptException");
        t.registerClassRedirect("net/minecraft/world/level/NoiseColumn", "net/minecraft/world/level/levelgen/NoiseColumn");
    }

    // Mth.clamp is gone. Java's Math.clamp throws when min is above max, so the old overloads are rebuilt.
    private static void registerClamp(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, LEGACY_MTH);
        for (String desc : new String[] {"(III)I", "(JJJ)J", "(FFF)F", "(DDD)D"}) {
            t.registerMethodRedirect(MTH, "clamp", desc, LEGACY_MTH, "clamp", desc);
        }
    }
}
