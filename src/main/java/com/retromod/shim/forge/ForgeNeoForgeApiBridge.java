/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.forge.capability.LegacyCapabilitySynthetics;
import com.retromod.util.McReflect;
import com.retromod.util.RetromodLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Forge 1.20.1 APIs that NeoForge kept under a new name or package, plus the capability system it
 * removed (#306, #308).
 *
 * <p>Each rename applies only when the NeoForge class exists on the host, so a later NeoForge that
 * drops one of them leaves the old reference failing visibly instead of naming a missing class.
 * The shapes were compared against NeoForge 21.1: the moved interfaces keep the method names and
 * descriptors a Forge mod overrides or calls.
 */
public final class ForgeNeoForgeApiBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-ForgeNeoApi");

    private static final String FORGE = "net/minecraftforge/";
    private static final String NEO = "net/neoforged/neoforge/";

    /** Forge path to NeoForge path, both relative to their package roots. */
    static final String[][] MOVES = {
            // Client extension interfaces. A Forge Item hands one out through initializeClient,
            // which ClientExtensionsBridge routes to NeoForge's RegisterClientExtensionsEvent.
            {"client/extensions/common/IClientItemExtensions", "client/extensions/common/IClientItemExtensions"},
            {"client/extensions/common/IClientItemExtensions$FontContext", "client/extensions/common/IClientItemExtensions$FontContext"},
            {"client/extensions/common/IClientBlockExtensions", "client/extensions/common/IClientBlockExtensions"},
            {"client/extensions/common/IClientFluidTypeExtensions", "client/extensions/common/IClientFluidTypeExtensions"},
            {"client/extensions/common/IClientMobEffectExtensions", "client/extensions/common/IClientMobEffectExtensions"},
            {"client/IItemDecorator", "client/IItemDecorator"},
            {"client/model/geometry/IGeometryLoader", "client/model/geometry/IGeometryLoader"},
            {"client/model/geometry/IUnbakedGeometry", "client/model/geometry/IUnbakedGeometry"},
            {"client/model/geometry/IGeometryBakingContext", "client/model/geometry/IGeometryBakingContext"},
            // The same private EFFECTS map and getForType, which MCreator's sky light code reads by reflection (#406).
            {"client/DimensionSpecialEffectsManager", "client/DimensionSpecialEffectsManager"},
            // Forge's pre-damage hook; NeoForge's is cancellable with the same getters.
            {"event/entity/living/LivingAttackEvent", "event/entity/living/LivingIncomingDamageEvent"},
            // NeoForge fires the tick for every entity; LegacyLivingTickAdapter keeps Forge's
            // living-only delivery.
            {"event/entity/living/LivingEvent$LivingTickEvent", "event/tick/EntityTickEvent$Pre"},
            {"event/entity/player/PlayerSleepInBedEvent", "event/entity/player/CanPlayerSleepEvent"},
            {"registries/RegisterEvent", "registries/RegisterEvent"},
            {"registries/RegisterEvent$RegisterHelper", "registries/RegisterEvent$RegisterHelper"},
            // Same constructor: volume, pitch, and five sound suppliers.
            {"common/util/ForgeSoundType", "common/util/DeferredSoundType"},
            // Same methods; Forge's static registry calls go through LegacyBrewingRegistryBridge.
            {"common/brewing/IBrewingRecipe", "common/brewing/IBrewingRecipe"},
            {"common/brewing/BrewingRecipe", "common/brewing/BrewingRecipe"},
            // Mixin targets and world modifiers.
            {"common/CreativeModeTabRegistry", "common/CreativeModeTabRegistry"},
            {"common/world/ModifiableStructureInfo", "common/world/ModifiableStructureInfo"},
            {"common/world/ModifiableStructureInfo$StructureInfo", "common/world/ModifiableStructureInfo$StructureInfo"},
            {"common/world/ModifiableStructureInfo$StructureInfo$Builder", "common/world/ModifiableStructureInfo$StructureInfo$Builder"},
            // The permission API kept every member an old mod calls; checked against NeoForge 21.1 and 26.3.
            {"server/permission/PermissionAPI", "server/permission/PermissionAPI"},
            {"server/permission/nodes/PermissionNode", "server/permission/nodes/PermissionNode"},
            {"server/permission/nodes/PermissionNode$PermissionResolver", "server/permission/nodes/PermissionNode$PermissionResolver"},
            {"server/permission/nodes/PermissionType", "server/permission/nodes/PermissionType"},
            {"server/permission/nodes/PermissionTypes", "server/permission/nodes/PermissionTypes"},
            {"server/permission/nodes/PermissionDynamicContext", "server/permission/nodes/PermissionDynamicContext"},
            {"server/permission/nodes/PermissionDynamicContextKey", "server/permission/nodes/PermissionDynamicContextKey"},
            {"server/permission/events/PermissionGatherEvent", "server/permission/events/PermissionGatherEvent"},
            {"server/permission/events/PermissionGatherEvent$Nodes", "server/permission/events/PermissionGatherEvent$Nodes"},
            {"server/permission/events/PermissionGatherEvent$Handler", "server/permission/events/PermissionGatherEvent$Handler"},
            {"server/permission/handler/IPermissionHandler", "server/permission/handler/IPermissionHandler"},
            {"server/permission/handler/IPermissionHandlerFactory", "server/permission/handler/IPermissionHandlerFactory"},
            {"server/permission/handler/DefaultPermissionHandler", "server/permission/handler/DefaultPermissionHandler"},
            {"server/permission/exceptions/UnregisteredPermissionException", "server/permission/exceptions/UnregisteredPermissionException"},
            {"common/world/StructureModifier", "common/world/StructureModifier"},
            // A structure modifier's phase and spawn override builders, the same on NeoForge 21.1 to 26.3.
            {"common/world/StructureModifier$Phase", "common/world/StructureModifier$Phase"},
            {"common/world/StructureSettingsBuilder", "common/world/StructureSettingsBuilder"},
            {"common/world/StructureSettingsBuilder$StructureSpawnOverrideBuilder",
                    "common/world/StructureSettingsBuilder$StructureSpawnOverrideBuilder"},
            // A mod's own biome modifier: the same interface, phases, and builders. Its serializer
            // becomes a MapCodec as it registers (LegacyLootModifierCodecs).
            {"common/world/BiomeModifier", "common/world/BiomeModifier"},
            {"common/world/BiomeModifier$Phase", "common/world/BiomeModifier$Phase"},
            {"common/world/ModifiableBiomeInfo", "common/world/ModifiableBiomeInfo"},
            {"common/world/ModifiableBiomeInfo$BiomeInfo", "common/world/ModifiableBiomeInfo$BiomeInfo"},
            {"common/world/ModifiableBiomeInfo$BiomeInfo$Builder", "common/world/ModifiableBiomeInfo$BiomeInfo$Builder"},
            {"common/world/BiomeGenerationSettingsBuilder", "common/world/BiomeGenerationSettingsBuilder"},
            {"common/world/MobSpawnSettingsBuilder", "common/world/MobSpawnSettingsBuilder"},
            {"common/world/ClimateSettingsBuilder", "common/world/ClimateSettingsBuilder"},
            {"common/world/BiomeSpecialEffectsBuilder", "common/world/BiomeSpecialEffectsBuilder"},
            {"common/world/ForgeBiomeModifiers", "common/world/BiomeModifiers"},
            {"common/world/ForgeBiomeModifiers$AddFeaturesBiomeModifier", "common/world/BiomeModifiers$AddFeaturesBiomeModifier"},
            {"common/world/ForgeBiomeModifiers$RemoveFeaturesBiomeModifier", "common/world/BiomeModifiers$RemoveFeaturesBiomeModifier"},
            {"common/world/ForgeBiomeModifiers$AddSpawnsBiomeModifier", "common/world/BiomeModifiers$AddSpawnsBiomeModifier"},
            {"common/world/ForgeBiomeModifiers$RemoveSpawnsBiomeModifier", "common/world/BiomeModifiers$RemoveSpawnsBiomeModifier"},
            {"common/world/ForgeBiomeModifiers$AddCarversBiomeModifier", "common/world/BiomeModifiers$AddCarversBiomeModifier"},
            // Fluids: ForgeFlowingFluid became BaseFlowingFluid with the same nested types.
            {"fluids/FluidType", "fluids/FluidType"},
            {"fluids/FluidType$Properties", "fluids/FluidType$Properties"},
            {"fluids/FluidType$DripstoneDripInfo", "fluids/FluidType$DripstoneDripInfo"},
            {"fluids/ForgeFlowingFluid", "fluids/BaseFlowingFluid"},
            {"fluids/ForgeFlowingFluid$Properties", "fluids/BaseFlowingFluid$Properties"},
            {"fluids/ForgeFlowingFluid$Source", "fluids/BaseFlowingFluid$Source"},
            {"fluids/ForgeFlowingFluid$Flowing", "fluids/BaseFlowingFluid$Flowing"},
            {"fluids/FluidUtil", "fluids/FluidUtil"},
            // Tool actions were renamed item abilities with the same constants.
            {"common/ToolActions", "common/ItemAbilities"},
            {"common/ToolAction", "common/ItemAbility"},
            {"common/IForgeShearable", "common/IShearable"},
            {"common/util/Lazy", "common/util/Lazy"},
            // getCurrentServer, the same static method.
            {"server/ServerLifecycleHooks", "server/ServerLifecycleHooks"},
            {"common/util/FakePlayer", "common/util/FakePlayer"},
            {"common/util/FakePlayerFactory", "common/util/FakePlayerFactory"},
            // The shapeless matcher a recipe that reads an item handler matches its inputs with.
            {"common/util/RecipeMatcher", "common/util/RecipeMatcher"},
            // Global loot modifiers. NeoForge reads their serializers as MapCodecs, which
            // LegacyLootModifierCodecs converts as the mod registers them.
            {"common/loot/IGlobalLootModifier", "common/loot/IGlobalLootModifier"},
            {"common/loot/LootModifier", "common/loot/LootModifier"},
            {"common/loot/LootTableIdCondition", "common/loot/LootTableIdCondition"},
            {"common/loot/LootTableIdCondition$Builder", "common/loot/LootTableIdCondition$Builder"},
            {"common/loot/CanToolPerformAction", "common/loot/CanItemPerformAbility"},
            // Handler types. ForgeCapabilitiesShim maps these too, but only from 1.21.11.
            {"items/IItemHandler", "items/IItemHandler"},
            {"items/ItemStackHandler", "items/ItemStackHandler"},
            {"items/SlotItemHandler", "items/SlotItemHandler"},
            {"fluids/FluidStack", "fluids/FluidStack"},
            {"fluids/capability/IFluidHandler", "fluids/capability/IFluidHandler"},
            {"fluids/capability/IFluidHandlerItem", "fluids/capability/IFluidHandlerItem"},
            {"fluids/capability/templates/FluidTank", "fluids/capability/templates/FluidTank"},
            {"energy/IEnergyStorage", "energy/IEnergyStorage"},
            {"energy/EnergyStorage", "energy/EnergyStorage"},
            {"client/model/IDynamicBakedModel", "client/model/IDynamicBakedModel"},
            {"items/IItemHandlerModifiable", "items/IItemHandlerModifiable"},
            {"items/ItemHandlerHelper", "items/ItemHandlerHelper"},
            {"items/wrapper/InvWrapper", "items/wrapper/InvWrapper"},
            {"items/wrapper/SidedInvWrapper", "items/wrapper/SidedInvWrapper"},
            {"items/wrapper/CombinedInvWrapper", "items/wrapper/CombinedInvWrapper"},
            {"items/wrapper/RangedWrapper", "items/wrapper/RangedWrapper"},
            // Data generation, which only runs in a datagen launch but is linked by the mod's
            // GatherDataEvent listener.
            {"common/data/ExistingFileHelper", "common/data/ExistingFileHelper"},
            {"common/data/ExistingFileHelper$ResourceType", "common/data/ExistingFileHelper$ResourceType"},
            {"common/data/ExistingFileHelper$IResourceType", "common/data/ExistingFileHelper$IResourceType"},
            {"common/data/ForgeAdvancementProvider", "common/data/AdvancementProvider"},
            {"common/data/DatapackBuiltinEntriesProvider", "common/data/DatapackBuiltinEntriesProvider"},
            {"common/data/BlockTagsProvider", "common/data/BlockTagsProvider"},
            {"client/model/generators/ConfiguredModel$Builder", "client/model/generators/ConfiguredModel$Builder"},
            {"client/model/generators/VariantBlockStateBuilder$PartialBlockstate", "client/model/generators/VariantBlockStateBuilder$PartialBlockstate"},
            {"common/data/ForgeAdvancementProvider$AdvancementGenerator", "common/data/AdvancementProvider$AdvancementGenerator"},
            {"client/model/generators/ModelProvider", "client/model/generators/ModelProvider"},
            {"client/model/generators/ModelBuilder", "client/model/generators/ModelBuilder"},
            {"client/model/generators/BlockModelBuilder", "client/model/generators/BlockModelBuilder"},
            {"client/model/generators/ItemModelBuilder", "client/model/generators/ItemModelBuilder"},
            {"client/model/generators/ModelFile", "client/model/generators/ModelFile"},
            {"client/model/generators/ModelFile$ExistingModelFile", "client/model/generators/ModelFile$ExistingModelFile"},
            {"client/model/generators/ModelFile$UncheckedModelFile", "client/model/generators/ModelFile$UncheckedModelFile"},
            {"client/model/generators/BlockStateProvider", "client/model/generators/BlockStateProvider"},
            {"client/model/generators/BlockModelProvider", "client/model/generators/BlockModelProvider"},
            {"client/model/generators/ItemModelProvider", "client/model/generators/ItemModelProvider"},
            {"client/model/generators/ConfiguredModel", "client/model/generators/ConfiguredModel"},
            {"client/model/generators/VariantBlockStateBuilder", "client/model/generators/VariantBlockStateBuilder"},
    };

    /**
     * Moves outside NeoForge's package root: FML's SPI. The 1.20.5 vanilla spawn types and the
     * spawn placement event are left to {@link com.retromod.shim.common.LegacySpawnPlacementTypeBridge}
     * and {@link ForgeNeoForgeSameShapeMoves}, which own those renames on every host.
     */
    static final String[][] ABSOLUTE_MOVES = {
            {"net/minecraftforge/forgespi/language/IModFileInfo", "net/neoforged/neoforgespi/language/IModFileInfo"},
            {"net/minecraftforge/forgespi/locating/IModFile", "net/neoforged/neoforgespi/locating/IModFile"},
            // Annotation scans (YUNG's API finds its auto-registered fields this way); same records on NeoForge.
            {"net/minecraftforge/forgespi/language/ModFileScanData", "net/neoforged/neoforgespi/language/ModFileScanData"},
            {"net/minecraftforge/forgespi/language/ModFileScanData$AnnotationData",
                    "net/neoforged/neoforgespi/language/ModFileScanData$AnnotationData"},
            {"net/minecraftforge/forgespi/language/ModFileScanData$ClassData",
                    "net/neoforged/neoforgespi/language/ModFileScanData$ClassData"},
            // A mod's own entries (getModId, getVersion, getOwningFile, getFilePath, getFileName); same members
            // on FancyModLoader 4 and 12, and LegacyModFileBridge answers findResource where 1.21.9 dropped it.
            {"net/minecraftforge/fml/loading/moddiscovery/ModInfo", "net/neoforged/fml/loading/moddiscovery/ModInfo"},
            {"net/minecraftforge/fml/loading/moddiscovery/ModFile", "net/neoforged/fml/loading/moddiscovery/ModFile"},
            {"net/minecraftforge/forgespi/language/IConfigurable", "net/neoforged/neoforgespi/language/IConfigurable"},
    };

    /**
     * Forge events NeoForge deleted without a replacement. A stand-in event lets the mod's
     * listener class register; the listener never runs, as nothing fires the event.
     */
    static final String[] REMOVED_EVENTS = {
            "net/minecraftforge/event/entity/player/FillBucketEvent",
            // NeoForge's CanContinueSleepingEvent has a different contract (a boolean, no result).
            "net/minecraftforge/event/entity/player/SleepingTimeCheckEvent",
    };

    /** Forge interfaces NeoForge deleted that mods only test with {@code instanceof}. */
    static final String[] REMOVED_MARKERS = {
            "net/minecraftforge/common/IPlantable",
            "net/minecraftforge/fluids/IFluidBlock",
    };

    private ForgeNeoForgeApiBridge() {}

    /** Called by {@link Forge_1_20_to_NeoForge_1_21} on a NeoForge host. */
    public static void register(RetromodTransformer transformer) {
        if (!McReflect.isNeoForge()) return;

        registerEventBusSubscriber(transformer);
        int moved = registerMoves(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        // The item, fluid and energy handlers, which also move where NeoForge 26.3 removed them or no host is readable.
        moved += ForgeTransferApiMoves.register(transformer);
        registerClassOwners(transformer, ForgeNeoForgeApiBridge::hostDeclaresClass);
        moved += registerAbsoluteMoves(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        registerRemovedMarkers(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        registerRemovedEvents(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        registerArchitecturyEventBuses(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        LegacyCapabilitySynthetics.register(transformer);
        // SidedInvWrapper.create returned Forge's lazy handlers, which NeoForge has no form of.
        LegacySidedInvWrapperBridge.register(transformer);
        // ForgeChunkManager became ticket controllers that each mod registers while the game loads.
        LegacyForgeChunkManagerBridge.register(transformer);
        LegacyCustomRegistryBridge.register(transformer);
        LegacyEntityClientFactoryBridge.register(transformer);
        com.retromod.shim.forge.capability.ForgeCapabilityStorage.listen();
        registerEventCalls(transformer);
        LegacyForgeHooksBridge.register(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        LegacyForgeHooksBridge.registerClientHooks(transformer, com.retromod.core.ClassResourceInspector::read);
        // After register, so a moved ForgeHooks member also matches the call the class rename produced.
        LegacyForgeHooksBridge.registerMovedHooks(transformer, com.retromod.core.ClassResourceInspector::read);
        LegacyFluidSupplierBridge.register(transformer);
        LegacyForgeModAttributes.register(transformer);
        LegacyForgeModFluids.register(transformer);
        LegacyRenamedEventsBridge.register(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        LegacyNetworkHooksBridge.registerNeoForge(transformer);
        com.retromod.shim.neoforge.LegacyBurnTimeBridge.registerForgeHooksRead(transformer, com.retromod.core.ClassResourceInspector::read);
        // Forge's forge: tag constants became NeoForge c: constants, many under new names.
        LegacyNeoForgeTagsBridge.register(transformer);
        registerStrictIngredient(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        registerHolderTagCheck(transformer);
        registerCombinedIngredients(transformer, ForgeNeoForgeApiBridge::hostHasClass);
        // Forge's own ingredients and their serializers become NeoForge custom ingredients and ingredient types.
        LegacyNeoIngredientBridge.register(transformer);
        LOGGER.debug(RetromodLog.DETAIL, "Bridged {} renamed Forge API classes and the Forge capability system", moved);
    }

    static final String HOLDER = "net/minecraft/core/Holder";
    static final String HOLDER_TAG_CHECK = "(Lnet/minecraft/tags/TagKey;)Z";

    /** Forge's {@code holder.containsTag(tag)}, which Villager Recruits checks a biome with (#394), is {@code is(tag)} on NeoForge. */
    static void registerHolderTagCheck(RetromodTransformer transformer) {
        org.objectweb.asm.tree.ClassNode holder = com.retromod.core.ClassResourceInspector.read(HOLDER);
        if (holder != null && holder.methods.stream().anyMatch(method -> method.name.equals("containsTag"))) return;
        transformer.registerMethodRedirect(HOLDER, "containsTag", HOLDER_TAG_CHECK, HOLDER, "is", HOLDER_TAG_CHECK);
        // A call through a holder's own type, such as Holder.Reference, takes the same check.
        transformer.registerInheritedMethodRedirect(HOLDER, "containsTag", HOLDER_TAG_CHECK, HOLDER, "is", HOLDER_TAG_CHECK);
    }

    static final String STRICT_INGREDIENT = "net/minecraftforge/common/crafting/StrictNBTIngredient";
    static final String STRICT_HELPER = "com/retromod/generated/LegacyStrictIngredient";

    /**
     * Forge's {@code StrictNBTIngredient.of(stack)}, which brewing recipes use for a potion input,
     * is NeoForge's strict {@code DataComponentIngredient}. Callers only ever pass it on as an
     * {@code Ingredient}, so the type becomes {@code Ingredient}.
     */
    static void registerStrictIngredient(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostHasClass) {
        String components = NEO + "common/crafting/DataComponentIngredient";
        if (!hostHasClass.test(components)) return;
        String stack = "Lnet/minecraft/world/item/ItemStack;";
        String ingredient = "net/minecraft/world/item/crafting/Ingredient";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC
                | org.objectweb.asm.Opcodes.ACC_FINAL | org.objectweb.asm.Opcodes.ACC_SUPER,
                STRICT_HELPER, null, "java/lang/Object", null);
        org.objectweb.asm.MethodVisitor of = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC
                | org.objectweb.asm.Opcodes.ACC_STATIC, "of", "(" + stack + ")L" + ingredient + ";", null, null);
        of.visitCode();
        of.visitInsn(org.objectweb.asm.Opcodes.ICONST_1);
        of.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        of.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, components, "of",
                "(Z" + stack + ")L" + ingredient + ";", false);
        of.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        of.visitMaxs(0, 0);
        of.visitEnd();
        cw.visitEnd();
        transformer.registerSyntheticClass(STRICT_HELPER, cw.toByteArray());
        transformer.registerMethodRedirect(STRICT_INGREDIENT, "of", "(" + stack + ")L" + STRICT_INGREDIENT + ";",
                STRICT_HELPER, "of", "(" + stack + ")L" + ingredient + ";");
        transformer.registerClassRedirect(STRICT_INGREDIENT, ingredient);
    }

    /**
     * Forge's compound, intersection and difference factories are NeoForge's, which return an
     * {@code Ingredient}. NeoForge's {@code Ingredient} is final, so a mod's own subclass of the old
     * compound extends the compound {@link LegacyNeoIngredientBridge} rebuilds on NeoForge 1.21.11 and newer.
     */
    static void registerCombinedIngredients(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostHasClass) {
        String ingredient = "net/minecraft/world/item/crafting/Ingredient";
        String fromArray = "([L" + ingredient + ";)L" + ingredient + ";";
        for (String name : new String[]{"CompoundIngredient", "IntersectionIngredient"}) {
            String neo = NEO + "common/crafting/" + name;
            if (hostHasClass.test(neo)) {
                transformer.registerMethodRedirect(FORGE + "common/crafting/" + name, "of", fromArray, neo, "of", fromArray);
            }
        }
        // The old difference factory returned its own type, which becomes Ingredient like the strict one above.
        String difference = NEO + "common/crafting/DifferenceIngredient";
        if (!hostHasClass.test(difference)) return;
        String old = FORGE + "common/crafting/DifferenceIngredient";
        String pair = "(L" + ingredient + ";L" + ingredient + ";)";
        transformer.registerMethodRedirect(old, "of", pair + "L" + old + ";", difference, "of", pair + "L" + ingredient + ";");
        transformer.registerClassRedirect(old, ingredient);
    }

    /**
     * {@code @Mod.EventBusSubscriber} became the top-level {@code @EventBusSubscriber}. Without the
     * rename NeoForge never sees the annotation and none of the class's listeners are registered.
     * NeoForge 21.1 picks the bus from each listener's event type, so Forge's {@code bus = FORGE}
     * value is never read.
     */
    static void registerEventBusSubscriber(RetromodTransformer transformer) {
        transformer.registerClassRedirect("net/minecraftforge/fml/common/Mod$EventBusSubscriber",
                "net/neoforged/fml/common/EventBusSubscriber");
        transformer.registerClassRedirect("net/minecraftforge/fml/common/Mod$EventBusSubscriber$Bus",
                "net/neoforged/fml/common/EventBusSubscriber$Bus");
    }

    /**
     * Forge's {@code IEventBus.post} returned the cancel flag; NeoForge's returns the event. Forge's
     * {@code register(instance)} skipped static handlers; NeoForge's rejects the instance, and it
     * rejects a second {@code DeferredRegister.register(bus)}. The cancellation calls themselves
     * are rewritten by {@link LegacyEventCancelAdapter}.
     */
    static void registerEventCalls(RetromodTransformer transformer) {
        com.retromod.core.SyntheticEmbedder.registerClassResource(transformer,
                LegacyEventCancelAdapter.HELPER, com.retromod.shim.forge.embedded.LegacyEventCalls.class);
        transformer.registerMethodRedirect("net/neoforged/bus/api/IEventBus", "post",
                "(Lnet/neoforged/bus/api/Event;)Z",
                LegacyEventCancelAdapter.HELPER, "post", "(Ljava/lang/Object;Ljava/lang/Object;)Z", true);
        // Forge's sleep check set its veto through setResult; NeoForge names it setProblem.
        transformer.registerMethodRedirect("net/neoforged/neoforge/event/entity/player/CanPlayerSleepEvent",
                "setResult", "(Lnet/minecraft/world/entity/player/Player$BedSleepingProblem;)V",
                "net/neoforged/neoforge/event/entity/player/CanPlayerSleepEvent", "setProblem",
                "(Lnet/minecraft/world/entity/player/Player$BedSleepingProblem;)V");
        transformer.registerMethodRedirect("net/neoforged/neoforge/event/entity/player/CanPlayerSleepEvent",
                "getResultStatus", "()Lnet/minecraft/world/entity/player/Player$BedSleepingProblem;",
                "net/neoforged/neoforge/event/entity/player/CanPlayerSleepEvent", "getProblem",
                "()Lnet/minecraft/world/entity/player/Player$BedSleepingProblem;");
        transformer.registerMethodRedirect("net/neoforged/bus/api/IEventBus", "register",
                "(Ljava/lang/Object;)V",
                LegacyEventCancelAdapter.HELPER, "register", "(Ljava/lang/Object;Ljava/lang/Object;)V", true);
        // Forge let a mod put the same DeferredRegister on its bus more than once; NeoForge throws.
        transformer.registerMethodRedirect("net/neoforged/neoforge/registries/DeferredRegister", "register",
                "(Lnet/neoforged/bus/api/IEventBus;)V",
                LegacyEventCancelAdapter.HELPER, "registerDeferredRegister",
                "(Ljava/lang/Object;Ljava/lang/Object;)V", true);
    }

    static int registerMoves(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostHasClass) {
        int moved = 0;
        for (String[] move : MOVES) {
            String target = NEO + move[1];
            if (!hostHasClass.test(target)) {
                LOGGER.debug("Host has no {}; leaving {} unbridged", target, FORGE + move[0]);
                continue;
            }
            transformer.registerClassRedirect(FORGE + move[0], target);
            moved++;
        }
        return moved;
    }

    /**
     * Marks every moved owner the host declares as a class. Forge's {@code Lazy} was an
     * interface and NeoForge's is a final class, so {@code Lazy.of} and {@code get} calls must
     * become class calls or the mod fails to link.
     */
    static void registerClassOwners(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostDeclaresClass) {
        for (String[] move : MOVES) {
            String target = NEO + move[1];
            if (hostDeclaresClass.test(target)) transformer.registerClassOwner(target);
        }
    }

    private static boolean hostDeclaresClass(String internalName) {
        org.objectweb.asm.tree.ClassNode node = com.retromod.core.ClassResourceInspector.read(internalName);
        return node != null && (node.access & org.objectweb.asm.Opcodes.ACC_INTERFACE) == 0;
    }

    /**
     * Architectury 9 for Forge made a mod hand over its event bus through {@code EventBuses};
     * Architectury 13 for NeoForge finds the bus itself and keeps only the lookups, under
     * {@code EventBusesHooks}. Registration becomes a no-op and the lookups move.
     */
    static void registerArchitecturyEventBuses(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostHasClass) {
        String forge = "dev/architectury/platform/forge/EventBuses";
        String hooks = "dev/architectury/platform/hooks/EventBusesHooks";
        if (hostHasClass.test(forge) || !hostHasClass.test(hooks)) return;
        transformer.registerClassRedirect(forge, hooks);
        String bus = "Lnet/neoforged/bus/api/IEventBus;";
        transformer.registerMethodRedirect(hooks, "registerModEventBus", "(Ljava/lang/String;" + bus + ")V",
                LegacyEventCancelAdapter.HELPER, "ignoreModEventBus", "(Ljava/lang/String;Ljava/lang/Object;)V");
        transformer.registerMethodRedirect(hooks, "onRegistered", "(Ljava/lang/String;Ljava/util/function/Consumer;)V",
                hooks, "whenAvailable", "(Ljava/lang/String;Ljava/util/function/Consumer;)V");
    }

    static int registerAbsoluteMoves(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostHasClass) {
        int moved = 0;
        for (String[] move : ABSOLUTE_MOVES) {
            if (hostHasClass.test(move[0]) || !hostHasClass.test(move[1])) continue;
            transformer.registerClassRedirect(move[0], move[1]);
            moved++;
        }
        registerAttributeOperationRenames(transformer);
        return moved;
    }

    /** 1.20.5 renamed the attribute operations, on Forge and NeoForge alike; the enum and its order are unchanged. */
    public static void registerAttributeOperationRenames(RetromodTransformer transformer) {
        String operation = "net/minecraft/world/entity/ai/attributes/AttributeModifier$Operation";
        boolean renamed = com.retromod.core.ClassResourceInspector.read(operation) != null
                ? hostHasField(operation, "ADD_VALUE")
                : com.retromod.core.RetromodVersion.compareMcVersions(
                        com.retromod.core.RetromodVersion.TARGET_MC_VERSION, "1.20.5") >= 0;
        if (!renamed) return;
        String desc = "L" + operation + ";";
        transformer.registerFieldRedirect(operation, "ADDITION", desc, operation, "ADD_VALUE", desc);
        transformer.registerFieldRedirect(operation, "MULTIPLY_BASE", desc, operation, "ADD_MULTIPLIED_BASE", desc);
        transformer.registerFieldRedirect(operation, "MULTIPLY_TOTAL", desc, operation, "ADD_MULTIPLIED_TOTAL", desc);
    }

    private static boolean hostHasField(String owner, String field) {
        org.objectweb.asm.tree.ClassNode node = com.retromod.core.ClassResourceInspector.read(owner);
        return node != null && node.fields.stream().anyMatch(f -> f.name.equals(field));
    }

    /**
     * An empty stand-in, embedded per mod, so {@code block instanceof IPlantable} answers false
     * instead of failing to link. Nothing on NeoForge implements the deleted interface.
     */
    static void registerRemovedMarkers(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostHasClass) {
        for (String marker : REMOVED_MARKERS) {
            if (hostHasClass.test(marker)) continue;
            org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(0);
            cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC
                    | org.objectweb.asm.Opcodes.ACC_ABSTRACT | org.objectweb.asm.Opcodes.ACC_INTERFACE,
                    marker, null, "java/lang/Object", null);
            cw.visitEnd();
            transformer.registerSyntheticClass(marker, cw.toByteArray());
        }
    }

    static void registerRemovedEvents(RetromodTransformer transformer,
            java.util.function.Predicate<String> hostHasClass) {
        String event = "net/neoforged/bus/api/Event";
        for (String removed : REMOVED_EVENTS) {
            if (hostHasClass.test(removed)) continue;
            org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
            cw.visit(org.objectweb.asm.Opcodes.V17, org.objectweb.asm.Opcodes.ACC_PUBLIC, removed, null, event, null);
            org.objectweb.asm.MethodVisitor init = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
            init.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESPECIAL, event, "<init>", "()V", false);
            init.visitInsn(org.objectweb.asm.Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            transformer.registerSyntheticClass(removed, cw.toByteArray());
        }
    }

    /**
     * Reads the class file instead of loading the class: NeoForge's dist cleaner throws for a
     * client-only class on a dedicated server, even with {@code initialize=false}.
     */
    private static boolean hostHasClass(String internalName) {
        return com.retromod.core.ClassResourceInspector.exists(internalName);
    }
}
