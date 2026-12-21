/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Private Minecraft methods mods built for 26.3 reached through access wideners, called in the shape 26.4 gave them; it links only on 26.4 and newer. */
public final class LegacyPrivateCalls264 {

    // A mod's widener names the old shape, so 26.4's private method stays private and is reached reflectively.
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();
    private static volatile Field authorField;

    private LegacyPrivateCalls264() {}

    /** {@code JigsawPlacement.addPieces(...)} with a registry of pools, which 26.4 reads as a holder getter. */
    public static void addPieces(Object randomState, int maxDepth, boolean modifyBoundingBox, Object generator, Object templates,
            Object heightAccessor, Object random, Object pools, Object piece, Object pieces, Object shape, Object aliases, Object liquids) {
        call("net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement", "addPieces", randomState, maxDepth,
                modifyBoundingBox, generator, templates, heightAccessor, random, pools, piece, pieces, shape, aliases, liquids);
    }

    /** {@code PoiTypes.register(registry, key, states, tickets, range)}: 26.4 registers into the point of interest registry itself. */
    public static Object registerPoi(Object registry, Object key, Object states, int maxTickets, int validRange) {
        Object holder = call("net.minecraft.world.entity.ai.village.poi.PoiTypes", "register", key, states, maxTickets, validRange);
        // 26.3 gave the type; 26.4 gives its holder.
        return ((net.minecraft.core.Holder<?>) holder).value();
    }

    /** {@code CreativeModeTabs.generatePresetPaintings(...)}: 26.4 no longer takes the registries, which the painting lookup carries. */
    public static void generatePresetPaintings(Object output, Object registries, Object paintings, Object filter, Object visibility) {
        call("net.minecraft.world.item.CreativeModeTabs", "generatePresetPaintings", output, paintings, filter, visibility);
    }

    /** {@code template.setAuthor(author)}: 26.4 keeps the author but no setter, so the private field is written. */
    public static void setTemplateAuthor(Object template, String author) {
        String owner = "net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate";
        try {
            Field field = authorField;
            if (field == null) {
                field = Class.forName(owner, false, LegacyPrivateCalls264.class.getClassLoader()).getDeclaredField("author");
                field.setAccessible(true);
                authorField = field;
            }
            field.set(template, author);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException(failure(owner, "setAuthor"), e);
        }
    }

    // The one static method of that name taking this many arguments.
    private static Object call(String owner, String name, Object... args) {
        Method method = METHODS.computeIfAbsent(owner + "." + name + "/" + args.length, key -> find(owner, name, args.length));
        try {
            return method.invoke(null, args);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Method find(String owner, String name, int arguments) {
        try {
            Class<?> type = Class.forName(owner, false, LegacyPrivateCalls264.class.getClassLoader());
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == arguments) {
                    method.setAccessible(true);
                    return method;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException(failure(owner, name), e);
        }
        throw new IllegalStateException(failure(owner, name));
    }

    private static String failure(String owner, String name) {
        return "A mod built for 26.3 called " + owner + "." + name + ", and Retromod could not find 26.4's form of it. "
                + "Report this with the mod and the log.";
    }
}
