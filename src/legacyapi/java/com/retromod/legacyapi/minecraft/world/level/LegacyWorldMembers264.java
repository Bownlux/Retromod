/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundTypes264;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.advancements.predicates.StatePropertiesPredicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.entity.TransientEntitySectionManager;

/** Level, worldgen, block, item and entity members 26.4 removed, answered from what it keeps; it links only on 26.4 and newer. */
public final class LegacyWorldMembers264 {

    // Members 26.4 made private, found once.
    private static volatile Field soundSetField;
    private static volatile Method finalizeMethod;
    private static volatile Map<String, TreeGrower> growersByName;
    private static volatile Codec<TreeGrower> growerCodec;

    private LegacyWorldMembers264() {}

    /** {@code level.gatherChunkSourceStats()}: 26.4 keeps it on server levels; a client level reports as 26.3 did. */
    public static String gatherChunkSourceStats(Object level) {
        if (level instanceof ServerLevel server) return server.gatherChunkSourceStats();
        String client = ClientStats.of(level);
        return client != null ? client : "";
    }

    /** {@code manager.gatherStats()}: entities, sections and ticking chunks, joined as 26.3 joined them. */
    public static String gatherStats(TransientEntitySectionManager<?> manager) {
        return manager.count() + "," + manager.sectionCount() + "," + manager.tickingCount();
    }

    // The client level, in a class of its own: a dedicated server has no client classes.
    private static final class ClientStats {
        static String of(Object level) {
            try {
                if (!(level instanceof ClientLevel client)) return null;
                return "Chunks[C] W: " + client.getChunkSource().gatherStats() + " E: " + gatherStats(client.getEntityStorage());
            } catch (LinkageError dedicatedServer) {
                return null;
            }
        }
    }

    /** {@code source.addDebugInfo(lines, pos, sampler)}: 26.4 reports each value by name, written here as 26.3's lines. */
    public static void addDebugInfo(BiomeSource source, List<String> lines, BlockPos pos, Climate.Sampler sampler) {
        source.addDebugInfo((name, value) -> lines.add(name + ": " + value), pos, sampler);
    }

    /** A read of {@code attribute.fullResolutionBiomes}: 26.4 reads every biome per block, so each attribute is full resolution. */
    public static boolean fullResolutionBiomes(Object attribute) {
        return true;
    }

    /** A write of {@code attribute.fullResolutionBiomes}: a lookup tuning 26.4 has no setting for, so nothing changes. */
    public static void setFullResolutionBiomes(Object attribute, boolean value) {
    }

    /** {@code SharedConstants.DEBUG_AQUIFERS}: 26.4 has no aquifer debug switch, which 26.3 kept off. */
    public static boolean debugAquifers() {
        return false;
    }

    /** {@code blocks.resolveBlockedDamage(source, damage, angle)}: 26.4 answers no block as empty, which 26.3 answered as zero. */
    public static float resolveBlockedDamage(BlocksAttacks blocks, DamageSource source, float damage, double angle) {
        return blocks.resolveBlockedDamage(source, damage, angle).orElse(0.0F);
    }

    /** {@code builder.build()}: 26.3 wrapped every built predicate in an Optional. */
    public static Optional<StatePropertiesPredicate> buildStateProperties(StatePropertiesPredicate.Builder builder) {
        return Optional.of(builder.build());
    }

    /** {@code BuiltInRegistries.LOADERS}: each built-in registry's id, in registration order, with a supplier of that registry. */
    @SuppressWarnings("unchecked")
    public static Map<Identifier, Supplier<?>> registryLoaders() {
        Map<Identifier, Supplier<?>> loaders = new LinkedHashMap<>();
        // The registry itself iterates in registration order. Its keySet is a hash set, which put blocks before fluids
        // for mods that register per registry in this order (GlitchCore, so Biomes O' Plenty built blocks on null fluids).
        net.minecraft.core.Registry<net.minecraft.core.Registry<?>> all =
                (net.minecraft.core.Registry<net.minecraft.core.Registry<?>>) (Object) BuiltInRegistries.REGISTRY;
        for (net.minecraft.core.Registry<?> registry : all) {
            loaders.put(all.getKey(registry), () -> registry);
        }
        return loaders;
    }

