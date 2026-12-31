/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.function.Function;

/** Client, component and entity type members 26.3 removed or reshaped, answered on its new shapes for mods built for 26.2 or older. */
public final class LegacyReshapedMembers263 {

    static final String ROOT = RebuiltApiClasses.ROOT + "minecraft/";
    static final String PATCHES = ROOT + "core/component/LegacyComponentPatches";
    static final String SIGN_TEXT = ROOT + "client/gui/screens/inventory/LegacySignScreenText";
    static final String LAYER_QUADS = ROOT + "client/renderer/item/LegacyItemLayerQuads";
    static final String MATERIALS = ROOT + "client/resources/model/LegacyQuadMaterialInfos";
    static final String TYPES = ROOT + "world/entity/LegacyEntityTypeConstructors";

    static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    static final String PATCH = "net/minecraft/core/component/DataComponentPatch";
    static final String SIGN_SCREEN = "net/minecraft/client/gui/screens/inventory/AbstractSignEditScreen";
    static final String LAYER = "net/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState";
    static final String MATERIAL = "net/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo";
    static final String ENTITY_TYPE = "net/minecraft/world/entity/EntityType";

    static final String WRAP_ARGS = "(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/FormattedText;IIII";
    static final String L_SIGN_TEXT = "Lnet/minecraft/world/level/block/entity/SignText;";
    static final String OLD_MATERIAL = "(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;"
            + "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lnet/minecraft/client/renderer/rendertype/RenderType;IZI)V";
    static final String NEW_MATERIAL = "(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;"
            + "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;Lnet/minecraft/client/renderer/rendertype/RenderType;"
            + "Lnet/minecraft/client/renderer/rendertype/RenderType;Lnet/minecraft/client/renderer/rendertype/RenderType;"
            + "ILnet/minecraft/core/Direction;I)V";
    private static final String TYPE_HEAD = "(Lnet/minecraft/world/entity/EntityType$EntityFactory;"
            + "Lnet/minecraft/world/entity/MobCategory;ZZZZ";
    private static final String TYPE_TAIL = "Lnet/minecraft/world/entity/EntityDimensions;FIILjava/lang/String;"
            + "Ljava/util/Optional;Lnet/minecraft/world/flag/FeatureFlagSet;Z";
    static final String OLD_TYPE = TYPE_HEAD + "Lcom/google/common/collect/ImmutableSet;" + TYPE_TAIL + ")V";
    static final String TAG_TYPE = TYPE_HEAD + "Lnet/minecraft/tags/TagKey;" + TYPE_TAIL + ")V";
    static final String NEW_TYPE = TYPE_HEAD + "Lnet/minecraft/tags/TagKey;" + TYPE_TAIL + "Z)V";

    private LegacyReshapedMembers263() {}

