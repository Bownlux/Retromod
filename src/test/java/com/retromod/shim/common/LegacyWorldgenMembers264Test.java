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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 mod's falling reads, noise columns, template loads and tree growers work on 26.4's shapes. */
class LegacyWorldgenMembers264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("A fluid state's FALLING value says whether it falls, and a mod block keeps its own value for the property")
    void falling(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals(Boolean.TRUE, run.call("mod/Calls", "fluidFalls", true));
        assertEquals(Boolean.FALSE, run.call("mod/Calls", "fluidFalls", false));
        assertEquals(Boolean.TRUE, run.call("mod/Calls", "ownBlockFalls"), "the block declared the stand-in property itself");
        assertEquals("falling", run.call("mod/Calls", "propertyName"));
    }

    @Test
    @DisplayName("A noise column of states keeps air empty, liquids as fluid and everything else as solid, by height")
    void noiseColumn(@TempDir Path dir) throws Throwable {
        assertEquals("from -64: solid -64, fluid -63 water", run(dir).call("mod/Calls", "column").toString());
    }

    @Test
    @DisplayName("An old in-place template load fills the template the mod made through 26.4's private constructor, and a tree grower drops its name")
    void templatesAndTrees(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("loaded {size}", run.call("mod/Calls", "template"));
        assertEquals("grower of oak_key", run.call("mod/Calls", "grower").toString());
    }

    @Test
    @DisplayName("getOrCreate stores a new template for a missing id, as 26.3 did, and the shared empty template stays empty")
    void getOrCreateStoresANewTemplate(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object manager = run.loadClass("net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager")
                .getConstructor().newInstance();
        assertEquals("loaded {house}", run.call("mod/Calls", "createAndLoad", manager, "house"));
        assertEquals("loaded {house}", run.call("mod/Calls", "stored", manager, "house"), "a later get finds the template the mod filled");
        Class<?> template = run.loadClass("net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate");
        Object empty = template.getField("EMPTY").get(null);
        assertEquals("empty", template.getField("loaded").get(empty));
    }

    @Test
    @DisplayName("An in-place load into 26.4's shared empty template is refused with a message that names the cause")
    void loadRefusesTheSharedEmptyTemplate(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Class<?> template = run.loadClass("net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate");
        Object empty = template.getField("EMPTY").get(null);
        Object tag = run.loadClass("net.minecraft.nbt.CompoundTag").getConstructor(String.class).newInstance("{x}");
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> run.call(LegacyWorldgenMembers264.WORLDGEN, "load", empty, null, tag));
        assertTrue(error.getMessage().contains("shared empty template"), error.getMessage());
        assertEquals("empty", template.getField("loaded").get(empty));
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", t -> {
            LegacyWorldgenMembers264.register(t);
            t.enablePostProcess(LegacyOverrides264Adapter.FLAG);
        }, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/Calls.java", """
                package mod;
                import net.minecraft.world.level.block.state.BlockState;
                import net.minecraft.world.level.block.state.properties.BlockStateProperties;
                import net.minecraft.world.level.material.FlowingFluid;
                import net.minecraft.world.level.material.FluidState;
                public class Calls {
                    public static boolean fluidFalls(boolean falls) { return new FluidState(falls).getValue(FlowingFluid.FALLING); }
                    public static boolean ownBlockFalls() {
                        BlockState state = new BlockState(BlockStateProperties.FALLING, true);
                        return state.getValue(BlockStateProperties.FALLING);
                    }
                    public static String propertyName() { return FlowingFluid.FALLING.getName(); }
                    public static Object column() {
                        BlockState air = new BlockState("air"), stone = new BlockState("stone"), water = new BlockState("water");
                        return new net.minecraft.world.level.NoiseColumn(-64, new BlockState[] {stone, water, air});
                    }
                    public static String template() {
                        net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template =
                                new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate();
                        template.load(null, new net.minecraft.nbt.CompoundTag("{size}"));
                        return template.loaded;
                    }
                    public static String createAndLoad(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager manager, String id) {
                        net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate template =
                                manager.getOrCreate(new net.minecraft.resources.Identifier(id));
                        template.load(null, new net.minecraft.nbt.CompoundTag("{" + id + "}"));
                        return template.loaded;
                    }
                    public static String stored(net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager manager, String id) {
                        return manager.get(new net.minecraft.resources.Identifier(id)).orElseThrow().loaded;
                    }
                    public static Object grower() {
                        return new net.minecraft.world.level.block.grower.TreeGrower("oak", null, null, null,
                                new net.minecraft.resources.ResourceKey("oak_key"));
                    }
                }
                """);
        return sources;
    }

    // 26.3 (the old shapes) or 26.4 (the new ones), with the real descriptors the redirects name.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/world/level/block/state/properties/Property.java", """
                package net.minecraft.world.level.block.state.properties;
                public abstract class Property<T extends Comparable<T>> {
                    private final String name;
                    protected Property(String name) { this.name = name; }
                    public String getName() { return name; }
                }
                """);
        sources.put("net/minecraft/world/level/block/state/properties/BooleanProperty.java", """
                package net.minecraft.world.level.block.state.properties;
                public final class BooleanProperty extends Property<Boolean> {
                    private BooleanProperty(String name) { super(name); }
                    public static BooleanProperty create(String name) { return new BooleanProperty(name); }
                }
                """);
        // The falling helper's level change names it, so the verifier loads it with the helper.
        sources.put("net/minecraft/world/level/block/state/properties/IntegerProperty.java", """
                package net.minecraft.world.level.block.state.properties;
                public final class IntegerProperty extends Property<Integer> {
                    private IntegerProperty(String name) { super(name); }
                }
                """);
        String falling = is264 ? "" : "public static final BooleanProperty FALLING = BooleanProperty.create(\"falling\");";
        sources.put("net/minecraft/world/level/block/state/properties/BlockStateProperties.java",
                "package net.minecraft.world.level.block.state.properties; public class BlockStateProperties { %s }".formatted(falling));
        sources.put("net/minecraft/world/level/material/FlowingFluid.java", """
                package net.minecraft.world.level.material;
                public class FlowingFluid { %s }
                """.formatted(is264 ? "" : "public static final net.minecraft.world.level.block.state.properties.BooleanProperty FALLING = "
                + "net.minecraft.world.level.block.state.properties.BlockStateProperties.FALLING;"));
        sources.put("net/minecraft/world/level/material/FluidState.java", """
                package net.minecraft.world.level.material;
                public final class FluidState {
                    private final boolean falls;
                    public FluidState(boolean falls) { this.falls = falls; }
                    public <T extends Comparable<T>> T getValue(net.minecraft.world.level.block.state.properties.Property<T> property) {
                        throw new IllegalArgumentException("no " + property.getName());
                    }
                    public boolean isFalling() { return falls; }
                }
                """);
        sources.put("net/minecraft/world/level/block/Block.java", "package net.minecraft.world.level.block; public class Block {}");
        sources.put("net/minecraft/world/level/block/LiquidBlock.java", "package net.minecraft.world.level.block; public class LiquidBlock extends Block {}");
        sources.put("net/minecraft/world/level/block/state/BlockState.java", """
                package net.minecraft.world.level.block.state;
                import net.minecraft.world.level.block.state.properties.Property;
                public class BlockState {
                    private final String name; private final Property<?> property; private final Comparable<?> value;
                    public BlockState(String name) { this(name, null, null); }
                    public BlockState(Property<?> property, Comparable<?> value) { this("own", property, value); }
                    private BlockState(String name, Property<?> property, Comparable<?> value) { this.name = name; this.property = property; this.value = value; }
                    public boolean isAir() { return name.equals("air"); }
                    public net.minecraft.world.level.block.Block getBlock() {
                        return name.equals("water") ? new net.minecraft.world.level.block.LiquidBlock() : new net.minecraft.world.level.block.Block();
                    }
                    public boolean hasProperty(Property<?> property) { return this.property == property; }
                    @SuppressWarnings("unchecked")
                    public <T extends Comparable<T>> T getValue(Property<T> property) { return (T) value; }
                    public String toString() { return name; }
                }
                """);
        sources.put((is264 ? "net/minecraft/world/level/levelgen/" : "net/minecraft/world/level/") + "NoiseColumn.java", is264 ? """
                package net.minecraft.world.level.levelgen;
                public class NoiseColumn {
                    private final StringBuilder log;
                    public NoiseColumn(int minY, int size) { this.log = new StringBuilder("from " + minY + ":"); }
                    public void setSolid(int y) { log.append(" solid ").append(y).append(','); }
                    public void setFluid(int y, net.minecraft.world.level.block.state.BlockState state) { log.append(" fluid ").append(y).append(' ').append(state); }
                    public String toString() { return log.toString(); }
                }
                """ : """
                package net.minecraft.world.level;
                public class NoiseColumn { public NoiseColumn(int minY, net.minecraft.world.level.block.state.BlockState[] column) {} }
                """);
        sources.put("net/minecraft/core/HolderGetter.java", "package net.minecraft.core; public interface HolderGetter<T> {}");
        sources.put("net/minecraft/nbt/CompoundTag.java",
                "package net.minecraft.nbt; public class CompoundTag { public final String text; public CompoundTag(String text) { this.text = text; } }");
        // Fabric 26.4 keeps the constructor private and answers a missing id with one shared empty template.
        sources.put("net/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate.java", """
                package net.minecraft.world.level.levelgen.structure.templatesystem;
                import net.minecraft.core.HolderGetter;
                import net.minecraft.nbt.CompoundTag;
                public class StructureTemplate {
                    public String loaded = "empty";
                    %s
                }
                """.formatted(is264 ? "public static final StructureTemplate EMPTY = new StructureTemplate(); private StructureTemplate() {}"
                + " private void loadFrom(HolderGetter<?> blocks, CompoundTag tag) { loaded = \"loaded \" + tag.text; }"
                + " public static StructureTemplate load(HolderGetter<?> blocks, CompoundTag tag) { StructureTemplate t = new StructureTemplate(); t.loadFrom(blocks, tag); return t; }"
                : "public void load(HolderGetter<?> blocks, CompoundTag tag) {}"));
        sources.put("net/minecraft/resources/Identifier.java", "package net.minecraft.resources; public record Identifier(String path) {}");
        sources.put("net/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager.java", """
                package net.minecraft.world.level.levelgen.structure.templatesystem;
                import java.util.Optional;
                import net.minecraft.resources.Identifier;
                public class StructureTemplateManager {
                    private final java.util.Map<Identifier, StructureTemplate> stored = new java.util.HashMap<>();
                    public Optional<StructureTemplate> get(Identifier id) { return Optional.ofNullable(stored.get(id)); }
                    %s
                }
                """.formatted(is264 ? "public StructureTemplate getOrEmpty(Identifier id) { return get(id).orElse(StructureTemplate.EMPTY); }"
                + " public void store(Identifier id, StructureTemplate template) { stored.put(id, template); }"
                : "public StructureTemplate getOrCreate(Identifier id) { return stored.computeIfAbsent(id, k -> new StructureTemplate()); }"));
        sources.put("net/minecraft/util/random/WeightedList.java", "package net.minecraft.util.random; public class WeightedList<T> {}");
        sources.put("net/minecraft/resources/ResourceKey.java",
                "package net.minecraft.resources; public class ResourceKey { private final String id; public ResourceKey(String id) { this.id = id; } public String toString() { return id; } }");
        sources.put("net/minecraft/world/level/block/grower/TreeGrower.java", """
                package net.minecraft.world.level.block.grower;
                import net.minecraft.util.random.WeightedList;
                public final class TreeGrower {
                    private final Object key;
                    public TreeGrower(%sWeightedList<?> a, WeightedList<?> b, WeightedList<?> c, net.minecraft.resources.ResourceKey key) { this.key = key; }
                    public String toString() { return "grower of " + key; }
                }
                """.formatted(is264 ? "" : "String name, "));
        return sources;
    }
}
