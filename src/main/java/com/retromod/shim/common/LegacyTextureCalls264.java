/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** The texture interfaces and calls 26.4 removed beyond the texture classes {@link Mc26_3To26_4CoreMoves} rebuilds. */
final class LegacyTextureCalls264 {

    static final String HOST = "net/minecraft/client/renderer/texture/";
    static final String REBUILT = RebuiltApiClasses.ROOT + "minecraft/client/renderer/texture/";
    static final String TEXTURES = REBUILT + "LegacyTextures";
    static final String TICKABLE = REBUILT + "LegacyTickableTexture";
    static final String DUMPABLE = REBUILT + "LegacyDumpable";
    static final String ATLASES = REBUILT + "LegacyAtlases";

    private LegacyTextureCalls264() {}

    static void register(RetromodTransformer t) {
        // The interfaces are rebuilt so the old textures and other classes that implement them load.
        RebuiltApiClasses.registerTree(t, TICKABLE);
        RebuiltApiClasses.registerTree(t, DUMPABLE);
        RebuiltApiClasses.registerTree(t, TEXTURES);
        t.registerClassRedirect(HOST + "TickableTexture", TICKABLE);
        // 1.21.1's name, which a NeoForge mod still uses where the 1.21.11 rename has no 26.4 target.
        t.registerClassRedirect(HOST + "Tickable", TICKABLE);
        t.registerClassRedirect(HOST + "Dumpable", DUMPABLE);
        String manager = HOST + "TextureManager";
        String id = "Lnet/minecraft/resources/Identifier;";
        String legacyTexture = "L" + REBUILT + "LegacyAbstractTexture;";
        // A call compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        for (String texture : new String[] {"L" + HOST + "AbstractTexture;", legacyTexture}) {
            t.registerMethodRedirect(manager, "getTexture", "(" + id + texture + ")" + texture, TEXTURES, "getTexture",
                    "(L" + manager + ";" + id + legacyTexture + ")" + legacyTexture, true);
        }
        String lManager = "L" + manager + ";";
        // 26.4 has no texture tick or tick list; an old tickable texture ticks while drawn, and tick() ticks old ones once.
        t.registerMethodRedirect(manager, "tick", "()V", TEXTURES, "tick", "(" + lManager + ")V", true);
        t.registerFieldStaticBridge(manager, "tickableTextures", TEXTURES, "tickableTextures", "(" + lManager + ")Ljava/util/Set;",
                null, null);
        // 26.4 kept byPath under the same name and type, but its values are texture entries, so only older mods read the view.
        t.registerFieldStaticBridge(manager, "byPath", TEXTURES, "byPath", "(" + lManager + ")Ljava/util/Map;", null, null);
        t.limitStaticFieldBridgeToModsBefore(manager, "byPath", "26.4");
        for (String texture : new String[] {"L" + HOST + "AbstractTexture;", legacyTexture}) {
            t.registerMethodRedirect(manager, "safeClose", "(" + id + texture + ")V", TEXTURES, "safeClose",
                    "(" + lManager + id + legacyTexture + ")V", true);
        }
        // The atlas takes the texture manager first now.
        t.registerConstructorRedirect(HOST + "TextureAtlas", "(" + id + ")V", TEXTURES, "newAtlas",
                "(" + id + ")L" + HOST + "TextureAtlas;");
        registerAtlasReads(t);
    }

    // The atlas is no longer a texture; its old texture reads go through the texture resources it hands out.
    private static void registerAtlasReads(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, ATLASES);
        String atlas = HOST + "TextureAtlas";
        String textures = "Lcom/mojang/renderpearl/api/textures/";
        String[][] reads = {
            {"getTexture", textures + "GpuTexture;"}, {"getTextureView", textures + "GpuTextureView;"},
            {"getSampler", textures + "GpuSampler;"}, {"getWidth", "I"}, {"getHeight", "I"},
        };
        for (String[] read : reads) {
            t.registerMethodRedirect(atlas, read[0], "()" + read[1], ATLASES, read[0], "(L" + atlas + ";)" + read[1], true);
        }
    }
}
