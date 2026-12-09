/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Calls into members 26.4 reshaped that mods and Retromod's own rebuilt classes both make. */
public final class LegacyHostMembers264 {

    private static final String PROVIDER = "Lnet/minecraft/core/HolderLookup$Provider;";
    private static final String GETTER_PROVIDER = "Lnet/minecraft/core/HolderGetter$Provider;";
    private static final String REGISTRY_ACCESS = "Lnet/minecraft/core/RegistryAccess;";

    // Members whose registry provider parameter 26.4 widened from HolderLookup.Provider to its supertype
    // HolderGetter.Provider, read from the 26.3 and 26.4 jars. An old argument still fits, so only the
    // descriptor changes. %P is the old provider and %M is net/minecraft/.
    private static final String[][] WIDENED_PROVIDER = {
        {"client/player/inventory/Hotbar", "load", "(%P)Ljava/util/List;"},
        {"commands/arguments/item/ItemParser", "<init>", "(%P)V"},
        {"core/Cloner", "clone", "(Ljava/lang/Object;%P%P)Ljava/lang/Object;"},
        {"data/DataProvider", "saveStable", "(L%Mdata/CachedOutput;%PLcom/mojang/serialization/Codec;Ljava/lang/Object;Ljava/nio/file/Path;)Ljava/util/concurrent/CompletableFuture;"},
        {"resources/RegistryOps", "create", "(Lcom/mojang/serialization/DynamicOps;%P)L%Mresources/RegistryOps;"},
        {"resources/RegistryOps", "injectRegistryContext", "(Lcom/mojang/serialization/Dynamic;%P)Lcom/mojang/serialization/Dynamic;"},
        {"util/RegistryContextSwapper", "swapTo", "(Lcom/mojang/serialization/Codec;Ljava/lang/Object;%P)Lcom/mojang/serialization/DataResult;"},
        {"world/item/component/WrittenBookContent", "resolve", "(L%Mnetwork/chat/ResolutionContext;%P)L%Mworld/item/component/WrittenBookContent;"},
        {"world/item/component/WrittenBookContent", "resolveForItem", "(L%Mworld/item/ItemStack;L%Mnetwork/chat/ResolutionContext;%P)Z"},
        {"world/level/block/entity/BannerBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/BeaconBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/BlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/BlockEntity", "loadStatic", "(L%Mcore/BlockPos;L%Mworld/level/block/state/BlockState;L%Mnbt/CompoundTag;%P)L%Mworld/level/block/entity/BlockEntity;"},
        {"world/level/block/entity/BlockEntity", "saveCustomOnly", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/BlockEntity", "saveWithFullMetadata", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/BlockEntity", "saveWithoutMetadata", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/BrushableBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/CampfireBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/ConduitBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/CreakingHeartBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/DecoratedPotBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/JigsawBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/ShelfBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/SignBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/SkullBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/SpawnerBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/StructureBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/TestBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/TestInstanceBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/TheEndGatewayBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/TrialSpawnerBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/entity/vault/VaultBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/block/piston/PistonMovingBlockEntity", "getUpdateTag", "(%P)L%Mnbt/CompoundTag;"},
        {"world/level/levelgen/structure/structures/RuinedPortalPiece", "<init>", "(%PL%Mworld/level/levelgen/structure/templatesystem/StructureTemplateManager;L%Mcore/BlockPos;L%Mworld/level/levelgen/structure/structures/RuinedPortalPiece$VerticalPlacement;L%Mworld/level/levelgen/structure/structures/RuinedPortalPiece$Properties;L%Mresources/Identifier;L%Mworld/level/levelgen/structure/templatesystem/StructureTemplate;L%Mworld/level/block/Rotation;L%Mworld/level/block/Mirror;L%Mcore/BlockPos;)V"},
        {"world/level/storage/LevelStorageSource", "readExistingSavedData", "(L%Mworld/level/storage/LevelStorageSource$LevelStorageAccess;%PL%Mworld/level/saveddata/SavedDataType;)Lcom/mojang/serialization/DataResult;"},
        {"world/level/storage/SavedDataStorage", "<init>", "(Ljava/nio/file/Path;Lcom/mojang/datafixers/DataFixer;%P)V"},
        {"world/level/storage/TagValueInput", "create", "(L%Mutil/ProblemReporter;%PL%Mnbt/CompoundTag;)L%Mworld/level/storage/ValueInput;"},
        {"world/level/storage/TagValueOutput", "createWithContext", "(L%Mutil/ProblemReporter;%P)L%Mworld/level/storage/TagValueOutput;"},
    };

    // Members whose RegistryAccess parameter 26.4 widened to HolderGetter.Provider, read the same way. %R is the old type.
    private static final String[][] WIDENED_REGISTRY_ACCESS = {
        {"client/gui/screens/PresetFlatWorldScreen$PresetsList", "<init>", "(L%Mclient/gui/screens/PresetFlatWorldScreen;%RL%Mworld/flag/FeatureFlagSet;)V"},
        {"client/player/inventory/Hotbar", "storeFrom", "(L%Mworld/entity/player/Inventory;%R)V"},
        {"network/chat/ChatType", "bind", "(L%Mresources/ResourceKey;%RL%Mnetwork/chat/Component;)L%Mnetwork/chat/ChatType$Bound;"},
        {"server/dedicated/DedicatedServerProperties", "reload", "(%RLjava/util/Properties;)L%Mserver/dedicated/DedicatedServerProperties;"},
        {"server/dedicated/DedicatedServerProperties", "reload", "(%RLjava/util/Properties;)L%Mserver/dedicated/Settings;"},
        {"server/dedicated/Settings", "reload", "(%RLjava/util/Properties;)L%Mserver/dedicated/Settings;"},
        {"server/dedicated/Settings$MutableValue", "update", "(%RLjava/lang/Object;)L%Mserver/dedicated/Settings;"},
        {"world/damagesource/DamageSources", "<init>", "(%R)V"},
        {"world/item/enchantment/EnchantmentHelper", "enchantItemFromProvider", "(L%Mworld/item/ItemStack;%RL%Mresources/ResourceKey;L%Mworld/DifficultyInstance;L%Mutil/RandomSource;)V"},
        {"world/level/chunk/storage/SectionStorage", "<init>", "(L%Mworld/level/chunk/storage/SimpleRegionStorage;Lcom/mojang/serialization/Codec;Ljava/util/function/Function;Ljava/util/function/BiFunction;Ljava/util/function/Function;%RL%Mworld/level/chunk/storage/ChunkIOErrorReporter;L%Mworld/level/LevelHeightAccessor;)V"},
        {"world/level/levelgen/structure/Structure$GenerationContext", "<init>", "(%RL%Mworld/level/chunk/ChunkGenerator;L%Mworld/level/biome/BiomeSource;L%Mworld/level/biome/Climate$Sampler;L%Mworld/level/levelgen/RandomState;L%Mworld/level/levelgen/structure/templatesystem/StructureTemplateManager;JL%Mworld/level/ChunkPos;L%Mworld/level/LevelHeightAccessor;Ljava/util/function/Predicate;)V"},
        {"world/level/levelgen/structure/StructureCheck", "<init>", "(L%Mworld/level/chunk/storage/ChunkScanAccess;%RL%Mworld/level/levelgen/structure/templatesystem/StructureTemplateManager;L%Mresources/ResourceKey;L%Mworld/level/chunk/ChunkGenerator;L%Mworld/level/levelgen/RandomState;L%Mworld/level/LevelHeightAccessor;L%Mworld/level/biome/BiomeSource;JLcom/mojang/datafixers/DataFixer;)V"},
        {"world/level/storage/LevelStorageSource", "writeWorldGenSettings", "(%RLjava/nio/file/Path;L%Mworld/level/levelgen/WorldGenSettings;)V"},
    };

    private LegacyHostMembers264() {}

    public static void register(RetromodTransformer t) {
        widen(t, WIDENED_PROVIDER, "%P", PROVIDER);
        widen(t, WIDENED_REGISTRY_ACCESS, "%R", REGISTRY_ACCESS);
        // Old overrides of the widened members get the 26.4 forms too.
        LegacyProviderOverride264Adapter.register(t);
        LegacyItems264.register(t);
        LegacyBlocks264.register(t);
        LegacyRegistryWorldgen264.register(t);
        LegacyClient264.register(t);
        // Retromod's rebuilt slots and fluid helper, and the mods that make the same calls.
        LegacySlotSection264Adapter.register(t);
        LegacyFluidBuckets264.register(t);
    }

    // Each row's old argument still fits the wider parameter, so only the descriptor changes.
    private static void widen(RetromodTransformer t, String[][] members, String placeholder, String oldType) {
        for (String[] member : members) {
            String owner = "net/minecraft/" + member[0];
            String oldDesc = member[2].replace(placeholder, oldType).replace("L%M", "Lnet/minecraft/");
            t.registerMethodRedirect(owner, member[1], oldDesc, owner, member[1], oldDesc.replace(oldType, GETTER_PROVIDER));
        }
    }
}
