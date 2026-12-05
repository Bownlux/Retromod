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
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Calls a 1.21.1 mod makes to members Minecraft removed by 26.3 run on the rebuilt helpers against a host of that shape. */
class LegacyRemovedMemberBridgeTest {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Armor slots, owner ids, ABGR colors, nearest directions, block centers and component patches answer on a 26.3 host")
    void oldCallsAnswerOnTheNewHost(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, "26.3");
        assertEquals("feet,legs,chest,head", run.call("mod/Calls", "armor"));
        assertEquals("00000000-0000-0001-0000-000000000002", run.call("mod/Calls", "owner"));
        assertEquals(0x80332211, run.call("mod/Calls", "abgr"), "color(alpha, blue, green, red) packs alpha, blue, green, red");
        assertEquals(0x11, run.call("mod/Calls", "abgrRed"));
        assertEquals("UP", run.call("mod/Calls", "nearest"));
        assertEquals("1.5,2.5,3.5", run.call("mod/Calls", "center"));
        assertEquals("set:7 removed:true untouched:true", run.call("mod/Calls", "patch"));
        assertEquals("true,false", run.call("mod/Calls", "doors"), "#440: Envelope's pigeon passes doors through its node evaluator");
        assertEquals("true", run.call("mod/Calls", "goals"), "#440: Envelope's pigeon goals check water and their home radius");
        assertEquals("near", run.call("mod/Calls", "nearestEntity"), "#440: the nearest accepted entity, read on a server level");
        assertEquals("found", run.call("mod/Calls", "nearestInArea"), "the typed lookup in an area moved the same way");
        assertEquals("pigeon kept:true loot:true", run.call("mod/Calls", "convert"),
                "#440: Envelope's charred pigeon turns into a pigeon, keeping its equipment and loot pickup together");
        assertEquals("limiter:true always:false count:3", run.call("mod/Calls", "particles"),
                "#440: Envelope's courier sends its long-distance particles to one player");
    }

    @Test
    @DisplayName("Hand slots read a living entity's two hands and nothing for others, and local control reads the new name (#443)")
    void handSlotsAndLocalControlAnswerOnTheNewHost(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, "26.3");
        assertEquals("main,off", run.call("mod/Calls", "hands"), "Gravity Changer's anchor check reads the hands this way");
        assertEquals(true, run.call("mod/Calls", "authority"));
    }

    @Test
    @DisplayName("A render call runs on the client's task queue, names follow the HUD, and GUI lighting setups are dropped")
    void clientCallsAnswerOnTheNewHost(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, "26.3");
        assertEquals("queued:ran", run.call("mod/Calls", "renderCall"));
        assertEquals(false, run.call("mod/Calls", "names"), "the fake HUD is hidden");
        assertEquals("lit", run.call("mod/Calls", "lighting"));
    }

    @Test
    @DisplayName("A host that still has a member keeps the mod's call, and offline the target version decides")
    void hostsWithTheMembersAreLeftAlone() {
        ClassNode living = new ClassNode();
        living.methods.add(new org.objectweb.asm.tree.MethodNode(0, "getArmorSlots", "()Ljava/lang/Iterable;", null, null));
        Function<String, ClassNode> oldHost = name -> name.equals(LegacyRemovedMemberBridge.LIVING) ? living : null;
        assertFalse(LegacyRemovedMemberBridge.lacksMethod(oldHost, LegacyRemovedMemberBridge.LIVING, "getArmorSlots",
                "()Ljava/lang/Iterable;", "1.21.11"));
        RetromodVersion.TARGET_MC_VERSION = "1.21.10";
        assertFalse(LegacyRemovedMemberBridge.lacksMethod(name -> null, LegacyRemovedMemberBridge.LIVING, "getArmorSlots",
                "()Ljava/lang/Iterable;", "1.21.11"), "offline below the first checked host");
        assertFalse(LegacyRemovedMemberBridge.lacksClass(name -> null, LegacyRemovedMemberBridge.RENDER_CALL,
                LegacyRemovedMemberBridge.RENDER_SYSTEM, "1.21.11"));
        RetromodVersion.TARGET_MC_VERSION = "26.1";
        assertTrue(LegacyRemovedMemberBridge.lacksClass(name -> null, LegacyRemovedMemberBridge.RENDER_CALL,
                LegacyRemovedMemberBridge.RENDER_SYSTEM, "1.21.11"));
        assertFalse(LegacyRemovedMemberBridge.lacksMethod(name -> null, LegacyRemovedMemberBridge.MINECRAFT, "renderNames",
                "()Z", LegacyRemovedMemberBridge.FIRST_HUD_HOST), "renderNames stays until 26.2");
        assertTrue(LegacyRemovedMemberBridge.lacksClass(name -> name.equals(LegacyRemovedMemberBridge.RENDER_SYSTEM)
                ? new ClassNode() : null, LegacyRemovedMemberBridge.RENDER_CALL, LegacyRemovedMemberBridge.RENDER_SYSTEM, "99.0"),
                "a readable host decides over the version");
    }

    private static BridgeHarness.Run run(Path dir, String target) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldWorld());
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), newWorld());
        Function<String, ClassNode> reader = name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
            return node;
        };
        Map<String, byte[]> mod = BridgeHarness.transform(target, t -> LegacyRemovedMemberBridge.register(t, reader),
                BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    // 1.21.1's shape of each member the mod calls.
    private static Map<String, String> oldWorld() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/world/item/ItemStack.java", """
                package net.minecraft.world.item;
                public final class ItemStack { public String name() { return ""; } }""");
        s.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                public class Entity {
                    public Iterable<net.minecraft.world.item.ItemStack> getHandSlots() { return null; }
                    public boolean isControlledByLocalInstance() { return false; }
                    public boolean isInWaterOrBubble() { return false; }
                    public static Entity plain() { return null; }
                    public static Entity living() { return null; }
                    public static Entity get() { return null; }
                }""");
        s.put("net/minecraft/world/entity/LivingEntity.java", """
                package net.minecraft.world.entity;
                public class LivingEntity extends Entity {
                    public Iterable<net.minecraft.world.item.ItemStack> getArmorSlots() { return null; }
                    public static LivingEntity get() { return null; }
                }""");
        s.put("net/minecraft/world/entity/OwnableEntity.java", """
                package net.minecraft.world.entity;
                public interface OwnableEntity {
                    java.util.UUID getOwnerUUID();
                    static OwnableEntity get() { return null; }
                }""");
        s.put("net/minecraft/world/phys/Vec3.java", """
                package net.minecraft.world.phys;
                public class Vec3 { public Vec3(double x, double y, double z) {} public static Vec3 up() { return null; } }""");
        s.put("net/minecraft/core/Vec3i.java", """
                package net.minecraft.core;
                public class Vec3i { public Vec3i(int x, int y, int z) {} }""");
        s.put("net/minecraft/world/entity/ai/navigation/PathNavigation.java", """
                package net.minecraft.world.entity.ai.navigation;
                public abstract class PathNavigation {}""");
        s.put("net/minecraft/world/entity/PathfinderMob.java", """
                package net.minecraft.world.entity;
                public class PathfinderMob { public static PathfinderMob get() { return null; } }""");
        s.put("net/minecraft/world/entity/Mob.java", """
                package net.minecraft.world.entity;
                public class Mob { public <T extends Mob> T convertTo(EntityType<T> type, boolean keepEquipment) { return null; } }""");
        s.put("net/minecraft/core/particles/ParticleOptions.java", """
                package net.minecraft.core.particles;
                public interface ParticleOptions {}""");
        s.put("net/minecraft/server/level/ServerPlayer.java", """
                package net.minecraft.server.level;
                public class ServerPlayer {}""");
        s.put("net/minecraft/server/level/ServerLevel.java", """
                package net.minecraft.server.level;
                public class ServerLevel extends net.minecraft.world.level.Level {
                    public static String sent;
                    public <T extends net.minecraft.core.particles.ParticleOptions> boolean sendParticles(ServerPlayer player, T particle,
                            boolean longDistance, double x, double y, double z, int count, double dx, double dy, double dz, double speed) { return false; }
                }""");
        s.put("net/minecraft/world/entity/EntityType.java", """
                package net.minecraft.world.entity;
                public class EntityType<T> { public static EntityType<Mob> named(String name) { return null; } }""");
        s.put("mod/Pigeon.java", """
                package mod;
                public class Pigeon extends net.minecraft.world.entity.Mob {
                    public String turn() { return String.valueOf(convertTo(net.minecraft.world.entity.EntityType.named("pigeon"), true)); }
                }""");
        s.put("net/minecraft/world/entity/ai/util/GoalUtils.java", """
                package net.minecraft.world.entity.ai.util;
                public class GoalUtils { public static boolean mobRestricted(net.minecraft.world.entity.PathfinderMob mob, int radius) { return false; } }""");
        s.put("net/minecraft/world/entity/ai/targeting/TargetingConditions.java", """
                package net.minecraft.world.entity.ai.targeting;
                public class TargetingConditions { public static TargetingConditions get() { return null; } }""");
        s.put("net/minecraft/world/level/EntityGetter.java", """
                package net.minecraft.world.level;
                public interface EntityGetter {
                    default <T extends net.minecraft.world.entity.LivingEntity> T getNearestEntity(java.util.List<? extends T> entities,
                            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions,
                            net.minecraft.world.entity.LivingEntity source, double x, double y, double z) { return null; }
                    default <T extends net.minecraft.world.entity.LivingEntity> T getNearestEntity(Class<? extends T> type,
                            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions,
                            net.minecraft.world.entity.LivingEntity source, double x, double y, double z,
                            net.minecraft.world.phys.AABB area) { return null; }
                }""");
        s.put("net/minecraft/world/phys/AABB.java", """
                package net.minecraft.world.phys;
                public class AABB { public AABB(double a, double b, double c, double d, double e, double f) {} }""");
        s.put("net/minecraft/world/level/Level.java", """
                package net.minecraft.world.level;
                public class Level implements EntityGetter { public static Level get() { return null; } }""");
        s.put("net/minecraft/world/entity/ai/navigation/FlyingPathNavigation.java", """
                package net.minecraft.world.entity.ai.navigation;
                public class FlyingPathNavigation extends PathNavigation {
                    public void setCanPassDoors(boolean canPass) {}
                    public boolean canPassDoors() { return false; }
                    public boolean canOpenDoors() { return false; }
                    public static FlyingPathNavigation get() { return null; }
                }""");
        s.put("net/minecraft/core/BlockPos.java", """
                package net.minecraft.core;
                public class BlockPos extends Vec3i {
                    public BlockPos(int x, int y, int z) { super(x, y, z); }
                    public net.minecraft.world.phys.Vec3 getCenter() { return null; }
                }""");
        s.put("net/minecraft/core/Direction.java", """
                package net.minecraft.core;
                public enum Direction { DOWN, UP;
                    public static Direction getNearest(net.minecraft.world.phys.Vec3 vec) { return null; } }""");
        s.put("net/minecraft/util/FastColor.java", """
                package net.minecraft.util;
                public class FastColor { public static class ABGR32 {
                    public static int color(int a, int b, int g, int r) { return 0; }
                    public static int red(int color) { return 0; } } }""");
        s.put("com/mojang/blaze3d/pipeline/RenderCall.java", """
                package com.mojang.blaze3d.pipeline;
                public interface RenderCall { void execute(); }""");
        s.put("com/mojang/blaze3d/systems/RenderSystem.java", """
                package com.mojang.blaze3d.systems;
                public final class RenderSystem { public static void recordRenderCall(com.mojang.blaze3d.pipeline.RenderCall call) {} }""");
        s.put("com/mojang/blaze3d/platform/Lighting.java", """
                package com.mojang.blaze3d.platform;
                public class Lighting { public static void setupFor3DItems() {} }""");
        s.put("net/minecraft/client/Minecraft.java", """
                package net.minecraft.client;
                public class Minecraft { public static boolean renderNames() { return true; } }""");
        s.put("net/minecraft/core/component/DataComponentType.java", """
                package net.minecraft.core.component;
                public interface DataComponentType<T> { static <T> DataComponentType<T> named(String name) { return null; } }""");
        s.put("net/minecraft/core/component/DataComponentPatch.java", """
                package net.minecraft.core.component;
                public final class DataComponentPatch {
                    public <T> java.util.Optional<? extends T> get(DataComponentType<? extends T> type) { return null; }
                    public static DataComponentPatch get() { return null; }
                }""");
        s.put("mod/Calls.java", """
                package mod;
                import net.minecraft.core.component.*;
                import net.minecraft.world.entity.*;
                import net.minecraft.world.item.ItemStack;
                public final class Calls {
                    public static String armor() {
                        StringBuilder names = new StringBuilder();
                        for (ItemStack stack : LivingEntity.get().getArmorSlots()) names.append(names.length() == 0 ? "" : ",").append(stack.name());
                        return names.toString();
                    }
                    public static String owner() { return OwnableEntity.get().getOwnerUUID().toString(); }
                    public static String hands() {
                        StringBuilder names = new StringBuilder();
                        for (ItemStack stack : Entity.living().getHandSlots()) names.append(names.length() == 0 ? "" : ",").append(stack.name());
                        for (ItemStack stack : Entity.plain().getHandSlots()) names.append(",").append(stack.name());
                        return names.toString();
                    }
                    public static boolean authority() { return Entity.living().isControlledByLocalInstance(); }
                    public static int abgr() { return net.minecraft.util.FastColor.ABGR32.color(0x80, 0x33, 0x22, 0x11); }
                    public static int abgrRed() { return net.minecraft.util.FastColor.ABGR32.red(abgr()); }
                    public static String nearest() { return net.minecraft.core.Direction.getNearest(net.minecraft.world.phys.Vec3.up()).name(); }
                    public static String center() { return new net.minecraft.core.BlockPos(1, 2, 3).getCenter().toString(); }
                    public static String goals() {
                        boolean wet = net.minecraft.world.entity.Entity.get().isInWaterOrBubble();
                        boolean restricted = net.minecraft.world.entity.ai.util.GoalUtils.mobRestricted(
                                net.minecraft.world.entity.PathfinderMob.get(), 3);
                        return String.valueOf(wet && restricted);
                    }
                    public static String nearestEntity() {
                        java.util.List<net.minecraft.world.entity.LivingEntity> all = java.util.List.of(
                                net.minecraft.world.entity.LivingEntity.get(), net.minecraft.world.entity.LivingEntity.get());
                        var found = net.minecraft.world.level.Level.get().getNearestEntity(all,
                                net.minecraft.world.entity.ai.targeting.TargetingConditions.get(), null, 0, 0, 0);
                        return found == null ? "none" : found.toString();
                    }
                    public static String convert() { return new Pigeon().turn(); }
                    public static String particles() {
                        var level = (net.minecraft.server.level.ServerLevel) net.minecraft.world.level.Level.get();
                        boolean sent = level.sendParticles(new net.minecraft.server.level.ServerPlayer(), null, true, 0, 0, 0, 3, 0, 0, 0, 0);
                        return sent ? net.minecraft.server.level.ServerLevel.sent : "not sent";
                    }
                    public static String nearestInArea() {
                        var found = net.minecraft.world.level.Level.get().getNearestEntity(net.minecraft.world.entity.LivingEntity.class,
                                net.minecraft.world.entity.ai.targeting.TargetingConditions.get(), null, 0, 0, 0,
                                new net.minecraft.world.phys.AABB(0, 0, 0, 1, 1, 1));
                        return found == null ? "none" : "found";
                    }
                    public static String doors() {
                        var navigation = net.minecraft.world.entity.ai.navigation.FlyingPathNavigation.get();
                        navigation.setCanPassDoors(true);
                        return navigation.canPassDoors() + "," + navigation.canOpenDoors();
                    }
                    public static String patch() {
                        DataComponentPatch patch = DataComponentPatch.get();
                        return "set:" + patch.get(DataComponentType.named("set")).get()
                                + " removed:" + patch.get(DataComponentType.named("removed")).isEmpty()
                                + " untouched:" + (patch.get(DataComponentType.named("other")) == null);
                    }
                    public static String renderCall() {
                        StringBuilder log = new StringBuilder();
                        com.mojang.blaze3d.systems.RenderSystem.recordRenderCall(() -> log.append("ran"));
                        return "queued:" + log;
                    }
                    public static boolean names() { return net.minecraft.client.Minecraft.renderNames(); }
                    public static String lighting() {
                        com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
                        return "lit";
                    }
                }""");
        return s;
    }

    // 26.3's shape: the members the rebuilt helpers read instead.
    private static Map<String, String> newWorld() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/world/item/ItemStack.java", """
                package net.minecraft.world.item;
                public final class ItemStack {
                    private final String name;
                    public ItemStack(String name) { this.name = name; }
                    public String name() { return name; }
                }""");
        s.put("net/minecraft/world/entity/EquipmentSlot.java", """
                package net.minecraft.world.entity;
                public enum EquipmentSlot { MAINHAND, OFFHAND, FEET, LEGS, CHEST, HEAD, BODY, SADDLE }""");
        s.put("net/minecraft/world/entity/Entity.java", """
                package net.minecraft.world.entity;
                public class Entity {
                    public final boolean isLocalInstanceAuthoritative() { return true; }
                    public boolean isInWater() { return true; }
                    public static Entity plain() { return new Entity(); }
                    public static Entity living() { return new LivingEntity(); }
                    public static Entity get() { return new Entity(); }
                }""");
        s.put("net/minecraft/world/entity/LivingEntity.java", """
                package net.minecraft.world.entity;
                import net.minecraft.world.item.ItemStack;
                public class LivingEntity extends Entity implements OwnableEntity {
                    private static int made;
                    // The first entity made stands far from the origin, every later one near it.
                    private final double distance = made++ == 0 ? 9 : 1;
                    public ItemStack getItemBySlot(EquipmentSlot slot) { return new ItemStack(slot.name().toLowerCase()); }
                    public ItemStack getMainHandItem() { return new ItemStack("main"); }
                    public ItemStack getOffhandItem() { return new ItemStack("off"); }
                    public EntityReference<LivingEntity> getOwnerReference() { return new EntityReference<>(); }
                    public double distanceToSqr(double x, double y, double z) { return distance; }
                    public String toString() { return distance < 2 ? "near" : "far"; }
                    public static LivingEntity get() { return new LivingEntity(); }
                }""");
        s.put("net/minecraft/world/entity/EntityReference.java", """
                package net.minecraft.world.entity;
                public final class EntityReference<T> { public java.util.UUID getUUID() { return new java.util.UUID(1L, 2L); } }""");
        s.put("net/minecraft/world/entity/OwnableEntity.java", """
                package net.minecraft.world.entity;
                public interface OwnableEntity {
                    EntityReference<LivingEntity> getOwnerReference();
                    static OwnableEntity get() { return new LivingEntity(); }
                }""");
        s.put("net/minecraft/world/phys/Vec3.java", """
                package net.minecraft.world.phys;
                public class Vec3 {
                    final double x, y, z;
                    public Vec3(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
                    public static Vec3 up() { return new Vec3(0, 1, 0); }
                    public static Vec3 atCenterOf(net.minecraft.core.Vec3i pos) { return new Vec3(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5); }
                    public String toString() { return x + "," + y + "," + z; }
                }""");
        s.put("net/minecraft/core/Vec3i.java", """
                package net.minecraft.core;
                public class Vec3i { public final int x, y, z; public Vec3i(int x, int y, int z) { this.x = x; this.y = y; this.z = z; } }""");
        s.put("net/minecraft/world/entity/PathfinderMob.java", """
                package net.minecraft.world.entity;
                public class PathfinderMob { public static PathfinderMob get() { return new PathfinderMob(); } }""");
        s.put("net/minecraft/world/entity/ai/util/GoalUtils.java", """
                package net.minecraft.world.entity.ai.util;
                public class GoalUtils { public static boolean mobRestricted(net.minecraft.world.entity.PathfinderMob mob, double radius) { return radius == 3.0; } }""");
        s.put("net/minecraft/world/entity/Mob.java", """
                package net.minecraft.world.entity;
                public class Mob {
                    public String state = "mob";
                    public <T extends Mob> T convertTo(EntityType<T> type, ConversionParams params, ConversionParams.AfterConversion<T> after) {
                        T made = type.create();
                        made.state = type.name() + " kept:" + params.keepEquipment() + " loot:" + params.preserveCanPickUpLoot();
                        after.finalizeConversion(made);
                        return made;
                    }
                    public String toString() { return state; }
                }""");
        s.put("net/minecraft/world/entity/EntityType.java", """
                package net.minecraft.world.entity;
                public record EntityType<T>(String name, java.util.function.Supplier<T> factory) {
                    public static EntityType<Mob> named(String name) { return new EntityType<>(name, Mob::new); }
                    public T create() { return factory.get(); }
                }""");
        s.put("net/minecraft/world/entity/ConversionParams.java", """
                package net.minecraft.world.entity;
                public record ConversionParams(boolean keepEquipment, boolean preserveCanPickUpLoot) {
                    public static ConversionParams single(Mob mob, boolean keepEquipment, boolean preserveCanPickUpLoot) {
                        return new ConversionParams(keepEquipment, preserveCanPickUpLoot);
                    }
                    public interface AfterConversion<T extends Mob> { void finalizeConversion(T mob); }
                }""");
        s.put("net/minecraft/world/entity/ai/targeting/TargetingConditions.java", """
                package net.minecraft.world.entity.ai.targeting;
                public class TargetingConditions {
                    public static TargetingConditions get() { return new TargetingConditions(); }
                    public boolean test(net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.LivingEntity source,
                            net.minecraft.world.entity.LivingEntity target) { return true; }
                }""");
        s.put("net/minecraft/world/level/EntityGetter.java", """
                package net.minecraft.world.level;
                public interface EntityGetter {}""");
        s.put("net/minecraft/world/level/Level.java", """
                package net.minecraft.world.level;
                public class Level implements EntityGetter { public static Level get() { return new net.minecraft.server.level.ServerLevel(); } }""");
        s.put("net/minecraft/core/particles/ParticleOptions.java", """
                package net.minecraft.core.particles;
                public interface ParticleOptions {}""");
        s.put("net/minecraft/server/level/ServerPlayer.java", """
                package net.minecraft.server.level;
                public class ServerPlayer {}""");
        s.put("net/minecraft/server/level/ServerEntityGetter.java", """
                package net.minecraft.server.level;
                import net.minecraft.world.entity.LivingEntity;
                public interface ServerEntityGetter extends net.minecraft.world.level.EntityGetter {
                    default <T extends LivingEntity> T getNearestEntity(java.util.List<? extends T> entities,
                            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions, LivingEntity source,
                            double x, double y, double z) {
                        T nearest = null;
                        double best = Double.MAX_VALUE;
                        for (T entity : entities) {
                            if (!conditions.test((ServerLevel) this, source, entity)) continue;
                            double distance = entity.distanceToSqr(x, y, z);
                            if (distance < best) { best = distance; nearest = entity; }
                        }
                        return nearest;
                    }
                    default <T extends LivingEntity> T getNearestEntity(Class<? extends T> type,
                            net.minecraft.world.entity.ai.targeting.TargetingConditions conditions, LivingEntity source,
                            double x, double y, double z, net.minecraft.world.phys.AABB area) {
                        return area == null ? null : type.cast(LivingEntity.get());
                    }
                }""");
        s.put("net/minecraft/world/phys/AABB.java", """
                package net.minecraft.world.phys;
                public class AABB { public AABB(double a, double b, double c, double d, double e, double f) {} }""");
        s.put("net/minecraft/server/level/ServerLevel.java", """
                package net.minecraft.server.level;
                public class ServerLevel extends net.minecraft.world.level.Level implements ServerEntityGetter {
                    public static String sent = "none";
                    public <T extends net.minecraft.core.particles.ParticleOptions> boolean sendParticles(ServerPlayer player, T particle,
                            boolean overrideLimiter, boolean alwaysShow, double x, double y, double z, int count,
                            double dx, double dy, double dz, double speed) {
                        sent = "limiter:" + overrideLimiter + " always:" + alwaysShow + " count:" + count;
                        return true;
                    }
                }""");
        s.put("net/minecraft/world/level/pathfinder/NodeEvaluator.java", """
                package net.minecraft.world.level.pathfinder;
                public class NodeEvaluator {
                    private boolean canPassDoors;
                    public void setCanPassDoors(boolean canPassDoors) { this.canPassDoors = canPassDoors; }
                    public boolean canPassDoors() { return canPassDoors; }
                    public boolean canOpenDoors() { return false; }
                }""");
        s.put("net/minecraft/world/entity/ai/navigation/PathNavigation.java", """
                package net.minecraft.world.entity.ai.navigation;
                public abstract class PathNavigation {
                    private final net.minecraft.world.level.pathfinder.NodeEvaluator evaluator = new net.minecraft.world.level.pathfinder.NodeEvaluator();
                    public net.minecraft.world.level.pathfinder.NodeEvaluator getNodeEvaluator() { return evaluator; }
                }""");
        s.put("net/minecraft/world/entity/ai/navigation/FlyingPathNavigation.java", """
                package net.minecraft.world.entity.ai.navigation;
                public class FlyingPathNavigation extends PathNavigation {
                    public static FlyingPathNavigation get() { return new FlyingPathNavigation(); }
                }""");
        s.put("net/minecraft/core/BlockPos.java", """
                package net.minecraft.core;
                public class BlockPos extends Vec3i { public BlockPos(int x, int y, int z) { super(x, y, z); } }""");
        s.put("net/minecraft/core/Direction.java", """
                package net.minecraft.core;
                public enum Direction { DOWN, UP;
                    public static Direction getApproximateNearest(net.minecraft.world.phys.Vec3 vec) { return UP; } }""");
        s.put("com/mojang/blaze3d/systems/RenderSystem.java", """
                package com.mojang.blaze3d.systems;
                public final class RenderSystem { public static boolean isOnRenderThread() { return true; } }""");
        s.put("com/mojang/blaze3d/platform/Lighting.java", """
                package com.mojang.blaze3d.platform;
                public class Lighting { public void setupFor(Object entry) {} }""");
        s.put("net/minecraft/client/gui/Hud.java", """
                package net.minecraft.client.gui;
                public class Hud { public boolean isHidden() { return true; } }""");
        s.put("net/minecraft/client/gui/Gui.java", """
                package net.minecraft.client.gui;
                public class Gui { public Hud hud = new Hud(); }""");
        s.put("net/minecraft/client/Minecraft.java", """
                package net.minecraft.client;
                public class Minecraft {
                    private static final Minecraft INSTANCE = new Minecraft();
                    public net.minecraft.client.gui.Gui gui = new net.minecraft.client.gui.Gui();
                    public static Minecraft getInstance() { return INSTANCE; }
                    public void execute(Runnable task) { task.run(); }
                }""");
        s.put("net/minecraft/core/component/DataComponentType.java", """
                package net.minecraft.core.component;
                public interface DataComponentType<T> {
                    static <T> DataComponentType<T> named(String name) { return Types.named(name); }
                }""");
        s.put("net/minecraft/core/component/Types.java", """
                package net.minecraft.core.component;
                final class Types {
                    static final java.util.Map<String, DataComponentType<?>> ALL = new java.util.HashMap<>();
                    @SuppressWarnings("unchecked")
                    static <T> DataComponentType<T> named(String name) { return (DataComponentType<T>) ALL.computeIfAbsent(name, n -> new DataComponentType<Object>() {}); }
                }""");
        s.put("net/minecraft/core/component/DataComponentGetter.java", """
                package net.minecraft.core.component;
                public interface DataComponentGetter { <T> T get(DataComponentType<? extends T> type); }""");
        s.put("net/minecraft/core/component/DataComponentMap.java", """
                package net.minecraft.core.component;
                public interface DataComponentMap extends DataComponentGetter {}""");
        s.put("net/minecraft/core/component/DataComponentPatch.java", """
                package net.minecraft.core.component;
                public final class DataComponentPatch {
                    public record SplitResult(DataComponentMap added, java.util.Set<DataComponentType<?>> removed) {}
                    public SplitResult split() {
                        DataComponentMap added = new DataComponentMap() {
                            @SuppressWarnings("unchecked")
                            public <T> T get(DataComponentType<? extends T> type) { return type == DataComponentType.named("set") ? (T) Integer.valueOf(7) : null; }
                        };
                        return new SplitResult(added, java.util.Set.of(DataComponentType.named("removed")));
                    }
                    public static DataComponentPatch get() { return new DataComponentPatch(); }
                }""");
        return s;
    }
}
