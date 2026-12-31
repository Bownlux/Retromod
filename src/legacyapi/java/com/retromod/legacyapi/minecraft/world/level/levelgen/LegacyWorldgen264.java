/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.levelgen;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

/** 26.3's noise column and template loading and filling on 26.4's shapes; it links only on 26.4 and newer. */
public final class LegacyWorldgen264 {

    // StructureTemplate's constructor, private on Fabric 26.4, and its private loadFrom and fillFromWorld, which 26.4's static
    // load and createFromWorld fill a new template with.
    private static volatile Constructor<StructureTemplate> newTemplate;
    private static volatile Method loadFrom;
    private static volatile Method privateFillFromWorld;

    private LegacyWorldgen264() {}

    /** {@code new NoiseColumn(minY, states)}: each old state becomes 26.4's air, solid or fluid at its height. */
    public static NoiseColumn noiseColumn(int minY, BlockState[] states) {
        // 26.4 keeps a column as air, solid or fluid by height, which is all a base column answers.
        NoiseColumn column = new NoiseColumn(minY, states.length);
        for (int i = 0; i < states.length; i++) {
            BlockState state = states[i];
            if (state == null || state.isAir()) continue;
            if (state.getBlock() instanceof LiquidBlock) {
                column.setFluid(minY + i, state);
            } else {
                column.setSolid(minY + i);
            }
        }
        return column;
    }

    /** {@code new StructureTemplate()}: an empty template of the mod's own, as 26.3 made. */
    public static StructureTemplate newTemplate() {
        try {
            Constructor<StructureTemplate> constructor = newTemplate;
            if (constructor == null) {
                constructor = StructureTemplate.class.getDeclaredConstructor();
                constructor.setAccessible(true);
                newTemplate = constructor;
            }
            return constructor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 made a structure template, which Retromod could not do on 26.4. "
                    + "Report this with the mod and the log.", e);
        }
    }

    /** {@code manager.getOrCreate(id)}: the stored template, or a new one stored under the id, as 26.3 did. */
    public static StructureTemplate getOrCreate(StructureTemplateManager manager, Identifier id) {
        Optional<StructureTemplate> found = manager.get(id);
        if (found.isPresent()) return found.get();
        StructureTemplate template = newTemplate();
        manager.store(id, template);
        return template;
    }

    /** {@code template.load(blocks, tag)}: fills this template, as 26.3 did, where 26.4 only loads into a new one. */
    public static void load(StructureTemplate template, HolderGetter<Block> blocks, CompoundTag tag) {
        // Every missing id shares 26.4's empty template, so filling it would change them all.
        if (template == StructureTemplate.EMPTY) {
            throw new IllegalStateException("A mod built for 26.3 tried to load a structure into 26.4's shared empty template. "
                    + "Report this with the mod and the log.");
        }
        try {
            Method method = loadFrom;
            if (method == null) {
                method = StructureTemplate.class.getDeclaredMethod("loadFrom", HolderGetter.class, CompoundTag.class);
                method.setAccessible(true);
                loadFrom = method;
            }
            method.invoke(template, blocks, tag);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 loaded a structure template in place, which Retromod could not "
                    + "do on 26.4. Report this with the mod and the log.", e);
        }
    }

    /** {@code template.fillFromWorld(level, origin, size, entities, ignored)}: fills this template, as 26.3 did, where 26.4 only fills a new one. */
    public static void fillFromWorld(StructureTemplate template, Level level, BlockPos origin, Vec3i size, boolean entities,
            List<Block> ignored) {
        // The shared empty template stands for every missing id, so it is never filled.
        if (template == StructureTemplate.EMPTY) {
            throw new IllegalStateException("A mod built for 26.3 tried to fill 26.4's shared empty structure template. "
                    + "Report this with the mod and the log.");
        }
        try {
            Method method = privateFillFromWorld;
            if (method == null) {
                method = StructureTemplate.class.getDeclaredMethod("fillFromWorld", Level.class, BlockPos.class, Vec3i.class,
                        boolean.class, List.class);
                method.setAccessible(true);
                privateFillFromWorld = method;
            }
            method.invoke(template, level, origin, size, entities, ignored);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 filled a structure template from the world, which Retromod "
                    + "could not do on 26.4. Report this with the mod and the log.", e);
        }
    }
}
