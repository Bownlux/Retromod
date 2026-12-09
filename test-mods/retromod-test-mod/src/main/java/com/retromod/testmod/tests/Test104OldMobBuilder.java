/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import com.retromod.testmod.keyed.KeyedMobBuild;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.DefaultAttributeRegistry;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

/**
 * Fabric API's old mob and living builders, as Kiwi builds them: a mob builder kept as a plain builder before its
 * category and factory are set, and a living builder. From 1.21.2 also a mob built with the keyed build of a mod
 * built for 1.21.2 to 26.1. Fabric API 26.2 removed the builder.
 */
public final class Test104OldMobBuilder implements Test {

    public static final Identifier CRITTER_ID = new Identifier("retromod_test_mod", "old_builder_critter");
    public static final Identifier STATUE_ID = new Identifier("retromod_test_mod", "old_builder_statue");
    public static final Identifier KEYED_ID = new Identifier("retromod_test_mod", "old_builder_keyed_critter");
    public static EntityType<Critter> critter;
    public static EntityType<ArmorStandEntity> statue;
    public static EntityType<KeyedMobBuild.KeyedCritter> keyed;

    @Override
    public String description() {
        return "old createMob and createLiving builders register types with their attributes, spawn placement and category";
    }

    @Override
    public TestResult run() {
        FabricEntityTypeBuilder<Critter> builder = FabricEntityTypeBuilder.<Critter>createMob()
                .defaultAttributes(Critter::createAttributes)
                .spawnRestriction(SpawnRestriction.Location.ON_GROUND, Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                        (type, world, reason, pos, random) -> true);
        builder.spawnGroup(SpawnGroup.CREATURE).entityFactory(Critter::new).dimensions(EntityDimensions.fixed(0.6f, 0.6f));
        critter = Registry.register(Registries.ENTITY_TYPE, CRITTER_ID, builder.build());
        statue = Registry.register(Registries.ENTITY_TYPE, STATUE_ID, FabricEntityTypeBuilder.<ArmorStandEntity>createLiving()
                .spawnGroup(SpawnGroup.MISC).entityFactory(ArmorStandEntity::new).dimensions(EntityDimensions.fixed(0.5f, 1.9f))
                .defaultAttributes(ArmorStandEntity::createLivingAttributes).build());
        // Fabric API before 1.21.2 has no keyed build, so a mod built for those hosts never calls it.
        if (hostBuildsFromKeys()) keyed = KeyedMobBuild.register(KEYED_ID);
        return TestResult.success();
    }

    /** Whether Fabric API's old builder took a key on this host, which it did from 1.21.2 until 26.2 removed it. */
    static boolean hostBuildsFromKeys() {
        try {
            Version host = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion();
            return host.compareTo(Version.parse("1.21.2")) >= 0;
        } catch (VersionParsingException e) {
            return false;
        }
    }

    /** Once the server started: the types kept what their old builders asked for, and a critter can be built. */
    public static Test checkOnServer(MinecraftServer server) {
        return new Test() {
            @Override
            public String description() {
                return "the old builders' types, a keyed one included, have their default attributes, spawn placement and category";
            }

            @Override
            public TestResult run() {
                if (critter == null || statue == null) return TestResult.fail("the types were not registered");
                if (!DefaultAttributeRegistry.hasDefinitionFor(critter)) return TestResult.fail("the critter has no default attributes");
                if (!DefaultAttributeRegistry.hasDefinitionFor(statue)) return TestResult.fail("the statue has no default attributes");
                if (SpawnRestriction.getLocation(critter) != SpawnRestriction.Location.ON_GROUND) {
                    return TestResult.fail("the critter spawns " + SpawnRestriction.getLocation(critter) + ", not on the ground");
                }
                if (critter.getSpawnGroup() != SpawnGroup.CREATURE) return TestResult.fail("the critter's group is " + critter.getSpawnGroup());
                Critter built = new Critter(critter, server.getOverworld());
                if (built.getMaxHealth() != 7.0f) return TestResult.fail("the critter's health is " + built.getMaxHealth() + ", not its attributes' 7");
                if (!hostBuildsFromKeys()) return TestResult.success();
                // Without its attributes a keyed critter threw NullPointerException here, when it was created.
                if (keyed == null) return TestResult.fail("the keyed critter was not registered");
                if (!DefaultAttributeRegistry.hasDefinitionFor(keyed)) return TestResult.fail("the keyed critter has no default attributes");
                if (keyed.getSpawnGroup() != SpawnGroup.CREATURE) return TestResult.fail("the keyed critter's group is " + keyed.getSpawnGroup());
                KeyedMobBuild.KeyedCritter keyedBuilt = keyed.create(server.getOverworld());
                if (keyedBuilt == null) return TestResult.fail("the keyed critter's type has no factory");
                return keyedBuilt.getMaxHealth() == 9.0f ? TestResult.success()
                        : TestResult.fail("the keyed critter's health is " + keyedBuilt.getMaxHealth() + ", not its attributes' 9");
            }
        };
    }

    public static class Critter extends PathAwareEntity {
        protected Critter(EntityType<? extends PathAwareEntity> type, World world) {
            super(type, world);
        }

        static DefaultAttributeContainer.Builder createAttributes() {
            return MobEntity.createMobAttributes().add(EntityAttributes.GENERIC_MAX_HEALTH, 7.0);
        }
    }
}