    /** A read of {@code properties.soundType}: the old sound type for the sound set 26.4 keeps there. */
    @SuppressWarnings("unchecked")
    public static LegacySoundType soundType(BlockBehaviour.Properties properties) {
        try {
            Field field = soundSetField;
            if (field == null) {
                field = BlockBehaviour.Properties.class.getDeclaredField("blockSoundSet");
                field.setAccessible(true);
                soundSetField = field;
            }
            return LegacySoundTypes264.fromSounds((Optional) field.get(properties));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 read a block's sound type from its properties, "
                    + "and Retromod could not read 26.4's sound set there. Report this with the mod and the log.", e);
        }
    }

    /** {@code properties.finalizeInitializer(name, model)}: 26.4's initializer, then the name and model the old call gave. */
    @SuppressWarnings("unchecked")
    public static DataComponentInitializers.Initializer<Item> finalizeInitializer(Item.Properties properties, Component name, Identifier model) {
        DataComponentInitializers.Initializer<Item> base;
        try {
            Method method = finalizeMethod;
            if (method == null) {
                method = Item.Properties.class.getDeclaredMethod("finalizeInitializer");
                method.setAccessible(true);
                finalizeMethod = method;
            }
            base = (DataComponentInitializers.Initializer<Item>) method.invoke(properties);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 finished an item's components itself, and Retromod "
                    + "could not reach 26.4's form of that step. Report this with the mod and the log.", e);
        }
        // 26.4 names the item and its model from its key; the old call named them itself, so those win.
        return base.andThen((components, registries, key) -> components.set(DataComponents.ITEM_NAME, name).set(DataComponents.ITEM_MODEL, model));
    }

    /** A read of another look control's {@code lookAtCooldown}, which 26.4 keeps on its standard control as a protected field. */
    public static int lookAtCooldown(Object control) {
        Object value = lookField(control, "lookAtCooldown");
        return value instanceof Integer cooldown ? cooldown : 0;
    }

    /** A read of another look control's {@code xMaxRotAngle}. */
    public static float xMaxRotAngle(Object control) {
        Object value = lookField(control, "xMaxRotAngle");
        return value instanceof Float angle ? angle : 0.0F;
    }

    /** A read of another look control's {@code yMaxRotSpeed}. */
    public static float yMaxRotSpeed(Object control) {
        Object value = lookField(control, "yMaxRotSpeed");
        return value instanceof Float speed ? speed : 0.0F;
    }

    // A protected field read from a class that is not the control's own, so it goes through reflection; a control
    // that is not a standard one has none of these and reads as zero.
    private static Object lookField(Object control, String name) {
        for (Class<?> type = control == null ? null : control.getClass(); type != null; type = type.getSuperclass()) {
            if (!type.getName().equals("net.minecraft.world.entity.ai.control.StandardLookControl")) continue;
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(control);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }
        return null;
    }

    /** {@code TreeGrower.CODEC}: 26.4's growers have no names, so each vanilla grower is known by its field's name, as 26.3 named it. */
    public static Codec<TreeGrower> treeGrowerCodec() {
        Codec<TreeGrower> codec = growerCodec;
        if (codec == null) {
            codec = Codec.STRING.flatXmap(LegacyWorldMembers264::growerNamed, LegacyWorldMembers264::nameOf);
            growerCodec = codec;
        }
        return codec;
    }

    private static DataResult<TreeGrower> growerNamed(String name) {
        TreeGrower grower = growers().get(name);
        return grower != null ? DataResult.success(grower) : DataResult.error(() -> "Unknown tree grower: " + name);
    }

    private static DataResult<String> nameOf(TreeGrower grower) {
        for (Map.Entry<String, TreeGrower> entry : growers().entrySet()) {
            if (entry.getValue() == grower) return DataResult.success(entry.getKey());
        }
        return DataResult.error(() -> "A mod's own tree grower has no name on 26.4: " + grower);
    }

    // The public TreeGrower constants, by their lower-case field names (OAK is oak, DARK_OAK is dark_oak).
    private static Map<String, TreeGrower> growers() {
        Map<String, TreeGrower> growers = growersByName;
        if (growers != null) return growers;
        growers = new LinkedHashMap<>();
        for (Field field : TreeGrower.class.getFields()) {
            int modifiers = field.getModifiers();
            if (!Modifier.isStatic(modifiers) || field.getType() != TreeGrower.class) continue;
            try {
                growers.put(field.getName().toLowerCase(Locale.ROOT), (TreeGrower) field.get(null));
            } catch (IllegalAccessException ignored) {
                // A public static field is always readable.
            }
        }
        growersByName = growers;
        return growers;
    }
}
