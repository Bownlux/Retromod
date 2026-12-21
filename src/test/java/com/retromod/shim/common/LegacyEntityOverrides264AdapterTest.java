/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** An old entity's fall damage, same-entity and consume sound overrides answer 26.4's calls, and its super calls reach 26.4's forms. */
class LegacyEntityOverrides264AdapterTest {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("26.4's fall damage call reaches the old override with the entity's vertical motion, and its super call reaches 26.4's form")
    void fallDamage(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object dragon = run.loadClass("mod.Dragon").getConstructor().newInstance();
        run.loadClass("net.minecraft.world.entity.Entity").getMethod("land", boolean.class).invoke(dragon, true);
        assertEquals("mod ya=-0.5 ground=true; host ground=true", dragon.toString());
    }

    @Test
    @DisplayName("26.4's same-entity check reaches the old is override, whose super call reaches 26.4's check")
    void sameEntity(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Class<?> entity = run.loadClass("net.minecraft.world.entity.Entity");
        Object dragon = run.loadClass("mod.Dragon").getConstructor().newInstance();
        Object other = entity.getConstructor().newInstance();
        assertEquals(Boolean.TRUE, entity.getMethod("isPartOfSameEntityGraph", entity).invoke(dragon, dragon));
        assertEquals(Boolean.FALSE, entity.getMethod("isPartOfSameEntityGraph", entity).invoke(dragon, other));
        run.loadClass("mod.Dragon").getField("partner").set(dragon, other);
        assertEquals(Boolean.TRUE, entity.getMethod("isPartOfSameEntityGraph", entity).invoke(dragon, other), "the override's partner counts");
        assertEquals(Boolean.TRUE, run.call("mod/Calls", "same", dragon, dragon), "an old call names the new check");
    }

    @Test
    @DisplayName("An old equip sound super call drops the stack and reads 26.4's optional sound, with no sound read as null")
    void equipSound(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object dragon = run.loadClass("mod.Dragon").getConstructor().newInstance();
        assertEquals("sound for head", String.valueOf(run.loadClass("mod.Dragon").getMethod("sound", String.class).invoke(dragon, "head")));
        assertEquals("null", String.valueOf(run.loadClass("mod.Dragon").getMethod("sound", String.class).invoke(dragon, "none")));
    }

