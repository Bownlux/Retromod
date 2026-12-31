/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Maps the vanilla classes and members 26.2 moved or renamed, for every loader. */
public final class Mc26_1To26_2CoreMoves {

    private Mc26_1To26_2CoreMoves() {}

    /** Registers every move, through each loader's own shim since ShimRegistry searches per loader. */
    public static void register(RetromodTransformer t) {
        // Every mod takes these on a 26.2 or newer host, as the CLI registers them alone for a chain that starts after 26.2.
        try (var everyMod = t.registeringForEveryMod()) {
            registerMoves(t);
        }
    }

    private static void registerMoves(RetromodTransformer t) {
        // Block properties' emissiveRendering takes a plain state predicate from 26.2.
        LegacyStatePredicateBridge.register(t);
        // 26.2 changed the STRUCTURE_PROCESSOR registry to hold MapCodecs directly; a 1.21.x
        // mod's SAM-lambda registration then breaks every datapack processor_list that
        // references it. Convert at the Registry.register boundary (#98 worldgen chain).
        WorldgenTypeBridgeSynthetic.register(t);

        // 26.2 deleted MultiBufferSource/BufferSource/Tesselator and replaced VertexFormat$Mode
        // with PrimitiveTopology; any mod class referencing them dies NoClassDefFoundError at
        // class load on 26.2 even if the render path never runs. Stand-ins keep them loading
        // (and their buffer-building code working); frame submission is staged.
        RenderBufferSynthetics.register(t);
        LegacyRenderBuffersBridge.register(t);
        // Picture-in-picture renderers draw into a collector the host hands in and renders itself.
        LegacyPictureInPictureBridge.register(t);
        LegacyChatFormattingBridge.register(t);
        // ColorArgument became TeamColorArgument.
        LegacyColorArgumentBridge.register(t);
        // I18n.exists(key) is gone; the language still answers it.
        Legacy262MemberBridge.register(t);
        // Surface rule sources and conditions return a map codec from codec(), which old ones lack.
        LegacyKeyDispatchCodecBridge.registerAccessorBridges(t);

        // 26.2 builds a spawn egg from Item.Properties.spawnEgg(type) alone, so a mod's old
        // new SpawnEggItem(type, base, spots, properties) failed in its item class initializer.
        LegacySpawnEggBridge.register(t);

        // A mod's own fake player connection still calls the packet listener constructor 1.20.2
        // removed. Mods on every loader build one, so it is bridged here rather than per loader.
        LegacyGamePacketListenerBridge.register(t);
        // 26.2 removed IntrinsicHolderTagsProvider, which Registrate's provider types load at startup.
        LegacyDatagenStandIns.registerVanilla(t);

        // RenderPipeline.Builder replaced named samplers, the blend shortcut, and its combined
        // vertex-format call in 26.2. Adapt the whole builder chain so a custom pipeline does not
        // fail in its static initializer before Minecraft creates the window (#190).
        LegacyRenderPipelineBuilderBridge.register(t);
        LegacyDepthBlendBridge.registerBlendFactors(t);

        // StructureProcessor itself became an INTERFACE on 26.2 (26.1: abstract class), so a
        // 1.21.x processor's `extends StructureProcessor` dies at class definition with
        // IncompatibleClassChangeError "has interface ... as super class" (YUNG's Better
        // Dungeons processors on the 26.2 server). The processor moves onto a rebuilt base that keeps
        // the old processBlock and getType and answers the interface's processBlock and codec from them.
        LegacyStructureProcessorBridge.register(t);
        // The chunk's moved flag, the spawn entry codec and the villager type constants changed shape between
        // 1.21.5 and 26.2, so a mod built before them meets all three here.
        LegacyWorldgenMembersBridge.registerOlder(t);
        // DFU 10's boolean methods, ComponentPath.leafComponent and Tab.getLayout became abstract, so old classes get them.
        LegacyAddedAbstractMethods.register(t, "26.2");

        t.registerClassRedirect("com/mojang/blaze3d/pipeline/RenderPipeline$UniformDescription",
                "com/mojang/blaze3d/pipeline/BindGroupLayout$UniformDescription");

        // EntityPredicate$LocationWrapper deliberately has no hop. 26.2 decomposed the single
        // record into three separate entity sub-predicates, so there is no one-to-one successor and
        // any rename would be another wrong destination. A mod using it needs a real port.

        // 26.2 renamed the enclosing chunk-compile task, taking its nested result type with it. The
        // 26.1 table carries the outer move but stopped at this nested name, so a mod translated
        // through both jumps kept a name that 26.2 does not have (verified against both jars).
        t.registerClassRedirect(
                "net/minecraft/client/renderer/chunk/"
                        + "SectionRenderDispatcher$RenderSection$CompileTask$SectionTaskResult",
                "net/minecraft/client/renderer/chunk/"
                        + "SectionRenderDispatcher$RenderSection$SectionTask$SectionTaskResult");

        // The class table below came from scripts/harvest-mc-diff.py on the 26.1.2 and 26.2-rc-1
        // client jars, then checked by hand. Most of it is advancements/criterion/* splitting into
        // triggers/* and predicates/*. Removals with no successor, such as util/Tuple and
        // ShareToLanScreen, need bridges rather than moves.
        t.registerClassRedirect("net/minecraft/advancements/CriteriaTriggers",
                "net/minecraft/advancements/triggers/CriteriaTriggers");
        t.registerClassRedirect("net/minecraft/advancements/Criterion",
                "net/minecraft/advancements/triggers/Criterion");
        t.registerClassRedirect("net/minecraft/advancements/CriterionTrigger",
                "net/minecraft/advancements/triggers/CriterionTrigger");
        // Its Listener went with no successor: a trigger that keeps its own listeners gets them rebuilt.
        LegacyCriterionTriggerBridge.registerRemovedListener(t);

        t.registerClassRedirect("net/minecraft/advancements/criterion/AnyBlockInteractionTrigger",
                "net/minecraft/advancements/triggers/AnyBlockInteractionTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/AnyBlockInteractionTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/AnyBlockInteractionTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BeeNestDestroyedTrigger",
                "net/minecraft/advancements/triggers/BeeNestDestroyedTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BeeNestDestroyedTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/BeeNestDestroyedTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BlockPredicate",
                "net/minecraft/advancements/predicates/BlockPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BlockPredicate$Builder",
                "net/minecraft/advancements/predicates/BlockPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BredAnimalsTrigger",
                "net/minecraft/advancements/triggers/BredAnimalsTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BredAnimalsTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/BredAnimalsTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BrewedPotionTrigger",
                "net/minecraft/advancements/triggers/BrewedPotionTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/BrewedPotionTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/BrewedPotionTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ChangeDimensionTrigger",
                "net/minecraft/advancements/triggers/ChangeDimensionTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ChangeDimensionTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ChangeDimensionTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ChanneledLightningTrigger",
                "net/minecraft/advancements/triggers/ChanneledLightningTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ChanneledLightningTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ChanneledLightningTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionContentsPredicate",
                "net/minecraft/advancements/predicates/CollectionContentsPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionContentsPredicate$Multiple",
                "net/minecraft/advancements/predicates/CollectionContentsPredicate$Multiple");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionContentsPredicate$Single",
                "net/minecraft/advancements/predicates/CollectionContentsPredicate$Single");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionContentsPredicate$Zero",
                "net/minecraft/advancements/predicates/CollectionContentsPredicate$Zero");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionCountsPredicate",
                "net/minecraft/advancements/predicates/CollectionCountsPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionCountsPredicate$Entry",
                "net/minecraft/advancements/predicates/CollectionCountsPredicate$Entry");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionCountsPredicate$Multiple",
                "net/minecraft/advancements/predicates/CollectionCountsPredicate$Multiple");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionCountsPredicate$Single",
                "net/minecraft/advancements/predicates/CollectionCountsPredicate$Single");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionCountsPredicate$Zero",
                "net/minecraft/advancements/predicates/CollectionCountsPredicate$Zero");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CollectionPredicate",
                "net/minecraft/advancements/predicates/CollectionPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ConstructBeaconTrigger",
                "net/minecraft/advancements/triggers/ConstructBeaconTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ConstructBeaconTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ConstructBeaconTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ConsumeItemTrigger",
                "net/minecraft/advancements/triggers/ConsumeItemTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ConsumeItemTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ConsumeItemTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ContextAwarePredicate",
                "net/minecraft/advancements/predicates/ContextAwarePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CuredZombieVillagerTrigger",
                "net/minecraft/advancements/triggers/CuredZombieVillagerTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/CuredZombieVillagerTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/CuredZombieVillagerTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DamagePredicate",
                "net/minecraft/advancements/predicates/DamagePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DamagePredicate$Builder",
                "net/minecraft/advancements/predicates/DamagePredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DamageSourcePredicate",
                "net/minecraft/advancements/predicates/DamageSourcePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DamageSourcePredicate$Builder",
                "net/minecraft/advancements/predicates/DamageSourcePredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DataComponentMatchers",
                "net/minecraft/advancements/predicates/DataComponentMatchers");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DataComponentMatchers$Builder",
                "net/minecraft/advancements/predicates/DataComponentMatchers$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DefaultBlockInteractionTrigger",
                "net/minecraft/advancements/triggers/DefaultBlockInteractionTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DefaultBlockInteractionTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/DefaultBlockInteractionTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DistancePredicate",
                "net/minecraft/advancements/predicates/DistancePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DistanceTrigger",
                "net/minecraft/advancements/triggers/DistanceTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/DistanceTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/DistanceTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EffectsChangedTrigger",
                "net/minecraft/advancements/triggers/EffectsChangedTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EffectsChangedTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/EffectsChangedTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EnchantedItemTrigger",
                "net/minecraft/advancements/triggers/EnchantedItemTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EnchantedItemTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/EnchantedItemTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EnchantmentPredicate",
                "net/minecraft/advancements/predicates/EnchantmentPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EnterBlockTrigger",
                "net/minecraft/advancements/triggers/EnterBlockTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EnterBlockTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/EnterBlockTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityEquipmentPredicate",
                "net/minecraft/advancements/predicates/entity/EntityEquipmentPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityEquipmentPredicate$Builder",
                "net/minecraft/advancements/predicates/entity/EntityEquipmentPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityFlagsPredicate",
                "net/minecraft/advancements/predicates/entity/EntityFlagsPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityFlagsPredicate$Builder",
                "net/minecraft/advancements/predicates/entity/EntityFlagsPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityHurtPlayerTrigger",
                "net/minecraft/advancements/triggers/EntityHurtPlayerTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityHurtPlayerTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/EntityHurtPlayerTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityPredicate",
                "net/minecraft/advancements/predicates/entity/EntityPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityPredicate$Builder",
                "net/minecraft/advancements/predicates/entity/EntityPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntitySubPredicate",
                "net/minecraft/advancements/predicates/entity/EntitySubPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntitySubPredicates",
                "net/minecraft/advancements/predicates/entity/EntitySubPredicates");
        t.registerClassRedirect("net/minecraft/advancements/criterion/EntityTypePredicate",
                "net/minecraft/advancements/predicates/entity/EntityTypePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FallAfterExplosionTrigger",
                "net/minecraft/advancements/triggers/FallAfterExplosionTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FallAfterExplosionTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/FallAfterExplosionTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FilledBucketTrigger",
                "net/minecraft/advancements/triggers/FilledBucketTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FilledBucketTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/FilledBucketTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FishingHookPredicate",
                "net/minecraft/advancements/predicates/entity/FishingHookPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FishingRodHookedTrigger",
                "net/minecraft/advancements/triggers/FishingRodHookedTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FishingRodHookedTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/FishingRodHookedTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FluidPredicate",
                "net/minecraft/advancements/predicates/FluidPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FluidPredicate$Builder",
                "net/minecraft/advancements/predicates/FluidPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FoodPredicate",
                "net/minecraft/advancements/predicates/FoodPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/FoodPredicate$Builder",
                "net/minecraft/advancements/predicates/FoodPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/GameTypePredicate",
                "net/minecraft/advancements/predicates/GameTypePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ImpossibleTrigger",
                "net/minecraft/advancements/triggers/ImpossibleTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ImpossibleTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ImpossibleTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/InputPredicate",
                "net/minecraft/advancements/predicates/InputPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/InventoryChangeTrigger",
                "net/minecraft/advancements/triggers/InventoryChangeTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/InventoryChangeTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/InventoryChangeTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/InventoryChangeTrigger$TriggerInstance$Slots",
                "net/minecraft/advancements/triggers/InventoryChangeTrigger$TriggerInstance$Slots");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ItemDurabilityTrigger",
                "net/minecraft/advancements/triggers/ItemDurabilityTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ItemDurabilityTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ItemDurabilityTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ItemPredicate",
                "net/minecraft/advancements/predicates/ItemPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ItemPredicate$Builder",
                "net/minecraft/advancements/predicates/ItemPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ItemUsedOnLocationTrigger",
                "net/minecraft/advancements/triggers/ItemUsedOnLocationTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ItemUsedOnLocationTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ItemUsedOnLocationTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/KilledByArrowTrigger",
                "net/minecraft/advancements/triggers/KilledByArrowTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/KilledByArrowTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/KilledByArrowTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/KilledTrigger",
                "net/minecraft/advancements/triggers/KilledTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/KilledTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/KilledTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LevitationTrigger",
                "net/minecraft/advancements/triggers/LevitationTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LevitationTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/LevitationTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LightPredicate",
                "net/minecraft/advancements/predicates/LightPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LightPredicate$Builder",
                "net/minecraft/advancements/predicates/LightPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LightningBoltPredicate",
                "net/minecraft/advancements/predicates/entity/LightningBoltPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LightningStrikeTrigger",
                "net/minecraft/advancements/triggers/LightningStrikeTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LightningStrikeTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/LightningStrikeTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LocationPredicate",
                "net/minecraft/advancements/predicates/LocationPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LocationPredicate$Builder",
                "net/minecraft/advancements/predicates/LocationPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LocationPredicate$PositionPredicate",
                "net/minecraft/advancements/predicates/LocationPredicate$PositionPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LootTableTrigger",
                "net/minecraft/advancements/triggers/LootTableTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/LootTableTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/LootTableTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MinMaxBounds",
                "net/minecraft/advancements/predicates/MinMaxBounds");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MinMaxBounds$Bounds",
                "net/minecraft/advancements/predicates/MinMaxBounds$Bounds");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MinMaxBounds$Doubles",
                "net/minecraft/advancements/predicates/MinMaxBounds$Doubles");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MinMaxBounds$FloatDegrees",
                "net/minecraft/advancements/predicates/MinMaxBounds$FloatDegrees");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MinMaxBounds$Ints",
                "net/minecraft/advancements/predicates/MinMaxBounds$Ints");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MobEffectsPredicate",
                "net/minecraft/advancements/predicates/MobEffectsPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MobEffectsPredicate$Builder",
                "net/minecraft/advancements/predicates/MobEffectsPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MobEffectsPredicate$MobEffectInstancePredicate",
                "net/minecraft/advancements/predicates/MobEffectsPredicate$MobEffectInstancePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/MovementPredicate",
                "net/minecraft/advancements/predicates/entity/MovementPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/NbtPredicate",
                "net/minecraft/advancements/predicates/NbtPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PickedUpItemTrigger",
                "net/minecraft/advancements/triggers/PickedUpItemTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PickedUpItemTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/PickedUpItemTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerHurtEntityTrigger",
                "net/minecraft/advancements/triggers/PlayerHurtEntityTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerHurtEntityTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/PlayerHurtEntityTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerInteractTrigger",
                "net/minecraft/advancements/triggers/PlayerInteractTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerInteractTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/PlayerInteractTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerPredicate",
                "net/minecraft/advancements/predicates/entity/PlayerPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerPredicate$AdvancementCriterionsPredicate",
                "net/minecraft/advancements/predicates/entity/PlayerPredicate$AdvancementCriterionsPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerPredicate$AdvancementDonePredicate",
                "net/minecraft/advancements/predicates/entity/PlayerPredicate$AdvancementDonePredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerPredicate$AdvancementPredicate",
                "net/minecraft/advancements/predicates/entity/PlayerPredicate$AdvancementPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerPredicate$Builder",
                "net/minecraft/advancements/predicates/entity/PlayerPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerPredicate$StatMatcher",
                "net/minecraft/advancements/predicates/entity/PlayerPredicate$StatMatcher");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerTrigger",
                "net/minecraft/advancements/triggers/PlayerTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/PlayerTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/PlayerTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/RaiderPredicate",
                "net/minecraft/advancements/predicates/entity/RaiderPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/RecipeCraftedTrigger",
                "net/minecraft/advancements/triggers/RecipeCraftedTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/RecipeCraftedTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/RecipeCraftedTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/RecipeUnlockedTrigger",
                "net/minecraft/advancements/triggers/RecipeUnlockedTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/RecipeUnlockedTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/RecipeUnlockedTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SheepPredicate",
                "net/minecraft/advancements/predicates/entity/SheepPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ShotCrossbowTrigger",
                "net/minecraft/advancements/triggers/ShotCrossbowTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/ShotCrossbowTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/ShotCrossbowTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SimpleCriterionTrigger",
                "net/minecraft/advancements/triggers/SimpleCriterionTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SimpleCriterionTrigger$SimpleInstance",
                "net/minecraft/advancements/triggers/SimpleCriterionTrigger$SimpleInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SingleComponentItemPredicate",
                "net/minecraft/advancements/predicates/SingleComponentItemPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SlideDownBlockTrigger",
                "net/minecraft/advancements/triggers/SlideDownBlockTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SlideDownBlockTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/SlideDownBlockTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SlimePredicate",
                "net/minecraft/advancements/predicates/entity/CubeMobPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SlotsPredicate",
                "net/minecraft/advancements/predicates/SlotsPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SpearMobsTrigger",
                "net/minecraft/advancements/triggers/SpearMobsTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SpearMobsTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/SpearMobsTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StartRidingTrigger",
                "net/minecraft/advancements/triggers/StartRidingTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StartRidingTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/StartRidingTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StatePropertiesPredicate",
                "net/minecraft/advancements/predicates/StatePropertiesPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StatePropertiesPredicate$Builder",
                "net/minecraft/advancements/predicates/StatePropertiesPredicate$Builder");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StatePropertiesPredicate$ExactMatcher",
                "net/minecraft/advancements/predicates/StatePropertiesPredicate$ExactMatcher");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StatePropertiesPredicate$PropertyMatcher",
                "net/minecraft/advancements/predicates/StatePropertiesPredicate$PropertyMatcher");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StatePropertiesPredicate$RangedMatcher",
                "net/minecraft/advancements/predicates/StatePropertiesPredicate$RangedMatcher");
        t.registerClassRedirect("net/minecraft/advancements/criterion/StatePropertiesPredicate$ValueMatcher",
                "net/minecraft/advancements/predicates/StatePropertiesPredicate$ValueMatcher");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SummonedEntityTrigger",
                "net/minecraft/advancements/triggers/SummonedEntityTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/SummonedEntityTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/SummonedEntityTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/TagPredicate",
                "net/minecraft/advancements/predicates/TagPredicate");
        t.registerClassRedirect("net/minecraft/advancements/criterion/TameAnimalTrigger",
                "net/minecraft/advancements/triggers/TameAnimalTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/TameAnimalTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/TameAnimalTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/TargetBlockTrigger",
                "net/minecraft/advancements/triggers/TargetBlockTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/TargetBlockTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/TargetBlockTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/TradeTrigger",
                "net/minecraft/advancements/triggers/TradeTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/TradeTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/TradeTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/UsedEnderEyeTrigger",
                "net/minecraft/advancements/triggers/UsedEnderEyeTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/UsedEnderEyeTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/UsedEnderEyeTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/UsedTotemTrigger",
                "net/minecraft/advancements/triggers/UsedTotemTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/UsedTotemTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/UsedTotemTrigger$TriggerInstance");
        t.registerClassRedirect("net/minecraft/advancements/criterion/UsingItemTrigger",
                "net/minecraft/advancements/triggers/UsingItemTrigger");
        t.registerClassRedirect("net/minecraft/advancements/criterion/UsingItemTrigger$TriggerInstance",
                "net/minecraft/advancements/triggers/UsingItemTrigger$TriggerInstance");

        t.registerClassRedirect("net/minecraft/client/Minecraft$GameLoadCookie",
                "net/minecraft/client/GameLoadCookie");

        // The contextualbar renderers dropped their Renderer suffix.
        t.registerClassRedirect("net/minecraft/client/gui/contextualbar/ContextualBarRenderer",
                "net/minecraft/client/gui/contextualbar/ContextualBar");
        t.registerClassRedirect("net/minecraft/client/gui/contextualbar/ExperienceBarRenderer",
                "net/minecraft/client/gui/contextualbar/ExperienceBar");
        t.registerClassRedirect("net/minecraft/client/gui/contextualbar/JumpableVehicleBarRenderer",
                "net/minecraft/client/gui/contextualbar/JumpableVehicleBar");
        t.registerClassRedirect("net/minecraft/client/gui/contextualbar/LocatorBarRenderer",
                "net/minecraft/client/gui/contextualbar/LocatorBar");

        // 26.2 renamed the level render entry point and dropped its ChunkSectionsToRender
        // parameter. The rename reaches bare Mixin selectors; MixinHostDriftRepair then drops the
        // capture from a HEAD or TAIL handler that never reads it.
        t.registerMethodRename("net/minecraft/client/renderer/LevelRenderer", "renderLevel", "render");
        t.registerClassRedirect("net/minecraft/client/renderer/LevelRenderer$BrightnessGetter",
                "net/minecraft/util/LightCoordsUtil$BrightnessGetter");
        // SubmitNodeStorage's *Submit records moved into renderer/feature/*FeatureRenderer$Submit.
        t.registerClassRedirect("net/minecraft/client/renderer/SubmitNodeStorage$FlameSubmit",
                "net/minecraft/client/renderer/feature/FlameFeatureRenderer$Submit");
        t.registerClassRedirect("net/minecraft/client/renderer/SubmitNodeStorage$ItemSubmit",
                "net/minecraft/client/renderer/feature/ItemFeatureRenderer$Submit");
        t.registerClassRedirect("net/minecraft/client/renderer/SubmitNodeStorage$LeashSubmit",
                "net/minecraft/client/renderer/feature/LeashFeatureRenderer$Submit");
        t.registerClassRedirect("net/minecraft/client/renderer/SubmitNodeStorage$ShadowSubmit",
                "net/minecraft/client/renderer/feature/ShadowFeatureRenderer$Submit");
        t.registerClassRedirect("net/minecraft/client/renderer/SubmitNodeStorage$TextSubmit",
                "net/minecraft/client/renderer/feature/TextFeatureRenderer$Submit");

        t.registerClassRedirect("net/minecraft/client/renderer/feature/BlockFeatureRenderer",
                "net/minecraft/client/renderer/feature/MovingBlockFeatureRenderer");

        // The entity vertex layout kept the same contents but lost its NEW_ prefix in 26.2.
        // Older render pipeline builders read this field before invoking the builder bridge below.
        t.registerFieldRedirect("com/mojang/blaze3d/vertex/DefaultVertexFormat", "NEW_ENTITY",
                "Lcom/mojang/blaze3d/vertex/VertexFormat;",
                "com/mojang/blaze3d/vertex/DefaultVertexFormat", "ENTITY",
                "Lcom/mojang/blaze3d/vertex/VertexFormat;");

        // 26.2 corrected the long-standing spelling typo InstantenousMobEffect ->
        // InstantaneousMobEffect (present on 26.1, gone on 26.2; same abstract instant-effect base,
        // the healing/harming-style parent). A custom-instant-potion mod that `extends
        // InstantenousMobEffect` otherwise dies NoClassDefFoundError at class load on 26.2. A plain
        // class redirect fixes the `extends` reference. Mojang-name-only, exactly like the criterion
        // -> triggers renames above: a Fabric mod's intermediary class_1289 becomes the old-spelling
        // Mojang name in the earlier intermediary->Mojang pass, then this pass corrects the spelling.
        t.registerClassRedirect("net/minecraft/world/effect/InstantenousMobEffect",
                "net/minecraft/world/effect/InstantaneousMobEffect");

        // The HUD enums moved to the new Hud class, and dripstone thickness became the shared
        // speleothem property. Every member carried over unchanged.
        t.registerClassRedirect("net/minecraft/client/gui/Gui$HeartType", "net/minecraft/client/gui/Hud$HeartType");
        t.registerClassRedirect("net/minecraft/client/gui/Gui$ContextualInfo",
                "net/minecraft/client/gui/Hud$ContextualInfo");
        t.registerClassRedirect("net/minecraft/world/level/block/state/properties/DripstoneThickness",
                "net/minecraft/world/level/block/state/properties/SpeleothemThickness");
        t.registerFieldRedirect("net/minecraft/world/level/block/state/properties/BlockStateProperties",
                "DRIPSTONE_THICKNESS", "Lnet/minecraft/world/level/block/state/properties/EnumProperty;",
                "net/minecraft/world/level/block/state/properties/BlockStateProperties", "SPELEOTHEM_THICKNESS",
                "Lnet/minecraft/world/level/block/state/properties/EnumProperty;");
        // The concrete powder tag became plural, with the same blocks in it.
        t.registerFieldRedirect("net/minecraft/tags/BlockTags", "CONCRETE_POWDER", "Lnet/minecraft/tags/TagKey;",
                "net/minecraft/tags/BlockTags", "CONCRETE_POWDERS", "Lnet/minecraft/tags/TagKey;");

        t.registerClassRedirect("net/minecraft/world/entity/animal/Bucketable",
                "net/minecraft/world/entity/Bucketable");
        t.registerClassRedirect("net/minecraft/world/entity/monster/MagmaCube",
                "net/minecraft/world/entity/monster/cubemob/MagmaCube");
        t.registerClassRedirect("net/minecraft/world/entity/monster/Slime",
                "net/minecraft/world/entity/monster/cubemob/Slime");
        t.registerClassRedirect("net/minecraft/world/entity/monster/Slime$SlimeAttackGoal",
                "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob$CubeMobAttackGoal");
        t.registerClassRedirect("net/minecraft/world/entity/monster/Slime$SlimeFloatGoal",
                "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob$CubeMobFloatGoal");
        t.registerClassRedirect("net/minecraft/world/entity/monster/Slime$SlimeKeepOnJumpingGoal",
                "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob$CubeMobKeepOnJumpingGoal");
        t.registerClassRedirect("net/minecraft/world/entity/monster/Slime$SlimeMoveControl",
                "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob$CubeMobMoveControl");
        t.registerClassRedirect("net/minecraft/world/entity/monster/Slime$SlimeRandomDirectionGoal",
                "net/minecraft/world/entity/monster/cubemob/AbstractCubeMob$CubeMobRandomDirectionGoal");
        // Slime's own tick, save data and the rest now live on AbstractCubeMob, so an old hook on one follows it there.
        com.retromod.mixin.MixinRelocations.registerSuperclassMoves(t, "/retromod/mixin/moved-overrides-26.2.tsv");

        // 26.2 moved the registry constants from EntityType/BlockEntityType into new
        // EntityTypes/BlockEntityTypes holders (same field names and descriptors, new owner).
        for (String f : ENTITY_TYPE_CONSTANTS) {
            t.registerFieldRedirect("net/minecraft/world/entity/EntityType", f,
                    "net/minecraft/world/entity/EntityTypes", f);
        }
        for (String f : BLOCK_ENTITY_TYPE_CONSTANTS) {
            t.registerFieldRedirect("net/minecraft/world/level/block/entity/BlockEntityType", f,
                    "net/minecraft/world/level/block/entity/BlockEntityTypes", f);
        }

        // 26.2 folded each per-color family (16 colors) of Block/Item constants into a single
        // ColorCollection field and dropped the per-color constants (Blocks.WHITE_WOOL -> Blocks.WOOL,
        // Blocks.WHITE_CANDLE -> Blocks.DYED_CANDLE). Rewrite each old GETSTATIC as
        // <owner>.<collection>.pick(DyeColor.<COLOR>) cast back to Block/Item. The collection field name
        // is IRREGULAR (WOOL keeps its name; CANDLE/TERRACOTTA/SHULKER_BOX gain a DYED_ prefix), so each
        // family carries its exact collection field. Every collection field below was verified present on
        // 26.2 Blocks/Items, and every per-color constant was verified REMOVED (so an accessor never
        // shadows a live field). Shared across loaders: 26.2 is Mojang-named on Fabric/NeoForge/Forge alike.
        // Blocks (suffix -> collection field on Blocks):
        registerDyedFields(t, BLOCKS, BLOCK, "WOOL", "WOOL");
        registerDyedFields(t, BLOCKS, BLOCK, "CARPET", "CARPET");
        registerDyedFields(t, BLOCKS, BLOCK, "CONCRETE", "CONCRETE");
        registerDyedFields(t, BLOCKS, BLOCK, "CONCRETE_POWDER", "CONCRETE_POWDER");
        registerDyedFields(t, BLOCKS, BLOCK, "STAINED_GLASS", "STAINED_GLASS");
        registerDyedFields(t, BLOCKS, BLOCK, "STAINED_GLASS_PANE", "STAINED_GLASS_PANE");
        registerDyedFields(t, BLOCKS, BLOCK, "BED", "BED");
        registerDyedFields(t, BLOCKS, BLOCK, "BANNER", "BANNER");
        registerDyedFields(t, BLOCKS, BLOCK, "WALL_BANNER", "WALL_BANNER");
        registerDyedFields(t, BLOCKS, BLOCK, "GLAZED_TERRACOTTA", "GLAZED_TERRACOTTA");
        registerDyedFields(t, BLOCKS, BLOCK, "TERRACOTTA", "DYED_TERRACOTTA");
        registerDyedFields(t, BLOCKS, BLOCK, "SHULKER_BOX", "DYED_SHULKER_BOX");
        registerDyedFields(t, BLOCKS, BLOCK, "CANDLE", "DYED_CANDLE");
        registerDyedFields(t, BLOCKS, BLOCK, "CANDLE_CAKE", "DYED_CANDLE_CAKE");
        // Items (suffix -> collection field on Items). Items adds DYE, DYED_BUNDLE and HARNESS (no block
        // form) and omits CANDLE_CAKE / WALL_BANNER (block-only). The harnesses came in 1.21.6 as
        // WHITE_HARNESS to BLACK_HARNESS, which 26.2 removed with the other per-color constants.
        registerDyedFields(t, ITEMS, ITEM, "WOOL", "WOOL");
        registerDyedFields(t, ITEMS, ITEM, "CARPET", "CARPET");
        registerDyedFields(t, ITEMS, ITEM, "CONCRETE", "CONCRETE");
        registerDyedFields(t, ITEMS, ITEM, "CONCRETE_POWDER", "CONCRETE_POWDER");
        registerDyedFields(t, ITEMS, ITEM, "STAINED_GLASS", "STAINED_GLASS");
        registerDyedFields(t, ITEMS, ITEM, "STAINED_GLASS_PANE", "STAINED_GLASS_PANE");
        registerDyedFields(t, ITEMS, ITEM, "BED", "BED");
        registerDyedFields(t, ITEMS, ITEM, "BANNER", "BANNER");
        registerDyedFields(t, ITEMS, ITEM, "GLAZED_TERRACOTTA", "GLAZED_TERRACOTTA");
        registerDyedFields(t, ITEMS, ITEM, "TERRACOTTA", "DYED_TERRACOTTA");
        registerDyedFields(t, ITEMS, ITEM, "SHULKER_BOX", "DYED_SHULKER_BOX");
        registerDyedFields(t, ITEMS, ITEM, "CANDLE", "DYED_CANDLE");
        registerDyedFields(t, ITEMS, ITEM, "DYE", "DYE");
        registerDyedFields(t, ITEMS, ITEM, "BUNDLE", "DYED_BUNDLE");
        registerDyedFields(t, ITEMS, ITEM, "HARNESS", "HARNESS");
        // The per-state copper constants became WeatheringCopperCollection fields the same way.
        LegacyCopperConstantBridge.register(t);

        // Minecraft.setScreen(Screen) was removed in 26.2 (setScreenAndShow, same descriptor, is the
        // surviving variant; BOTH exist on 26.1, verified against 26.1-snapshot-10 vs the 26.2 jar,
        // which is why this lives in the 26.1->26.2 shim and not 1.21.11->26.1). Extremely common
        // in mods and mixin selectors (corpus scan: dynamic-fps MinecraftMixin).
        t.registerMethodRedirect(
            "net/minecraft/client/Minecraft", "setScreen",
            "(Lnet/minecraft/client/gui/screens/Screen;)V",
            "net/minecraft/client/Minecraft", "setScreenAndShow",
            "(Lnet/minecraft/client/gui/screens/Screen;)V"
        );

        // Minecraft.getOverlay/setOverlay moved onto mc.gui in 26.2. A plain owner redirect
        // cannot consume a Minecraft receiver as a Gui, so use a receiver-as-arg0 forwarder that
        // performs the field hop. ChatBubbles 1.0.1 checks getOverlay on its first client tick.
        MinecraftToGuiHopSynthetic.register(t);

        // AbstractContainerScreen.renderLabels -> extractLabels in 26.2 (renderLabels present on 26.1,
        // gone on 26.2, which now has extractLabels(GuiGraphicsExtractor,II)V; the param GuiGraphics ->
        // GuiGraphicsExtractor move is already handled). Mirrors the 26.1 render -> extractRenderState
        // pair. Corpus scan: Apollo's Enchantment AnvilScreenMixin (#137) - its @WrapOperation on this
        // method went inert, and a hard WrapOperation miss can abort sibling mixins in the same config.
        t.registerMethodRedirect(
            "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen", "renderLabels",
            "(Lnet/minecraft/client/gui/GuiGraphics;II)V",
            "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen", "extractLabels",
            "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V"
        );

        // GameRenderer.getMainCamera() -> mainCamera() in 26.2 (getMainCamera present on 26.1, gone on
        // 26.2 where mainCamera() is the accessor; same Camera return). Owner+desc-scoped. Corpus:
        // 10 of the top-40 NeoForge 1.21.1 mods (camera-reading client mods) call it.
        t.registerMethodRedirect(
            "net/minecraft/client/renderer/GameRenderer", "getMainCamera",
            "()Lnet/minecraft/client/Camera;",
            "net/minecraft/client/renderer/GameRenderer", "mainCamera",
            "()Lnet/minecraft/client/Camera;"
        );

        // ItemInHandRenderer's two first-person entry points became submit* in 26.2 (the render*
        // names are on 26.1.2 and gone on 26.2, descriptors unchanged). Hold My Items redirects
        // the arm call inside the hands call and shadows the arm method (#281).
        String itemInHand = "net/minecraft/client/renderer/ItemInHandRenderer";
        String handsDesc = "(FLcom/mojang/blaze3d/vertex/PoseStack;"
                + "Lnet/minecraft/client/renderer/SubmitNodeCollector;"
                + "Lnet/minecraft/client/player/LocalPlayer;I)V";
        String armDesc = "(Lnet/minecraft/client/player/AbstractClientPlayer;FF"
                + "Lnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;F"
                + "Lcom/mojang/blaze3d/vertex/PoseStack;"
                + "Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V";
        t.registerMethodRedirect(itemInHand, "renderHandsWithItems", handsDesc,
            itemInHand, "submitHandsWithItems", handsDesc);
        t.registerMethodRedirect(itemInHand, "renderArmWithItem", armDesc,
            itemInHand, "submitArmWithItem", armDesc);

        // JOML parameters widened to read-only interfaces.
        registerJomlInterfaceWidening(t);

        // Minecraft.screen (the public @Nullable active-screen field, still public on
        // 26.1-snapshot-10) moved to Gui in 26.2: `private Screen screen` on net/minecraft/client/
        // gui/Gui with public accessors screen()/setScreen(Screen), reached through the public final
        // Minecraft.gui field (Minecraft.setScreenAndShow is itself just gui.setScreen +
        // renderFrame). Null-during-gameplay semantics match the old field, and so does a read
        // while mods construct, before gui exists, which gives null. Pure-bytecode hop, no
        // reflection: this is the TOP client-structure residual (corpus: 31 mods read, 408 sites,
        // many per-frame). Write caveat: the 6 mods that PUTFIELD directly (screen-suppress/restore
        // idioms, e.g. fastquit) now go through the real setScreen, i.e. modern semantics (screen
        // close/init hooks fire) instead of a silent field swap; net-better than the
        // NoSuchFieldError they'd otherwise crash with.
        t.registerFieldHopAccessor(
            "net/minecraft/client/Minecraft", "screen",
            "gui", "Lnet/minecraft/client/gui/Gui;",
            "screen", "()Lnet/minecraft/client/gui/screens/Screen;",
            "setScreen", "(Lnet/minecraft/client/gui/screens/Screen;)V"
        );
        // The loading overlay field moved to Gui in the same release; mods that widened it read and set it there.
        t.registerFieldHopAccessor(
            "net/minecraft/client/Minecraft", "overlay",
            "gui", "Lnet/minecraft/client/gui/Gui;",
            "overlay", "()Lnet/minecraft/client/gui/screens/Overlay;",
            "setOverlay", "(Lnet/minecraft/client/gui/screens/Overlay;)V"
        );

        // Options.hideGui (public boolean on 26.1-snapshot-10) is gone in 26.2: the F1 state moved
        // to Hud.isHidden (private; public isHidden()/toggle(), NO absolute setter; vanilla reads it
        // as mc.gui.hud.isHidden()). The Options receiver can't reach that, so GETFIELD/PUTFIELD
        // become opcode-aware static calls on the embedded reflective RetroClientEnv, which caches
        // the Hud instance (mc.gui and gui.hud are public final) and expresses a write as the
        // conditional toggle. Corpus: 12 mods read, 1 writes (controlify's manual F1 toggle).
        Common_1_21_11_to_26_1_ClassMoves.ensureSyntheticRegistered(
            t, "com/retromod/polyfill/minecraft/RetroClientEnv");
        t.registerFieldStaticBridge(
            "net/minecraft/client/Options", "hideGui",
            "com/retromod/polyfill/minecraft/RetroClientEnv",
            "isHideGui", "(Ljava/lang/Object;)Z",
            "setHideGui", "(Ljava/lang/Object;Z)V"
        );

        // 17 Gui members moved to Hud in 26.2 (getChat/getFont/getTabList/title API/...); the
        // receiver hop goes through the generated GuiToHudHop forwarder (see its javadoc). Gui
        // itself still exists, so it gets no class redirect, which would hijack a live class.
        GuiToHudHopSynthetic.register(t);
        LegacyToastManagerSynthetic.register(t);

        // 1.21.11-era client classes in new sub-packages. Released 26.1 already has the new paths,
        // so mojang-class-moves-26.1.tsv carries them for 26.1.x hosts too. Surfaced by nekomasfixed
        // (#157), whose 1.21.11 mixins target them. Inners registered explicitly (the remapper is
        // exact-keyed).
        t.registerClassRedirect("net/minecraft/client/resources/model/AtlasManager",
                "net/minecraft/client/resources/model/sprite/AtlasManager");
        for (String inner : new String[]{"AtlasConfig", "AtlasEntry", "PendingStitch", "PendingStitchResults"}) {
            t.registerClassRedirect("net/minecraft/client/resources/model/AtlasManager$" + inner,
                    "net/minecraft/client/resources/model/sprite/AtlasManager$" + inner);
        }
        t.registerClassRedirect("net/minecraft/client/renderer/state/ParticleGroupRenderState",
                "net/minecraft/client/renderer/state/level/ParticleGroupRenderState");
        t.registerClassRedirect("net/minecraft/client/renderer/state/CameraRenderState",
                "net/minecraft/client/renderer/state/level/CameraRenderState");

        // 26.2 merged the 26.1 blend-factor enums (SourceFactor/DestFactor) into BlendFactor, which
        // carries every constant of both under the same names (verified against both jars). The
        // redirect keeps a custom pipeline's new BlendFunction(SourceFactor, DestFactor) working,
        // since BlendFunction kept the matching (BlendFactor, BlendFactor) constructors. Nulling
        // the constants instead fed nulls into that constructor and broke the static initializer
        // of every class building one (#251). The imperative RenderSystem.blendFunc overloads have
        // no 26.2 successor, so they stay neutralized under their redirected descriptors. The
        // GlStateManager$class_4534/4535 hybrid spellings converge onto these names via the
        // class-move tsv first. LegacyDepthBlendBridge.registerBlendFactors, called above,
        // registers both the redirect and the neutralized overloads.

        // 26.2 introduced BlockItemTags (paired block+item tag ids) and DELETED the corresponding
        // per-registry constants: 17 from BlockTags and 16 from ItemTags (all still present on
        // 26.1-snapshot-10, so 26.2 epoch; the full constant diff was enumerated against both
        // jars). A GETSTATIC of a deleted constant becomes GETSTATIC BlockItemTags.X +
        // INVOKEVIRTUAL BlockItemTagId.block()/item(), the exact shape registerStaticFieldAccessor
        // exists for (26.2 ColorCollection precedent). Corpus scan hit: Darker Depths'
        // RotatedPillarBlockMixin reads BlockTags.LOGS_THAT_BURN in its handler body.
        String bit = "net/minecraft/tags/BlockItemTags";
        String bitId = "net/minecraft/tags/BlockItemTagId";
        String bitIdDesc = "L" + bitId + ";";
        String tagKeyRet = "()Lnet/minecraft/tags/TagKey;";
        for (String c : new String[]{
                "SAPLINGS", "OAK_LOGS", "DARK_OAK_LOGS", "BIRCH_LOGS", "ACACIA_LOGS",
                "SPRUCE_LOGS", "MANGROVE_LOGS", "CHERRY_LOGS", "CRIMSON_STEMS", "WARPED_STEMS",
                "LOGS_THAT_BURN", "SMELTS_TO_GLASS", "DIAMOND_ORES", "REDSTONE_ORES",
                "LAPIS_ORES", "COAL_ORES", "EMERALD_ORES"}) {
            t.registerStaticFieldAccessor(
                "net/minecraft/tags/BlockTags", c,
                bit, c, bitIdDesc,
                null, null, null,
                bitId, "block", tagKeyRet,
                null);
        }
        for (String c : new String[]{
                "STONE_BUTTONS", "BUTTONS", "DOORS", "SLABS", "STAIRS", "TRAPDOORS",
                "SMALL_FLOWERS", "FLOWERS", "FENCES", "GRASS_BLOCKS", "COPPER_CHESTS",
                "LIGHTNING_RODS", "COPPER_GOLEM_STATUES", "CHAINS", "LANTERNS", "BARS"}) {
            t.registerStaticFieldAccessor(
                "net/minecraft/tags/ItemTags", c,
                bit, c, bitIdDesc,
                null, null, null,
                bitId, "item", tagKeyRet,
                null);
        }
    }

    /** Bridges the 26.2 methods whose JOML parameters widened to read-only interfaces. */
    private static void registerJomlInterfaceWidening(RetromodTransformer t) {
        // 26.2 widened Vector3f and Quaternionf parameters to Vector3fc and Quaternionfc and dropped
        // the old overloads, so a 26.1 call fails with NoSuchMethodError. The value on the stack
        // already implements the interface, so only the descriptor changes.
        String entityState = "Lnet/minecraft/client/renderer/entity/state/EntityRenderState;";
        String rect = "Lnet/minecraft/client/gui/navigation/ScreenRectangle;";
        String oldPose = "Lorg/joml/Vector3f;Lorg/joml/Quaternionf;Lorg/joml/Quaternionf;";
        String newPose = "Lorg/joml/Vector3fc;Lorg/joml/Quaternionfc;Lorg/joml/Quaternionfc;";

        // Every public method and constructor whose only change between the 26.1.2 and 26.2 client
        // jars is this widening, except BlitRenderState, whose descriptor also names a class 26.3
        // repackages. GuiGraphicsExtractor.entity draws the entity preview in mod screens.
        widen(t, "net/minecraft/client/gui/GuiGraphicsExtractor", "entity",
                "(" + entityState + "F" + oldPose + "IIII)V",
                "(" + entityState + "F" + newPose + "IIII)V");

        String guiEntityState = "net/minecraft/client/renderer/state/gui/pip/GuiEntityRenderState";
        widen(t, guiEntityState, "<init>",
                "(" + entityState + oldPose + "IIIIF" + rect + ")V",
                "(" + entityState + newPose + "IIIIF" + rect + ")V");
        widen(t, guiEntityState, "<init>",
                "(" + entityState + oldPose + "IIIIF" + rect + rect + ")V",
                "(" + entityState + newPose + "IIIIF" + rect + rect + ")V");

        widen(t, "net/minecraft/util/Mth", "rotationAroundAxis",
                "(Lorg/joml/Vector3f;Lorg/joml/Quaternionf;Lorg/joml/Quaternionf;)Lorg/joml/Quaternionf;",
                "(Lorg/joml/Vector3fc;Lorg/joml/Quaternionf;Lorg/joml/Quaternionf;)Lorg/joml/Quaternionf;");
    }

    /** Same owner and name, wider descriptor, no argument or return adaptation. */
    private static void widen(RetromodTransformer t, String owner, String name, String oldDesc, String newDesc) {
        t.registerConvertingRedirect(owner, name, oldDesc, owner, name, newDesc, 0, 0);
    }

    private static final String BLOCKS = "net/minecraft/world/level/block/Blocks";
    private static final String ITEMS = "net/minecraft/world/item/Items";
    private static final String BLOCK = "net/minecraft/world/level/block/Block";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String COLOR_COLLECTION = "net/minecraft/world/level/block/ColorCollection";
    private static final String DYE_COLOR = "net/minecraft/world/item/DyeColor";
    private static final String[] DYE_COLORS = {
        "WHITE", "ORANGE", "MAGENTA", "LIGHT_BLUE", "YELLOW", "LIME", "PINK", "GRAY",
        "LIGHT_GRAY", "CYAN", "PURPLE", "BLUE", "BROWN", "GREEN", "RED", "BLACK"
    };

    // Maps a family's 16 per-color fields (WHITE_WOOL) to <owner>.<collection>.pick(color) cast to castType.
    // ColorCollection lives in the block package even for the Item-typed collections (erased descriptor is
    // the same), so both owners share COLOR_COLLECTION; only the final CHECKCAST type differs.
    private static void registerDyedFields(RetromodTransformer t, String owner, String castType,
                                           String suffix, String collectionField) {
        for (String color : DYE_COLORS) {
            t.registerStaticFieldAccessor(
                    owner, color + "_" + suffix,
                    owner, collectionField, "Lnet/minecraft/world/level/block/ColorCollection;",
                    DYE_COLOR, color, "Lnet/minecraft/world/item/DyeColor;",
                    COLOR_COLLECTION, "pick", "(Lnet/minecraft/world/item/DyeColor;)Ljava/lang/Object;",
                    castType);
        }
    }

    private static final String[] ENTITY_TYPE_CONSTANTS = {
        "ACACIA_BOAT", "ACACIA_CHEST_BOAT", "ALLAY", "AREA_EFFECT_CLOUD", "ARMADILLO",
        "ARMOR_STAND", "ARROW", "AXOLOTL", "BAMBOO_CHEST_RAFT", "BAMBOO_RAFT", "BAT", "BEE",
        "BIRCH_BOAT", "BIRCH_CHEST_BOAT", "BLAZE", "BLOCK_DISPLAY", "BOGGED", "BREEZE",
        "BREEZE_WIND_CHARGE", "CAMEL", "CAMEL_HUSK", "CAT", "CAVE_SPIDER", "CHERRY_BOAT",
        "CHERRY_CHEST_BOAT", "CHEST_MINECART", "CHICKEN", "COD", "COMMAND_BLOCK_MINECART",
        "COPPER_GOLEM", "COW", "CREAKING", "CREEPER", "DARK_OAK_BOAT",
        "DARK_OAK_CHEST_BOAT", "DISPLAY_TRACKING_RANGE", "DOLPHIN", "DONKEY",
        "DRAGON_FIREBALL", "DROWNED", "EGG", "ELDER_GUARDIAN", "ENDERMAN", "ENDERMITE",
        "ENDER_DRAGON", "ENDER_PEARL", "END_CRYSTAL", "EVOKER", "EVOKER_FANGS",
        "EXPERIENCE_BOTTLE", "EXPERIENCE_ORB", "EYE_OF_ENDER", "FALLING_BLOCK", "FIREBALL",
        "FIREWORK_ROCKET", "FISHING_BOBBER", "FOX", "FROG", "FURNACE_MINECART", "GHAST",
        "GIANT", "GLOW_ITEM_FRAME", "GLOW_SQUID", "GOAT", "GUARDIAN", "HAPPY_GHAST",
        "HOGLIN", "HOPPER_MINECART", "HORSE", "HUSK", "ILLUSIONER", "INTERACTION",
        "IRON_GOLEM", "ITEM", "ITEM_DISPLAY", "ITEM_FRAME", "JUNGLE_BOAT",
        "JUNGLE_CHEST_BOAT", "LEASH_KNOT", "LIGHTNING_BOLT", "LINGERING_POTION", "LLAMA",
        "LLAMA_SPIT", "MAGIC_HORSE_WIDTH", "MAGMA_CUBE", "MANGROVE_BOAT",
        "MANGROVE_CHEST_BOAT", "MANNEQUIN", "MARKER", "MINECART", "MOOSHROOM", "MULE",
        "NAUTILUS", "OAK_BOAT", "OAK_CHEST_BOAT", "OCELOT", "OMINOUS_ITEM_SPAWNER",
        "OP_ONLY_CUSTOM_DATA", "PAINTING", "PALE_OAK_BOAT", "PALE_OAK_CHEST_BOAT", "PANDA",
        "PARCHED", "PARROT", "PHANTOM", "PIG", "PIGLIN", "PIGLIN_BRUTE", "PILLAGER",
        "PLAYER", "POLAR_BEAR", "PUFFERFISH", "RABBIT", "RAVAGER", "SALMON", "SHEEP",
        "SHULKER", "SHULKER_BULLET", "SILVERFISH", "SKELETON", "SKELETON_HORSE", "SLIME",
        "SMALL_FIREBALL", "SNIFFER", "SNOWBALL", "SNOW_GOLEM", "SPAWNER_MINECART",
        "SPECTRAL_ARROW", "SPIDER", "SPLASH_POTION", "SPRUCE_BOAT", "SPRUCE_CHEST_BOAT",
        "SQUID", "STRAY", "STRIDER", "TADPOLE", "TEXT_DISPLAY", "TNT", "TNT_MINECART",
        "TRADER_LLAMA", "TRIDENT", "TROPICAL_FISH", "TURTLE", "VEX", "VILLAGER",
        "VINDICATOR", "WANDERING_TRADER", "WARDEN", "WIND_CHARGE", "WITCH", "WITHER",
        "WITHER_SKELETON", "WITHER_SKULL", "WOLF", "ZOGLIN", "ZOMBIE", "ZOMBIE_HORSE",
        "ZOMBIE_NAUTILUS", "ZOMBIE_VILLAGER", "ZOMBIFIED_PIGLIN"
    };

    private static final String[] BLOCK_ENTITY_TYPE_CONSTANTS = {
        "BANNER", "BARREL", "BEACON", "BEEHIVE", "BELL", "BLAST_FURNACE", "BREWING_STAND",
        "BRUSHABLE_BLOCK", "CALIBRATED_SCULK_SENSOR", "CAMPFIRE", "CHEST",
        "CHISELED_BOOKSHELF", "COMMAND_BLOCK", "COMPARATOR", "CONDUIT",
        "COPPER_GOLEM_STATUE", "CRAFTER", "CREAKING_HEART", "DAYLIGHT_DETECTOR",
        "DECORATED_POT", "DISPENSER", "DROPPER", "ENCHANTING_TABLE", "ENDER_CHEST",
        "END_GATEWAY", "END_PORTAL", "FURNACE", "HANGING_SIGN", "HOPPER", "JIGSAW",
        "JUKEBOX", "LECTERN", "MOB_SPAWNER", "OP_ONLY_CUSTOM_DATA", "PISTON",
        "SCULK_CATALYST", "SCULK_SENSOR", "SCULK_SHRIEKER", "SHELF", "SHULKER_BOX", "SIGN",
        "SKULL", "SMOKER", "STRUCTURE_BLOCK", "TEST_BLOCK", "TEST_INSTANCE_BLOCK",
        "TRAPPED_CHEST", "TRIAL_SPAWNER", "VAULT"
    };

}
