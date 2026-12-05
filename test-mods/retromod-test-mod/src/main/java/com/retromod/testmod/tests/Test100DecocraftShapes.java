/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.s2c.play.EntitySpawnS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Decocraft 3.0.7's shapes (#448): a model loading plugin class, an old block outline callback, a seat built with the old builder, and old sleep callbacks. */
public final class Test100DecocraftShapes implements Test {

    public static final Identifier SEAT_ID = new Identifier("retromod_test_mod", "decocraft_seat");
    public static EntityType<Seat> seat;
    /** Set when the plugin's old onInitializeModelLoader runs, which only a client loading its models does. */
    public static volatile boolean pluginInitialized;
    /** The entity whose sleep checks the server case answers; every other sleeper gets PASS, which keeps vanilla's answer. */
    static volatile Object sleepProbe;
    static volatile ActionResult sleepAnswer = ActionResult.PASS;

    @Override
    public String description() {
        return "a model loading plugin class, an old block outline callback and a seat entity built for 1.20.1";
    }

    @Override
    public TestResult run() {
        // Decocraft builds its seat with Fabric API's old builder, which 26.1's Fabric API still ships and 26.2 removed.
        seat = Registry.register(Registries.ENTITY_TYPE, SEAT_ID,
                FabricEntityTypeBuilder.<Seat>create(SpawnGroup.MISC, Seat::new).dimensions(EntityDimensions.fixed(0.1f, 0.1f))
                        .trackRangeBlocks(10).trackedUpdateRate(20).build());
        // Decocraft's bed handler answers with an ActionResult; Fabric API 26.1 asks it for an EventResult every tick an entity sleeps.
        EntitySleepEvents.ALLOW_BED.register((entity, pos, state, vanillaResult) -> entity == sleepProbe ? sleepAnswer : ActionResult.PASS);
        EntitySleepEvents.ALLOW_NEARBY_MONSTERS.register((player, pos, vanillaResult) ->
                player == null && sleepProbe != null ? sleepAnswer : ActionResult.PASS);
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return TestResult.success();
        try {
            Client.register();
            return TestResult.success();
        } catch (Throwable t) {
            return TestResult.fail(t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** At world join on a client: the plugin class was asked to initialize while models loaded. */
    public static Test checkOnWorldJoin() {
        return new Test() {
            @Override
            public String description() {
                return "Fabric API initialized the old model loading plugin class";
            }

            @Override
            public TestResult run() {
                return pluginInitialized ? TestResult.success()
                        : TestResult.fail("onInitializeModelLoader never ran, so the plugin's models are missing");
            }
        };
    }

    /** Once the server started: a seat is built and spawned, which runs its empty data and save overrides on the host. */
    public static Test checkOnServer(MinecraftServer server) {
        return new Test() {
            @Override
            public String description() {
                return "a seat entity with empty 1.20.1 data and save overrides is built and spawned";
            }

            @Override
            public TestResult run() {
                if (seat == null) return TestResult.fail("the seat type was not registered");
                ServerWorld world = server.getOverworld();
                Seat entity = new Seat(seat, world);
                entity.setPosition(0.5, 320.0, 0.5);
                // Spawned and left in the world, so the world's own save at shutdown also writes it.
                return world.spawnEntity(entity) ? TestResult.success() : TestResult.fail("the world refused the seat");
            }
        };
    }

    /** Once the server started: the old sleep lambdas answer the 26.x invokers, and a villager sleeps in a bed, so the host asks them every tick. */
    public static Test checkSleepOnServer(MinecraftServer server) {
        return new Test() {
            @Override
            public String description() {
                return "old ALLOW_BED and ALLOW_NEARBY_MONSTERS lambdas answer the host, and a villager sleeps in a bed";
            }

            @Override
            public TestResult run() {
                ServerWorld world = server.getOverworld();
                VillagerEntity villager = new VillagerEntity(EntityType.VILLAGER, world);
                BlockPos head = new BlockPos(0, 300, 0);
                try {
                    sleepProbe = villager;
                    // SUCCESS must come back as a result that consumes the action, FAIL and PASS as themselves.
                    for (ActionResult answer : new ActionResult[]{ActionResult.SUCCESS, ActionResult.FAIL, ActionResult.PASS}) {
                        sleepAnswer = answer;
                        ActionResult bed = EntitySleepEvents.ALLOW_BED.invoker().allowBed(villager, head,
                                Blocks.RED_BED.getDefaultState(), true);
                        ActionResult monsters = EntitySleepEvents.ALLOW_NEARBY_MONSTERS.invoker().allowNearbyMonsters(null, head, true);
                        if (!sameKind(bed, answer)) return TestResult.fail("ALLOW_BED gave " + bed + " for " + answer);
                        if (!sameKind(monsters, answer)) return TestResult.fail("ALLOW_NEARBY_MONSTERS gave " + monsters + " for " + answer);
                    }
                } finally {
                    sleepProbe = null;
                    sleepAnswer = ActionResult.PASS;
                }
                // A bed's default state faces north, so its foot is one block south of its head.
                world.setChunkForced(0, 0, true);
                world.setBlockState(head, Blocks.RED_BED.getDefaultState().with(BedBlock.PART, BedPart.HEAD));
                world.setBlockState(head.south(), Blocks.RED_BED.getDefaultState());
                villager.setPosition(0.5, 300.6, 0.5);
                if (!world.spawnEntity(villager)) return TestResult.fail("the world refused the villager");
                villager.sleep(head);
                return villager.isSleeping() ? TestResult.success() : TestResult.fail("the villager did not lie down");
            }
        };
    }

    private static boolean sameKind(ActionResult result, ActionResult expected) {
        if (expected == ActionResult.SUCCESS) return result != null && result.isAccepted();
        return result == expected;
    }

    /** Decocraft's seat: it defines no data and stores nothing. */
    public static final class Seat extends Entity {
        public Seat(EntityType<?> type, World world) {
            super(type, world);
        }

        @Override
        protected void initDataTracker() {
        }

        @Override
        protected void readCustomDataFromNbt(NbtCompound nbt) {
        }

        @Override
        protected void writeCustomDataToNbt(NbtCompound nbt) {
        }

        @Override
        public Packet<ClientPlayPacketListener> createSpawnPacket() {
            return new EntitySpawnS2CPacket(this);
        }
    }

    /** Client classes, loaded only on a client. */
    static final class Client {
        static void register() {
            ModelLoadingPlugin.register(new OldPlugin());
            // A placement preview hook: returning true keeps the vanilla outline.
            WorldRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, hit) -> true);
            EntityRendererRegistry.register(seat, SeatRenderer::new);
        }
    }

    /** Decocraft's BBModelLoadingPlugin: a class, whose method 1.21.2 renamed to initialize. */
    static final class OldPlugin implements ModelLoadingPlugin {
        @Override
        public void onInitializeModelLoader(Context pluginContext) {
            pluginInitialized = true;
        }
    }

    /** Decocraft's seat renderer, which never draws. */
    static final class SeatRenderer extends EntityRenderer<Seat> {
        SeatRenderer(EntityRendererFactory.Context context) {
            super(context);
        }

        @Override
        public Identifier getTexture(Seat entity) {
            return null;
        }
    }
}
