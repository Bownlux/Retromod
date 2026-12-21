/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

import java.util.List;

/** Keeps the Yarn class names that registered class moves also use out of a newer Yarn-built mod's mixin selectors. */
public final class YarnSelectorNames {

    // From 1.17 only Yarn-built mods name these classes: Fabric mods, and Architectury's Forge mods with their searge
    // refmaps. The 1.12.2 to 1.16.5 MCP mods that share many of the names keep the moves, as the 1.16.5 step's own rule.
    static final String FIRST_KEEPING_VERSION = "1.17";

    // Yarn names some class move keys on: the 1.16.5 step's moves, ItemPolyfill and the other 1.12.2 MCP polyfills
    // (MCP and Yarn share many names), the Fabric API moves and the stray Yarn references of the 26.1 move table.
    // A Yarn name that is also a Mojang runtime name, such as com/mojang/blaze3d or 26.x's SoulParticle, is left out:
    // a newer mod names that class by its runtime name in a selector that has no refmap entry.
    static final List<String> NAMES = List.of(
            "net/minecraft/block/Block",
            "net/minecraft/block/BlockState",
            "net/minecraft/block/Blocks",
            "net/minecraft/block/Material",
            "net/minecraft/client/MinecraftClient",
            "net/minecraft/client/gui/hud/InGameHud",
            "net/minecraft/client/gui/screen/Screen",
            "net/minecraft/client/render/VertexConsumer",
            "net/minecraft/client/render/VertexConsumerProvider",
            "net/minecraft/client/render/entity/model/EntityModel",
            "net/minecraft/client/util/math/MatrixStack",
            "net/minecraft/entity/Entity",
            "net/minecraft/entity/EntityType",
            "net/minecraft/entity/LivingEntity",
            "net/minecraft/entity/player/PlayerEntity",
            "net/minecraft/item/Item",
            "net/minecraft/item/Item$Settings",
            "net/minecraft/item/ItemStack",
            "net/minecraft/item/Items",
            "net/minecraft/network/ClientConnection",
            "net/minecraft/resource/featuretoggle/FeatureFlags",
            "net/minecraft/text/Text$Serializer",
            "net/minecraft/util/Identifier",
            "net/minecraft/util/math/BlockPos",
            "net/minecraft/util/math/Box",
            "net/minecraft/util/math/ChunkPos",
            "net/minecraft/util/math/Direction",
            "net/minecraft/util/math/MathHelper",
            "net/minecraft/util/math/Matrix4f",
            "net/minecraft/util/math/Quaternion",
            "net/minecraft/util/math/Vec2f",
            "net/minecraft/util/math/Vec3d",
            "net/minecraft/util/math/Vec3i",
            "net/minecraft/util/registry/Registry",
            "net/minecraft/util/registry/RegistryEntry",
            "net/minecraft/util/registry/RegistryKey",
            "net/minecraft/world/World",
            "net/minecraft/world/WorldView",
            "net/minecraft/world/biome/Biome",
            "net/minecraft/world/chunk/Chunk",
            "net/minecraft/world/chunk/WorldChunk",
            "net/minecraft/world/dimension/DimensionType",
            "net/minecraft/world/gen/feature/StructureFeature");

    private YarnSelectorNames() {}

    /** Registers the keep rule for every name; every loader's path calls it for every mod, so the game and the CLI agree. */
    public static void register(RetromodTransformer transformer) {
        // A Yarn-built mod's selector is its refmap key, and a key rewritten by a class move finds no refmap entry.
        for (String name : NAMES) transformer.keepDevNameInNewerSelectors(name, FIRST_KEEPING_VERSION);
    }
}
