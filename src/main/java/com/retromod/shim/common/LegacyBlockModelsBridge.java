/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;
import java.util.function.Function;

/** Serves 1.21.5 to 1.21.11 block model, model part and sprite getter calls on 26.x clients, where models give materials. */
public final class LegacyBlockModelsBridge {

    public static final String FLAG = "legacy-block-models";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/client/model/LegacyBlockModels";
    static final String MODEL = "net/minecraft/client/renderer/block/dispatch/BlockStateModel";
    static final String PART = "net/minecraft/client/renderer/block/dispatch/BlockStateModelPart";
    static final String SPRITE = "net/minecraft/client/renderer/texture/TextureAtlasSprite";
    static final String BAKED_MATERIAL = "net/minecraft/client/resources/model/sprite/Material$Baked";
    static final String BAKER = "net/minecraft/client/resources/model/ModelBaker";
    static final String SPRITE_GETTER = "net/minecraft/client/resources/model/sprite/SpriteGetter";
    static final String SPRITE_ID = "net/minecraft/client/resources/model/sprite/SpriteId";
    static final String DEBUG_NAME = "net/minecraft/client/resources/model/ModelDebugName";
    static final String SLOTS_BUILDER = "net/minecraft/client/resources/model/sprite/TextureSlots$Data$Builder";
    static final String MODEL_MANAGER = "net/minecraft/client/resources/model/ModelManager";
    static final String IDENTIFIER = "net/minecraft/resources/Identifier";
    // 26.1 made models and parts give a material, so only mods built before it call these.
    static final String FIRST_WITHOUT = "26.1";

    /** {26.x owner, 1.21.11 owner, name, descriptor}: the calls the helper answers with the receiver first. */
    static final String[][] CALLS = {
        {MODEL, "net/minecraft/client/renderer/block/model/BlockStateModel", "particleIcon", "()L" + SPRITE + ";"},
        {PART, "net/minecraft/client/renderer/block/model/BlockModelPart", "particleIcon", "()L" + SPRITE + ";"},
        {MODEL, "net/minecraft/client/renderer/block/model/BlockStateModel", "collectParts",
            "(Lnet/minecraft/util/RandomSource;)Ljava/util/List;"},
        // The baker's sprite getter read sprites by atlas and texture; 26.x bakers hand out materials by texture.
        {BAKER, BAKER, "sprites", "()L" + SPRITE_GETTER + ";"},
        {SPRITE_GETTER, "net/minecraft/client/resources/model/SpriteGetter", "get",
            "(L" + SPRITE_ID + ";L" + DEBUG_NAME + ";)L" + SPRITE + ";"},
        {SLOTS_BUILDER, "net/minecraft/client/renderer/block/model/TextureSlots$Data$Builder", "addTexture",
            "(Ljava/lang/String;L" + SPRITE_ID + ";)L" + SLOTS_BUILDER + ";"},
    };

    private LegacyBlockModelsBridge() {}

    /** Registers each call the host lacks whose helper links there, and the member adapter where its helpers do. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        // Only a client whose models give a particle material instead of a particle sprite, as 26.1 and newer do.
        if (host.apply(MODEL) == null) return;
        RebuiltHostLinks.Pruned helpers = RebuiltHostLinks.prune(List.of(HELPER), host);
        LegacyVanillaGapsOlderHosts.Members m = new LegacyVanillaGapsOlderHosts.Members(t, host, helpers);
        if (!m.lacks(MODEL, "particleIcon", "()L" + SPRITE + ";")) return;
        for (String[] call : CALLS) {
            if (!m.receiver(call[0], call[2], call[3], FIRST_WITHOUT, HELPER) || call[1].equals(call[0])) continue;
            // The class move to the 26.x name may run before or after the call is matched, so the 1.21.11 owner is keyed too.
            t.registerMethodRedirect(call[1], call[2], call[3], HELPER, call[2], "(L" + call[0] + ";" + call[3].substring(1), true);
            t.limitRedirectToModsBefore(call[1], call[2], call[3], FIRST_WITHOUT);
        }
        if (host.apply(MODEL_MANAGER) != null && !m.has(MODEL_MANAGER, "BLOCK_OR_ITEM")
                && m.keeps(HELPER, "blockOrItem", "()L" + IDENTIFIER + ";")) {
            t.registerFieldRedirect(MODEL_MANAGER, "BLOCK_OR_ITEM", "L" + IDENTIFIER + ";", HELPER, "blockOrItem", "()L" + IDENTIFIER + ";");
        }
        // An old model or part gets particleMaterial and materialFlags from its own particleIcon, where both helpers link.
        if (m.keeps(HELPER, "particleMaterial", "(L" + SPRITE + ";)L" + BAKED_MATERIAL + ";")
                && m.keeps(HELPER, "materialFlags", "(L" + MODEL + ";)I") && m.keeps(HELPER, "materialFlags", "(L" + PART + ";)I")) {
            t.enablePostProcess(FLAG);
        }
        helpers.register(t);
    }
}
