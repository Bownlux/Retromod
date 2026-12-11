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
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A 26.3 mod's sounds, sound sets, beam colors, lily pad item and freeze tag work on 26.4's shapes. */
class LegacyContentMembers264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("An old sound set gets present sounds, and an old reader gets the sound or the silent event 26.3 had")
    void optionalSounds(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object sound = holder(run, "oink");
        Object set = run.call("mod/Calls", "pigSet", sound);
        assertEquals(Optional.of(sound), set.getClass().getMethod("hurtSound").invoke(set), "the constructor wrapped each sound");
        assertSame(sound, run.call("mod/Calls", "hurtOf", set));
        Object silent = run.call("mod/Calls", "eatOf", run.call("mod/Calls", "emptyPigSet"));
        assertEquals("minecraft:intentionally_empty", silent.toString(), "a sound 26.4 leaves out is the old silent event");
    }

    @Test
    @DisplayName("A consumable built with an old sound holds it as present")
    void consumableSound(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object sound = holder(run, "crunch");
        Object consumable = run.call("mod/Calls", "consumable", sound);
        assertEquals(Optional.of(sound), consumable.getClass().getMethod("sound").invoke(consumable));
        assertEquals("effects", consumable.getClass().getField("effects").get(consumable), "the values after the sound keep their places");
    }

    @Test
    @DisplayName("A beam block's old dye reads back from 26.4's color, and a mod's own beam block answers the color")
    void beamColors(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Class<?> dye = run.loadClass("net.minecraft.world.item.DyeColor");
        Object red = dye.getField("RED").get(null);
        Object vanilla = run.loadClass("net.minecraft.world.level.block.StainedGlassBlock").getConstructor(dye).newInstance(red);
        assertSame(red, run.call("mod/Calls", "dyeOf", vanilla));
        Object own = run.loadClass("mod.MyGlass").getConstructor().newInstance();
        assertEquals(0xFF0000FF, run.call("net/minecraft/world/level/block/Beacon", "beam", own), "the beacon reads the blue dye's color");
    }

    @Test
    @DisplayName("A subclass of a mod's beam block answers with its own dye, and a call on a mod subclass of stained glass reads the dye")
    void beamColorsOfSubclasses(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object red = run.loadClass("mod.RedGlass").getConstructor().newInstance();
        assertEquals(0xFFFF0000, run.call("net/minecraft/world/level/block/Beacon", "beam", red),
                "the subclass's own override, not its parent's, gives the beam color");
        Object tinted = run.loadClass("mod.Tinted").getConstructor().newInstance();
        Object redDye = run.loadClass("net.minecraft.world.item.DyeColor").getField("RED").get(null);
        assertSame(redDye, run.call("mod/Calls", "tintedDye", tinted));
    }

    @Test
    @DisplayName("The lily pad item and the freeze tag take their 26.4 names")
    void renamedItemAndTag(@TempDir Path dir) throws Throwable {
        Built built = build(dir);
        ClassNode pad = new ClassNode();
        new ClassReader(built.mod().get("mod/Pad")).accept(pad, 0);
        assertEquals("net/minecraft/world/item/PlaceOnFluidBlockItem", pad.superName);
        assertNotNull(built.run().call("mod/Calls", "freezeTag"));
    }

    @Test
    @DisplayName("An old tooltip display keeps its hidden flag and splits lines, as 26.4's default does")
    void tooltipDisplay(@TempDir Path dir) throws Throwable {
        assertEquals("TooltipDisplay[splitLines=true, hideTooltip=true, hiddenComponents=null]", run(dir).call("mod/Calls", "tooltip").toString());
    }

    private static Object holder(BridgeHarness.Run run, Object value) throws ReflectiveOperationException {
        return run.loadClass("net.minecraft.core.Holder").getMethod("direct", Object.class).invoke(null, value);
    }

    private record Built(Map<String, byte[]> host, Map<String, byte[]> mod) {
        BridgeHarness.Run run() {
            return new BridgeHarness.Run(host, mod);
        }
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        return build(dir).run();
    }

    private static Built build(Path dir) throws Exception {
        Map<String, byte[]> host = withSequencedSet(BridgeHarness.compile(dir.resolve("new"), host(true)));
        Map<String, byte[]> old = withSequencedSet(BridgeHarness.compile(dir.resolve("old"), oldMod()));
        return new Built(host, BridgeHarness.transform("26.4", LegacyContentMembers264::register, BridgeHarness.only(old, "mod/"), host));
    }

    // The stand-ins compile for Java 17, which has no SequencedSet; they name a placeholder that takes its name afterwards.
    private static Map<String, byte[]> withSequencedSet(Map<String, byte[]> classes) {
        SimpleRemapper remapper = new SimpleRemapper("seq/SequencedSet", "java/util/SequencedSet");
        Map<String, byte[]> renamed = new HashMap<>();
        classes.forEach((name, bytes) -> {
            if (name.equals("seq/SequencedSet")) return;
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(bytes).accept(new ClassRemapper(writer, remapper), 0);
            renamed.put(name, writer.toByteArray());
        });
        return renamed;
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/MyGlass.java", """
                package mod;
                import net.minecraft.world.item.DyeColor;
                import net.minecraft.world.level.block.BeaconBeamBlock;
                public class MyGlass implements BeaconBeamBlock {
                    public DyeColor getColor() { return DyeColor.BLUE; }
                }
                """);
        sources.put("mod/RedGlass.java", """
                package mod;
                public class RedGlass extends MyGlass {
                    @Override public net.minecraft.world.item.DyeColor getColor() { return net.minecraft.world.item.DyeColor.RED; }
                }
                """);
        sources.put("mod/Tinted.java", """
                package mod;
                public class Tinted extends net.minecraft.world.level.block.StainedGlassBlock {
                    public Tinted() { super(net.minecraft.world.item.DyeColor.RED); }
                }
                """);
        sources.put("mod/Pad.java", """
                package mod;
                public class Pad extends net.minecraft.world.item.PlaceOnWaterBlockItem {}
                """);
        sources.put("mod/Calls.java", """
                package mod;
                import java.util.List;
                import net.minecraft.core.Holder;
                import net.minecraft.world.entity.animal.pig.PigSoundVariant;
                import net.minecraft.world.item.component.Consumable;
                import net.minecraft.world.level.block.BeaconBeamBlock;
                public class Calls {
                    public static Object pigSet(Holder sound) { return new PigSoundVariant.PigSoundSet(sound, sound, sound, sound, sound); }
                    public static Object emptyPigSet() { return PigSoundVariant.PigSoundSet.EMPTY_EAT; }
                    public static Object hurtOf(PigSoundVariant.PigSoundSet set) { return set.hurtSound(); }
                    public static Object eatOf(PigSoundVariant.PigSoundSet set) { return set.eatSound(); }
                    public static Object consumable(Holder sound) { return new Consumable(1.5F, null, sound, true, List.of()); }
                    public static Object dyeOf(BeaconBeamBlock block) { return block.getColor(); }
                    public static Object tintedDye(mod.Tinted block) { return block.getColor(); }
                    public static Object freezeTag() { return net.minecraft.tags.EntityTypeTags.FREEZE_IMMUNE_ENTITY_TYPES; }
                    public static Object tooltip() {
                        return new net.minecraft.world.item.component.TooltipDisplay(true, (seq.SequencedSet<Object>) null);
                    }
                }
                """);
        return sources;
    }

    // 26.3 (sounds always present, dye colors, old names) or 26.4 (optional sounds, int beam colors, new names).
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        sources.put("seq/SequencedSet.java", "package seq; public interface SequencedSet<E> {}");
        sources.put("net/minecraft/world/item/component/TooltipDisplay.java", "package net.minecraft.world.item.component; public record TooltipDisplay("
                + (is264 ? "boolean splitLines, " : "") + "boolean hideTooltip, seq.SequencedSet<Object> hiddenComponents) {}");
        String sound = is264 ? "java.util.Optional<Holder>" : "Holder";
        sources.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public interface Holder {
                    static Holder direct(Object value) { return new Direct(value); }
                    Object value();
                    java.util.Optional<Object> unwrapKey();
                    record Direct(Object value) implements Holder {
                        public java.util.Optional<Object> unwrapKey() { return java.util.Optional.empty(); }
                        public String toString() { return String.valueOf(value); }
                    }
                    class Reference implements Holder {
                        public Object value() { return null; }
                        public java.util.Optional<Object> unwrapKey() { return java.util.Optional.empty(); }
                    }
                }
                """);
        sources.put("net/minecraft/resources/ResourceKey.java", "package net.minecraft.resources; public class ResourceKey {}");
        sources.put("net/minecraft/core/Registry.java",
                "package net.minecraft.core; public interface Registry { java.util.Optional<Object> get(net.minecraft.resources.ResourceKey key); }");
        sources.put("net/minecraft/core/registries/BuiltInRegistries.java",
                "package net.minecraft.core.registries; public class BuiltInRegistries { public static net.minecraft.core.Registry SOUND_EVENT; }");
        sources.put("net/minecraft/resources/Identifier.java", """
                package net.minecraft.resources;
                public class Identifier {
                    private final String id;
                    private Identifier(String id) { this.id = id; }
                    public static Identifier withDefaultNamespace(String path) { return new Identifier("minecraft:" + path); }
                    public String toString() { return id; }
                }
                """);
        sources.put("net/minecraft/sounds/SoundEvent.java", """
                package net.minecraft.sounds;
                public class SoundEvent {
                    private final Object id;
                    private SoundEvent(Object id) { this.id = id; }
                    public static SoundEvent createVariableRangeEvent(net.minecraft.resources.Identifier id) { return new SoundEvent(id); }
                    public String toString() { return id.toString(); }
                }
                """);
        sources.put("net/minecraft/world/entity/animal/pig/PigSoundVariant.java", """
                package net.minecraft.world.entity.animal.pig;
                import net.minecraft.core.Holder;
                public class PigSoundVariant {
                    public record PigSoundSet(%1$s ambientSound, %1$s hurtSound, %1$s deathSound, %1$s stepSound, %1$s eatSound) {
                        public static final PigSoundSet EMPTY_EAT = %2$s;
                    }
                }
                """.formatted(sound, is264 ? "new PigSoundSet(java.util.Optional.empty(), java.util.Optional.empty(), "
                + "java.util.Optional.empty(), java.util.Optional.empty(), java.util.Optional.empty())" : "null"));
        sources.put("net/minecraft/world/item/ItemUseAnimation.java", "package net.minecraft.world.item; public enum ItemUseAnimation { EAT }");
        sources.put("net/minecraft/world/item/component/Consumable.java", """
                package net.minecraft.world.item.component;
                import net.minecraft.core.Holder;
                public class Consumable {
                    private final %s sound;
                    public final Object effects;
                    public Consumable(float seconds, net.minecraft.world.item.ItemUseAnimation animation, %s sound, boolean particles, java.util.List<?> effects) {
                        this.sound = sound;
                        this.effects = effects.isEmpty() ? "effects" : effects;
                    }
                    public %s sound() { return sound; }
                }
                """.formatted(sound, sound, sound));
        sources.put("net/minecraft/world/item/DyeColor.java", "package net.minecraft.world.item; public enum DyeColor { WHITE, RED, BLUE }");
        sources.put("net/minecraft/world/level/block/ColorCollection.java", """
                package net.minecraft.world.level.block;
                public final class ColorCollection<T> {
                    private final T[] values;
                    @SafeVarargs public ColorCollection(T... values) { this.values = values; }
                    public T pick(net.minecraft.world.item.DyeColor color) { return values[color.ordinal()]; }
                }
                """);
        sources.put("net/minecraft/util/CommonColors.java", """
                package net.minecraft.util;
                public class CommonColors {
                    public static final net.minecraft.world.level.block.ColorCollection<Integer> TEXTURE_TINT_COLORS =
                            new net.minecraft.world.level.block.ColorCollection<>(0xFFFFFFFF, 0xFFFF0000, 0xFF0000FF);
                }
                """);
        String color = is264 ? "int" : "net.minecraft.world.item.DyeColor";
        sources.put("net/minecraft/world/level/block/BeaconBeamBlock.java",
                "package net.minecraft.world.level.block; public interface BeaconBeamBlock { %s getColor(); }".formatted(color));
        sources.put("net/minecraft/world/level/block/StainedGlassBlock.java", """
                package net.minecraft.world.level.block;
                import net.minecraft.world.item.DyeColor;
                public class StainedGlassBlock implements BeaconBeamBlock {
                    private final DyeColor color;
                    public StainedGlassBlock(DyeColor color) { this.color = color; }
                    public %s getColor() { return %s; }
                }
                """.formatted(color, is264 ? "net.minecraft.util.CommonColors.TEXTURE_TINT_COLORS.pick(color)" : "color"));
        sources.put("net/minecraft/world/level/block/Beacon.java", """
                package net.minecraft.world.level.block;
                public class Beacon { public static Object beam(BeaconBeamBlock block) { return block.getColor(); } }
                """);
        sources.put("net/minecraft/world/item/" + (is264 ? "PlaceOnFluidBlockItem" : "PlaceOnWaterBlockItem") + ".java",
                "package net.minecraft.world.item; public class %s {}".formatted(is264 ? "PlaceOnFluidBlockItem" : "PlaceOnWaterBlockItem"));
        sources.put("net/minecraft/tags/EntityTypeTags.java", "package net.minecraft.tags; public class EntityTypeTags { public static final Object %s = \"freeze\"; }"
                .formatted(is264 ? "IMMUNE_TO_FREEZING" : "FREEZE_IMMUNE_ENTITY_TYPES"));
        // The texture tint is the only DyeColor table the beam color helper needs.
        sources.put("net/minecraft/world/item/component/FireworkExplosion.java",
                "package net.minecraft.world.item.component; public class FireworkExplosion { public static int defaultFireworkTint(net.minecraft.world.item.DyeColor c) { return 0; } }");
        return sources;
    }
}