    @Test
    @DisplayName("An old entity's consume sound override answers 26.4's consume sound query as a registered holder")
    void consumeSound(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object eater = run.loadClass("mod.Eater").getConstructor().newInstance();
        Object sound = run.loadClass("net.minecraft.world.entity.LivingEntity").getMethod("eatingSound").invoke(eater);
        assertEquals("holder of crunch", sound);
        assertSame(run.loadClass("com.retromod.legacyapi.minecraft.world.item.component.LegacyOverrideConsumeSound"),
                run.loadClass("mod.Eater").getInterfaces()[0], "the old interface is the rebuilt one");
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", t -> {
            RebuiltApiClasses.registerTree(t, LegacyEntityOverrides264Adapter.CONSUME_SOUND);
            t.registerClassRedirect("net/minecraft/world/item/component/Consumable$OverrideConsumeSound", LegacyEntityOverrides264Adapter.CONSUME_SOUND);
            t.enablePostProcess(LegacyEntityOverrides264Adapter.FLAG);
        }, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/Dragon.java", """
                package mod;
                import net.minecraft.world.entity.*;
                public class Dragon extends LivingEntity {
                    public Entity partner;
                    @Override
                    protected void checkFallDamage(double ya, boolean onGround, net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.BlockPos pos) {
                        log.append("mod ya=").append(ya).append(" ground=").append(onGround).append("; ");
                        super.checkFallDamage(ya, onGround, state, pos);
                    }
                    @Override
                    public boolean is(Entity entity) { return super.is(entity) || entity == partner; }
                    public Object sound(String slot) {
                        return getEquipSound(new EquipmentSlot(slot), new net.minecraft.world.item.ItemStack(), new net.minecraft.world.item.equipment.Equippable());
                    }
                }
                """);
        sources.put("mod/Eater.java", """
                package mod;
                public class Eater extends net.minecraft.world.entity.LivingEntity implements net.minecraft.world.item.component.Consumable.OverrideConsumeSound {
                    public net.minecraft.sounds.SoundEvent getConsumeSound(net.minecraft.world.item.ItemStack stack) { return new net.minecraft.sounds.SoundEvent("crunch"); }
                }
                """);
        sources.put("mod/Calls.java", """
                package mod;
                public class Calls {
                    public static boolean same(net.minecraft.world.entity.LivingEntity living, net.minecraft.world.entity.Entity other) { return living.is(other); }
                }
                """);
        return sources;
    }

    // 26.3 (the old shapes) or 26.4 (the new ones), with the real descriptors the adapter matches.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/world/phys/Vec3.java", "package net.minecraft.world.phys; public class Vec3 { public final double y; public Vec3(double y) { this.y = y; } }");
        sources.put("net/minecraft/world/entity/Entity.java", is264 ? """
                package net.minecraft.world.entity;
                public class Entity {
                    public final StringBuilder log = new StringBuilder();
                    public net.minecraft.world.phys.Vec3 getDeltaMovement() { return new net.minecraft.world.phys.Vec3(-0.5); }
                    protected void checkFallDamage(boolean onGround, net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.BlockPos pos) {
                        log.append("host ground=").append(onGround);
                    }
                    public void land(boolean onGround) { checkFallDamage(onGround, null, null); }
                    public Entity getGraphRoot() { return this; }
                    public boolean isPartOfSameEntityGraph(Entity other) { return getGraphRoot() == other.getGraphRoot(); }
                    public String toString() { return log.toString(); }
                }
                """ : """
                package net.minecraft.world.entity;
                public class Entity {
                    public final StringBuilder log = new StringBuilder();
                    protected void checkFallDamage(double ya, boolean onGround, net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.BlockPos pos) {}
                    public boolean is(Entity other) { return this == other; }
                }
                """);
        sources.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public class Holder<T> { private final String text; public Holder(String text) { this.text = text; } public String toString() { return text; } }
                """);
        sources.put("net/minecraft/sounds/SoundEvent.java", """
                package net.minecraft.sounds;
                public class SoundEvent { private final String id; public SoundEvent(String id) { this.id = id; } public String toString() { return id; } }
                """);
        sources.put("net/minecraft/world/item/ItemStack.java", "package net.minecraft.world.item; public class ItemStack {}");
        sources.put("net/minecraft/world/entity/EquipmentSlot.java",
                "package net.minecraft.world.entity; public class EquipmentSlot { private final String name; public EquipmentSlot(String name) { this.name = name; } public String toString() { return name; } }");
        sources.put("net/minecraft/world/level/block/state/BlockState.java", "package net.minecraft.world.level.block.state; public class BlockState {}");
        sources.put("net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos {}");
        sources.put("net/minecraft/world/item/equipment/Equippable.java", "package net.minecraft.world.item.equipment; public class Equippable {}");
        sources.put("net/minecraft/world/entity/LivingEntity.java", is264 ? """
                package net.minecraft.world.entity;
                public class LivingEntity extends Entity {
                    protected final java.util.Optional<net.minecraft.core.Holder<?>> getEquipSound(EquipmentSlot slot, net.minecraft.world.item.equipment.Equippable equippable) {
                        return slot.toString().equals("none") ? java.util.Optional.empty() : java.util.Optional.of(new net.minecraft.core.Holder<>("sound for " + slot));
                    }
                    public java.util.Optional<net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent>> getConsumeSoundOverride(net.minecraft.world.item.ItemStack stack) {
                        return java.util.Optional.empty();
                    }
                    public String eatingSound() { return getConsumeSoundOverride(new net.minecraft.world.item.ItemStack()).map(Object::toString).orElse("none"); }
                }
                """ : """
                package net.minecraft.world.entity;
                public class LivingEntity extends Entity {
                    protected net.minecraft.core.Holder<?> getEquipSound(EquipmentSlot slot, net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.equipment.Equippable equippable) {
                        return null;
                    }
                }
                """);
        sources.put("net/minecraft/world/entity/player/Player.java", "package net.minecraft.world.entity.player; public class Player extends net.minecraft.world.entity.LivingEntity {}");
        if (!is264) {
            sources.put("net/minecraft/world/item/component/Consumable.java", """
                    package net.minecraft.world.item.component;
                    public class Consumable {
                        public interface OverrideConsumeSound { net.minecraft.sounds.SoundEvent getConsumeSound(net.minecraft.world.item.ItemStack stack); }
                    }
                    """);
        }
        sources.put("net/minecraft/core/Registry.java", """
                package net.minecraft.core;
                public interface Registry<T> { Holder<T> wrapAsHolder(T value); }
                """);
        sources.put("net/minecraft/core/registries/BuiltInRegistries.java", """
                package net.minecraft.core.registries;
                public class BuiltInRegistries {
                    public static final net.minecraft.core.Registry<net.minecraft.sounds.SoundEvent> SOUND_EVENT = value -> new net.minecraft.core.Holder<>("holder of " + value);
                }
                """);
        return sources;
    }
}
