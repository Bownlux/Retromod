/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod;

import com.retromod.testmod.tests.Test35ServerRawChannels;
import com.retromod.testmod.tests.Test36ServerTypedPackets;
import com.retromod.testmod.tests.Test37PacketSenderListeners;
import com.retromod.testmod.tests.Test107LegacyChannelWire;
import com.retromod.testmod.tests.Test148OldNetworkingV0;
import com.retromod.testmod.tests.Test150OldCommandsAndLifecycleV0;
import com.retromod.testmod.tests.Test151OldMiningLevels;
import com.retromod.testmod.tests.Test178OldServerLootManager;
import com.retromod.testmod.tests.Test179OldGallopSoundOverride;
import com.retromod.testmod.tests.Test109OldBlockSoundGroup;
import com.retromod.testmod.tests.Test110OldDyeColors;
import com.retromod.testmod.tests.Test111OldCommandArguments;
import com.retromod.testmod.tests.Test113OldCommandTree;
import com.retromod.testmod.tests.Test174OldDispatcherRuns;
import com.retromod.testmod.tests.Test118OldLootEvents;
import com.retromod.testmod.tests.Test119OldLootEventsOnHost;
import com.retromod.testmod.tests.Test120OldResourceConditionsAndKeys;
import com.retromod.testmod.tests.Test121OldReloadListenerOnHost;
import com.retromod.testmod.tests.Test41LegacyRenderLayersAndColors;
import com.retromod.testmod.tests.Test44LegacyTooltipCallbacks;
import com.retromod.testmod.tests.Test46LibraryStandInAcrossJars;
import com.retromod.testmod.tests.Test47LegacyLootNumbers;
import com.retromod.testmod.tests.Test48LegacyLootEntries;
import com.retromod.testmod.tests.Test49LegacyBlockAndArmorShapes;
import com.retromod.testmod.tests.Test50RenamedMembersAndEitherHolder;
import com.retromod.testmod.tests.Test142OldBlockSettingsAndWoodTypes;
import com.retromod.testmod.tests.Test143OldPointOfInterest;
import com.retromod.testmod.tests.Test144OldPacketFactoryReference;
import com.retromod.testmod.tests.Test51LegacyContentRegistries;
import com.retromod.testmod.tests.Test52ContentRegistriesOnHost;
import com.retromod.testmod.tests.Test53LegacyTradesAndBrewing;
import com.retromod.testmod.tests.Test56LegacyCopperConstants;
import com.retromod.testmod.tests.Test54TradesAndBrewingOnHost;
import com.retromod.testmod.tests.Test55LegacyExplosionOnHost;
import com.retromod.testmod.tests.Test57LegacyBufferHelpers;
import com.retromod.testmod.tests.Test58SmallVanillaMembers;
import com.retromod.testmod.tests.Test59SmallVanillaMembersOnServer;
import com.retromod.testmod.tests.Test61UnitCodecs;
import com.retromod.testmod.tests.Test62OldDataAndFinalShapes;
import com.retromod.testmod.tests.Test63IdentifierBufferAndFormatting;
import com.retromod.testmod.tests.Test64ChunkKeysWeightsAndProfessions;
import com.retromod.testmod.tests.Test136OldTransferVariants;
import com.retromod.testmod.tests.Test137OldBiomeEffectsAndTags;
import com.retromod.testmod.tests.Test138OldGameRuleRegistry;
import com.retromod.testmod.tests.Test139OldSleepTimeEvent;
import com.retromod.testmod.tests.Test140OldPickBlockEvents;
import com.retromod.testmod.tests.Test65OldSurfaceRules;
import com.retromod.testmod.tests.Test66SurfaceRulesOnHost;
import com.retromod.testmod.tests.Test69OldDensityFunctions;
import com.retromod.testmod.tests.Test68SurfaceRuleAccessorOnHost;
import com.retromod.testmod.tests.Test70RegistryTagPairs;
import com.retromod.testmod.tests.Test73EarlyItemStacks;
import com.retromod.testmod.tests.Test75OldEnchantmentRegistry;
import com.retromod.testmod.tests.Test77OldTextJson;
import com.retromod.testmod.tests.Test78OldTextAdapterSubclass;
import com.retromod.testmod.tests.Test87DeferredRegistryIds;
import com.retromod.testmod.tests.Test88ConstructorInjectFollowsHost;
import com.retromod.testmod.tests.Test92GeckoLibBone;
import com.retromod.testmod.tests.Test131OldScreenHandlerRegistry;
import com.retromod.testmod.tests.Test96OwnScreenHelperAndEitherCodec;
import com.retromod.testmod.tests.Test97GrownShadows;
import com.retromod.testmod.tests.Test98BundledLibraryNames;
import com.retromod.testmod.tests.Test99ItemNameBlockItem;
import com.retromod.testmod.tests.Test100DecocraftShapes;
import com.retromod.testmod.tests.Test104OldMobBuilder;
import com.retromod.testmod.tests.Test105OldContextMapBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

