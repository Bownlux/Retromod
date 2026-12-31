/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.Opcodes;

/** 26.4 repairs for old GL textures, texture reloads, particles, dispensers and members a rebuilt type entered. */
final class LegacyLinkGaps264 {

    static final String TEXTURE = "net/minecraft/client/renderer/texture/";
    static final String REBUILT_TEXTURE = RebuiltApiClasses.ROOT + "minecraft/client/renderer/texture/";
    static final String PENDING = REBUILT_TEXTURE + "LegacyPendingReload";
    static final String SPRITE_TICKERS = REBUILT_TEXTURE + "LegacySpriteTickers";
    static final String PARTICLES = RebuiltApiClasses.ROOT + "minecraft/client/particle/LegacyParticleResources";
    static final String DISPENSE_METHODS = RebuiltApiClasses.ROOT + "minecraft/core/dispenser/LegacyDispenseMethods";

    private LegacyLinkGaps264() {}

    /** Registers outside the host-code window: every target is a helper compiled against 26.4's shapes. */
    static void register(RetromodTransformer t) {
        LegacyGlTextures264.register(t);
        registerTextureReloads(t);
        registerSpriteTicker(t);
        registerParticles(t);
        registerDispenseMethods(t);
        registerPipelineCompiles(t);
        registerRegionClear(t);
        LegacyRetypedMembers264.register(t);
    }