    /** Registers each bridge whose old member the host lacks; offline, from a 26.3 target. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        registerWordWrap(t, host.apply(EXTRACTOR));
        registerPatchEntries(t, host.apply(PATCH));
        registerSignScreen(t, host.apply(SIGN_SCREEN));
        registerLayerQuads(t, host.apply(LAYER));
        registerMaterials(t, host.apply(MATERIAL));
        registerEntityTypes(t, host.apply(ENTITY_TYPE));
    }

    // Word-wrapped text answers the height it drew; an old call that returned nothing drops the answer.
    static void registerWordWrap(RetromodTransformer t, ClassNode extractor) {
        for (String args : new String[] {WRAP_ARGS + ")", WRAP_ARGS + "Z)"}) {
            boolean reshaped = lacksMethod(extractor, "textWithWordWrap", args + "V")
                    && hasMethodOrUnread(extractor, "textWithWordWrap", args + "I");
            if (!reshaped) continue;
            t.registerConvertingRedirect(EXTRACTOR, "textWithWordWrap", args + "V", EXTRACTOR, "textWithWordWrap", args + "I",
                    0, Opcodes.POP);
        }
    }

    // A patch keeps a removed component as a marker now; the rebuilt entries read its split instead.
    static void registerPatchEntries(RetromodTransformer t, ClassNode patch) {
        if (!lacksMethod(patch, "entrySet", "()Ljava/util/Set;")) return;
        RebuiltApiClasses.registerTree(t, PATCHES);
        t.registerMethodRedirect(PATCH, "entrySet", "()Ljava/util/Set;", PATCHES, "entrySet", "(L" + PATCH + ";)Ljava/util/Set;", true);
    }

    // The sign screen edits one side's slot in a mutable text; the old flag and text fields read and write those.
    static void registerSignScreen(RetromodTransformer t, ClassNode screen) {
        if (!lacksField(screen, "isFrontText")) return;
        RebuiltApiClasses.registerTree(t, SIGN_TEXT);
        String self = "(L" + SIGN_SCREEN + ";";
        t.registerTypedFieldStaticBridge(SIGN_SCREEN, "isFrontText", "Z", SIGN_TEXT, "isFrontText", self + ")Z", null, null);
        t.registerTypedFieldStaticBridge(SIGN_SCREEN, "text", L_SIGN_TEXT, SIGN_TEXT, "text", self + ")" + L_SIGN_TEXT,
                "setText", self + L_SIGN_TEXT + ")V");
    }

    // A layer's quads are set whole and split by blending; the old list writes each change back that way.
    static void registerLayerQuads(RetromodTransformer t, ClassNode layer) {
        if (!lacksMethod(layer, "prepareQuadList", "()Ljava/util/List;")) return;
        RebuiltApiClasses.registerTree(t, LAYER_QUADS);
        t.registerMethodRedirect(LAYER, "prepareQuadList", "()Ljava/util/List;", LAYER_QUADS, "prepareQuadList",
                "(L" + LAYER + ";)Ljava/util/List;", true);
    }

    // A quad material also names its glint render types and a shade direction in place of the shade flag.
    static void registerMaterials(RetromodTransformer t, ClassNode material) {
        if (!lacksMethod(material, "<init>", OLD_MATERIAL) || !hasMethodOrUnread(material, "<init>", NEW_MATERIAL)) return;
        RebuiltApiClasses.registerTree(t, MATERIALS);
        t.registerConstructorRedirect(MATERIAL, OLD_MATERIAL, MATERIALS, "materialInfo",
                OLD_MATERIAL.replace(")V", ")L" + MATERIAL + ";"));
    }

    // The type takes a delta tracking flag now, after 26.2 made block immunity a tag; the rebuilt constructors keep the old blocks.
    static void registerEntityTypes(RetromodTransformer t, ClassNode entityType) {
        if (!hasMethodOrUnread(entityType, "<init>", NEW_TYPE)) return;
        for (String old : new String[] {OLD_TYPE, TAG_TYPE}) {
            if (!lacksMethod(entityType, "<init>", old)) continue;
            RebuiltApiClasses.registerTree(t, TYPES);
            t.registerConstructorRedirect(ENTITY_TYPE, old, TYPES, "entityType", old.replace(")V", ")L" + ENTITY_TYPE + ";"));
        }
    }

    /** Whether the host class lacks the method; an unreadable one lacks it from 26.3 on. */
    static boolean lacksMethod(ClassNode owner, String name, String desc) {
        if (owner == null) return from263();
        return owner.methods.stream().noneMatch(method -> method.name.equals(name) && method.desc.equals(desc));
    }

    /** Whether the host class has the method the rebuilt member calls; an unreadable one has it from 26.3 on. */
    static boolean hasMethodOrUnread(ClassNode owner, String name, String desc) {
        if (owner == null) return from263();
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    /** Whether the host class lacks the field; an unreadable one lacks it from 26.3 on. */
    static boolean lacksField(ClassNode owner, String name) {
        if (owner == null) return from263();
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name)) return false;
        }
        return true;
    }

    private static boolean from263() {
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.3") >= 0;
    }
}