import java.util.List;

/** Common entry point, so the server cases also run on a dedicated server. */
public class RetromodTestModServer implements ModInitializer {

    @Override
    public void onInitialize() {
        // Test41 registers its block, so it runs before the registries freeze, on both sides.
        TestPhases.run("common-init", List.of(new Test41LegacyRenderLayersAndColors(),
                new Test44LegacyTooltipCallbacks(), new Test46LibraryStandInAcrossJars(),
                new Test47LegacyLootNumbers(), new Test48LegacyLootEntries(),
                new Test49LegacyBlockAndArmorShapes(), new Test50RenamedMembersAndEitherHolder(),
                new Test51LegacyContentRegistries(), new Test53LegacyTradesAndBrewing(),
                new Test56LegacyCopperConstants(), new Test57LegacyBufferHelpers(), new Test58SmallVanillaMembers(),
                new Test61UnitCodecs(), new Test62OldDataAndFinalShapes(),
                new Test63IdentifierBufferAndFormatting(), new Test64ChunkKeysWeightsAndProfessions(),
                new Test65OldSurfaceRules(), new Test69OldDensityFunctions(),
                // Registers game rules and a biome modification, so before the registries freeze and the server loads biomes.
                new Test136OldTransferVariants(), new Test137OldBiomeEffectsAndTags(), new Test138OldGameRuleRegistry(),
                new Test139OldSleepTimeEvent(), new Test140OldPickBlockEvents(),
                // Item stacks built here, before a 26.x world binds item components; checked once the server starts.
                new Test73EarlyItemStacks(),
                // Registers a block and items built before their ids, so before the registries freeze.
                new Test87DeferredRegistryIds(),
                new Test96OwnScreenHelperAndEitherCodec(), new Test98BundledLibraryNames(),
                // Registers an item built before its id, so it also runs before the registries freeze.
                new Test99ItemNameBlockItem(),
                // Registers the seat type before the registries freeze, and on a client its plugin, outline hook and renderer.
                new Test100DecocraftShapes(),
                // Registers types from the old mob and living builders, so before the registries freeze.
                new Test104OldMobBuilder(), new Test105OldContextMapBuilder(), new Test110OldDyeColors(),
                new Test111OldCommandArguments(),
                // Deferred: before Retromod handed the argument class back, this class failed verification when it loaded.
                TestPhases.deferred("an old argument factory's result parses and lists its examples as the argument class",
                        () -> new com.retromod.testmod.tests.Test191OldArgumentFactoryUse()),
                // Deferred: on 26.4 the class names oshi 6's SystemInfo, which only Retromod's move to oshi 7 makes load.
                TestPhases.deferred("oshi 6's new SystemInfo() still reads the operating system and the processor",
                        () -> new com.retromod.testmod.tests.Test192OldSystemInfo()),
                // Deferred: on 26.4 the class names oshi 6's PlatformEnum, which only Retromod's move to oshi 7 makes load.
                TestPhases.deferred("oshi 6's SystemInfo.getCurrentPlatform() still names the platform the server runs on",
                        () -> new com.retromod.testmod.tests.Test206OldCurrentPlatform()),
                // Registers an argument type and a command callback, so before the registries freeze.
                new Test113OldCommandTree(), new Test174OldDispatcherRuns(),
                // Registers a block with an old sound group, so before the registries freeze.
                new Test109OldBlockSoundGroup(),
                // Registers two menu types through the old screen handler registry, so before the registries freeze.
                new Test131OldScreenHandlerRegistry(),
                // Registers wood and block set types and a point of interest, so before the registries freeze.
                new Test142OldBlockSettingsAndWoodTypes(), new Test143OldPointOfInterest(),
                new com.retromod.testmod.tests.Test182OldFlowingFluid(), new com.retromod.testmod.tests.Test183OldWaterAndLavaForms(),
                // Loot hooks and a reload listener must be in place before the server loads its data.
                new Test118OldLootEvents(), new Test120OldResourceConditionsAndKeys(),
                // Registers a commands v0 command and v0 server callbacks before the server builds its commands.
                new Test150OldCommandsAndLifecycleV0()));
        try {
            // The server cases wait for the server to start, because they need its worlds.
            ServerLifecycleEvents.SERVER_STARTED.register(server -> TestPhases.run("server-started", List.of(
                    new Test35ServerRawChannels(server),
                    // Typed packets are not bridged on Fabric 1.20.5 to 1.21.11, so these load only when they run.
                    TestPhases.deferred("old typed packets register, read, answer and unregister on the server",
                            () -> new Test36ServerTypedPackets(server)),
                    TestPhases.deferred("old PacketSender sends and listeners reach the host sender",
                            () -> new Test37PacketSenderListeners()),
                    new Test107LegacyChannelWire(server), new Test144OldPacketFactoryReference(),
                    new Test52ContentRegistriesOnHost(server),
                    new Test54TradesAndBrewingOnHost(server), new Test55LegacyExplosionOnHost(server),
                    new Test59SmallVanillaMembersOnServer(server), new Test66SurfaceRulesOnHost(server),
                    new Test68SurfaceRuleAccessorOnHost(server), new Test70RegistryTagPairs(),
                    Test73EarlyItemStacks.checkOnServer(server), new Test75OldEnchantmentRegistry(),
                    new Test77OldTextJson(), new Test78OldTextAdapterSubclass(),
                    Test137OldBiomeEffectsAndTags.checkOnServer(),
                    Test87DeferredRegistryIds.checkOnServer(server),
                    // Players hold an inventory, so a dedicated server applies this mixin too.
                    new Test88ConstructorInjectFollowsHost(), new Test97GrownShadows(server),
                    Test100DecocraftShapes.checkOnServer(server), Test100DecocraftShapes.checkSleepOnServer(server),
                    Test104OldMobBuilder.checkOnServer(server), Test113OldCommandTree.checkOnServer(server), Test174OldDispatcherRuns.checkOnServer(server),
                    new Test119OldLootEventsOnHost(), new Test121OldReloadListenerOnHost(),
                    new Test148OldNetworkingV0(server), Test150OldCommandsAndLifecycleV0.checkOnServer(server),
                    // Block tags are bound once the server has loaded its data.
                    new Test151OldMiningLevels(), new Test178OldServerLootManager(server), new Test179OldGallopSoundOverride(server),
                    // The spawn chunk is loaded once the server has started.
                    new com.retromod.testmod.tests.Test190OldQuartBiomeWrite(server),
                    // After Test142 registered its sets, which the listing must take without two equal ones.
                    new com.retromod.testmod.tests.Test194DistinctBlockSetTypes(),
                    // The tool check reads block tags, which are bound once the server has loaded its data.
                    new com.retromod.testmod.tests.Test202RefmapWrapGrownCall(),
                    // Hooks on methods 26.4 moved to another class; both need the server's overworld.
                    new com.retromod.testmod.tests.Test214MovedOverrideHook(server),
                    new com.retromod.testmod.tests.Test215MovedStaticHook(server),
                    // Reads the manifest Retromod stamped, so it shows which release the jar was translated for.
                    new com.retromod.testmod.tests.Test222TranslatedForRunningHost())));
            // Only GeckoLib 4 has the bone API this case turns; without it the case is left out.
            if (Test92GeckoLibBone.applies()) {
                ServerLifecycleEvents.SERVER_STARTED.register(server -> TestPhases.run("server-started-geckolib",
                        List.of(new Test92GeckoLibBone())));
            } else {
                System.out.println("[Retromod-Test] Test92 skipped: GeckoLib 4 is not installed");
            }
        } catch (NoClassDefFoundError e) {
            System.err.println("[Retromod-Test] Fabric API not installed - server-started test phase skipped ("
                    + e.getMessage() + ")");
        }
    }
}