    // 26.4 loads texture providers itself; an old pending reload loads the texture's contents in the background as before.
    private static void registerTextureReloads(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, PENDING);
        t.registerClassRedirect(TEXTURE + "TextureManager$PendingReload", PENDING);
        String resources = "Lnet/minecraft/server/packs/resources/ResourceManager;";
        String executor = "Ljava/util/concurrent/Executor;";
        String helperDesc = "(" + resources + "L" + REBUILT_TEXTURE + "LegacyReloadableTexture;" + executor + ")L" + PENDING + ";";
        // A call compiled against 26.3 names the old classes until the class moves rewrite them, so both spellings register.
        String[][] spellings = {{TEXTURE + "ReloadableTexture", TEXTURE + "TextureManager$PendingReload"},
                {REBUILT_TEXTURE + "LegacyReloadableTexture", PENDING}};
        // 26.1's form also took the id a missing file's warning named, as rrls calls it.
        String id = "Lnet/minecraft/resources/Identifier;";
        String withIdDesc = "(" + resources + id + "L" + REBUILT_TEXTURE + "LegacyReloadableTexture;" + executor + ")L" + PENDING + ";";
        for (String[] names : spellings) {
            t.registerMethodRedirect(TEXTURE + "TextureManager", "scheduleLoad",
                    "(" + resources + "L" + names[0] + ";" + executor + ")L" + names[1] + ";", PENDING, "scheduleLoad", helperDesc);
            t.registerMethodRedirect(TEXTURE + "TextureManager", "scheduleLoad",
                    "(" + resources + id + "L" + names[0] + ";" + executor + ")L" + names[1] + ";", PENDING, "scheduleLoad", withIdDesc);
        }
    }

    // The 1.17 to 1.19.2 getAnimation keeps its intermediary id, since no 26.x member has it; 26.4 animates sprites itself.
    private static void registerSpriteTicker(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, SPRITE_TICKERS);
        String sprite = TEXTURE + "TextureAtlasSprite";
        String ticker = "L" + REBUILT_TEXTURE + "LegacyTickableTexture;";
        for (String old : new String[] {"L" + TEXTURE + "Tickable;", "L" + TEXTURE + "TickableTexture;", ticker}) {
            t.registerMethodRedirect(sprite, "method_33443", "()" + old, SPRITE_TICKERS, "animationTicker",
                    "(L" + sprite + ";)" + ticker, true);
        }
    }

    // 26.4 builds its provider lookup once from a client registry and keeps sprite sets in a static map by provider key.
    private static void registerParticles(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, PARTICLES);
        String resources = "net/minecraft/client/particle/ParticleResources";
        String lResources = "L" + resources + ";";
        String type = "Lnet/minecraft/core/particles/ParticleType;";
        String provider = "Lnet/minecraft/client/particle/ParticleProvider;";
        String registration = "L" + resources + "$SpriteParticleRegistration;";
        t.registerMethodRedirect(resources, "register", "(" + type + provider + ")V", PARTICLES, "register",
                "(" + lResources + type + provider + ")V", true);
        // The helper takes the registration as an Object, since 26.4 keeps its interface package-private.
        t.registerMethodRedirect(resources, "register", "(" + type + registration + ")V", PARTICLES, "register",
                "(" + lResources + type + "Ljava/lang/Object;)V", true);
        String providers = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;";
        t.registerMethodRedirect(resources, "getProviders", "()" + providers, PARTICLES, "getProviders",
                "(" + lResources + ")" + providers, true);
        t.registerFieldStaticBridge(resources, "spriteSets", PARTICLES, "spriteSets", "(" + lResources + ")Ljava/util/Map;",
                null, null);
        // The bubble's private constructor took a pop chance; 26.3's bubble never popped, so a subclass passes none.
        String bubbleArgs = "(Lnet/minecraft/client/multiplayer/ClientLevel;DDDDDDLnet/minecraft/client/renderer/texture/TextureAtlasSprite;";
        t.registerSuperConstructorAdapter("net/minecraft/client/particle/BubbleColumnUpParticle", bubbleArgs + ")V",
                bubbleArgs + "F)V", mv -> mv.visitInsn(Opcodes.FCONST_0));
    }

    // 26.4 compiles from a create info its pipeline builder makes; an old direct compile takes the old pending pipeline's path.
    private static void registerPipelineCompiles(RetromodTransformer t) {
        String compiles = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyPipelineCompiles";
        RebuiltApiClasses.registerTree(t, compiles);
        String device = "com/mojang/renderpearl/api/device/GpuDevice";
        String executor = "Ljava/util/concurrent/Executor;";
        String future = "Ljava/util/concurrent/CompletableFuture;";
        String pipeline = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
        String shaders = "Lcom/mojang/blaze3d/pipeline/ShaderSource;";
        // A call compiled against 26.3 names renderpearl's classes until the class moves rewrite them, so both spellings register.
        String[][] spellings = {{"Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;", "Lcom/mojang/renderpearl/api/pipeline/ShaderSource;"},
                {pipeline, shaders}};
        for (String[] names : spellings) {
            t.registerMethodRedirect(device, "compilePipeline", "(" + names[0] + names[1] + executor + ")" + future, compiles,
                    "compilePipeline", "(L" + device + ";" + pipeline + shaders + executor + ")" + future, true);
        }
    }

    // 26.4 clears a region through a render pass over an area; the old call clears the textures at that mip level the same way.
    private static void registerRegionClear(RetromodTransformer t) {
        String clears = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRegionClears";
        RebuiltApiClasses.registerTree(t, clears);
        String encoder = "com/mojang/renderpearl/api/commands/CommandEncoder";
        String texture = "Lcom/mojang/renderpearl/api/textures/GpuTexture;";
        String args = texture + "Lorg/joml/Vector4fc;" + texture + "DIIIII";
        t.registerMethodRedirect(encoder, "clearColorAndDepthTextures", "(" + args + ")V", clears, "clearColorAndDepthTextures",
                "(L" + encoder + ";" + args + ")V", true);
    }

    // 26.4 dispenses from a list of behaviors per item; an old caller gets the item's old behavior or one running 26.4's.
    private static void registerDispenseMethods(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, DISPENSE_METHODS);
        String behavior = "L" + RebuiltApiClasses.ROOT + "minecraft/core/dispenser/LegacyDispenseItemBehavior;";
        String level = "Lnet/minecraft/world/level/Level;";
        String stack = "Lnet/minecraft/world/item/ItemStack;";
        String block = "Lnet/minecraft/world/level/block/DispenserBlock;";
        for (String owner : new String[] {"net/minecraft/world/level/block/DispenserBlock", "net/minecraft/world/level/block/DropperBlock"}) {
            for (String old : new String[] {"Lnet/minecraft/core/dispenser/DispenseItemBehavior;", behavior}) {
                t.registerMethodRedirect(owner, "getDispenseMethod", "(" + level + stack + ")" + old, DISPENSE_METHODS,
                        "getDispenseMethod", "(" + block + level + stack + ")" + behavior, true);
                // The 1.20 form, before the level was passed.
                t.registerMethodRedirect(owner, "getDispenseMethod", "(" + stack + ")" + old, DISPENSE_METHODS,
                        "getDispenseMethod", "(" + block + stack + ")" + behavior, true);
            }
        }
    }
}
