/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;
import java.util.function.Function;

/** Minecraft 1.20.1's tesselator flow (getBuilder, begin, end, BufferUploader) on 1.21 to 26.1 hosts, whose tesselator begins builders itself. */
public final class LegacyImmediateBuilderBridge {

    static final String ROOT = RebuiltApiClasses.ROOT + "minecraft/client/renderer/";
    static final String BUILDERS = ROOT + "LegacyImmediateBuilders";
    static final String DRAWS = ROOT + "LegacyImmediateDraws";

    static final String TESSELATOR = "com/mojang/blaze3d/vertex/Tesselator";
    static final String BUILDER = "com/mojang/blaze3d/vertex/BufferBuilder";
    static final String UPLOADER = "com/mojang/blaze3d/vertex/BufferUploader";
    static final String BUFFER_SOURCES = "net/minecraft/client/renderer/MultiBufferSource";
    static final String SOURCE_DESC = "(Lcom/mojang/blaze3d/vertex/BufferBuilder;)Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;";
    static final String MODE = "Lcom/mojang/blaze3d/vertex/VertexFormat$Mode;";
    static final String FORMAT = "Lcom/mojang/blaze3d/vertex/VertexFormat;";
    static final String L_BUILDER = "L" + BUILDER + ";";
    static final String L_TESSELATOR = "L" + TESSELATOR + ";";
    static final String MESH = "Lcom/mojang/blaze3d/vertex/MeshData;";
    /** The finished buffer an old end() returned, before it is renamed to the mesh. */
    static final String OLD_MESH = "Lcom/mojang/blaze3d/vertex/BufferBuilder$RenderedBuffer;";
    // Present on every client and server, so it tells a running game from an offline translation.
    static final String GAME_ANCHOR = "net/minecraft/core/registries/BuiltInRegistries";

    private LegacyImmediateBuilderBridge() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        boolean running = host.apply(GAME_ANCHOR) != null;
        ClassNode tesselator = host.apply(TESSELATOR);
        // 1.21 to 26.1 have a tesselator whose begin makes the builder and no getBuilder(); 26.2 removed the class.
        boolean beginsItself = running ? declares(tesselator, "begin", "(" + MODE + FORMAT + ")" + L_BUILDER)
                && !declares(tesselator, "getBuilder", "()" + L_BUILDER) : targetIn("1.21", "26.2");
        if (!beginsItself) return;
        // BufferUploader still draws a mesh on 1.21.1; 1.21.11 has none, and offline the same version decides.
        boolean draws = running ? host.apply(UPLOADER) != null : !targetAtLeast("1.21.11");
        List<String> roots = draws ? List.of(BUILDERS, DRAWS) : List.of(BUILDERS);
        boolean sources = true;
        if (running) {
            // Cut what this host's builder lacks, such as the line width before 1.21.11.
            RebuiltHostLinks.Pruned pruned = RebuiltHostLinks.prune(roots, host);
            if (!pruned.has(BUILDERS, "getBuilder", "(" + L_TESSELATOR + ")" + L_BUILDER)) return;
            draws &= pruned.has(DRAWS, "end", "(" + L_TESSELATOR + ")V");
            sources = pruned.has(BUILDERS, "immediate", SOURCE_DESC);
            pruned.register(t);
        } else {
            for (String root : roots) RebuiltApiClasses.registerTree(t, root);
        }
        registerBuilderCalls(t);
        // 1.21 builds a buffer source on its own memory, where the old one took a builder.
        if (sources) t.registerMethodRedirect(BUFFER_SOURCES, "immediate", SOURCE_DESC, BUILDERS, "immediate", SOURCE_DESC);
        if (draws) {
            registerDraws(t);
        } else {
            t.registerMethodRedirect(TESSELATOR, "end", "()V", BUILDERS, "endUndrawn", "(" + L_TESSELATOR + ")V", true);
        }
        LegacyDrawGuard.register(t);
    }

    /** The old builder calls, each with the builder or tesselator as the helper's first argument. */
    static void registerBuilderCalls(RetromodTransformer t) {
        // 1.21 renamed the finished buffer to the mesh; first, so each call below also matches the renamed form.
        t.registerClassRedirect(OLD_MESH.substring(1, OLD_MESH.length() - 1), MESH.substring(1, MESH.length() - 1));
        t.registerMethodRedirect(TESSELATOR, "getBuilder", "()" + L_BUILDER, BUILDERS, "getBuilder", "(" + L_TESSELATOR + ")" + L_BUILDER, true);
        t.registerMethodRedirect(BUILDER, "begin", "(" + MODE + FORMAT + ")V", BUILDERS, "begin", "(" + L_BUILDER + MODE + FORMAT + ")V", true);
        t.registerMethodRedirect(BUILDER, "building", "()Z", BUILDERS, "building", "(" + L_BUILDER + ")Z", true);
        // The old end() returned the finished buffer under its old name, which the rename turns into the mesh.
        for (String finished : List.of(OLD_MESH, MESH)) {
            t.registerMethodRedirect(BUILDER, "end", "()" + finished, BUILDERS, "end", "(" + L_BUILDER + ")" + MESH, true);
        }
        t.registerConstructorRedirect(BUILDER, "(I)V", BUILDERS, "newBuilder", "(I)" + L_BUILDER);
    }

    /** BufferUploader skips the empty old buffer that 1.21 hands out as no mesh, and Tesselator.end() draws again. */
    static void registerDraws(RetromodTransformer t) {
        for (String finished : List.of(OLD_MESH, MESH)) {
            t.registerMethodRedirect(UPLOADER, "drawWithShader", "(" + finished + ")V", DRAWS, "drawWithShader", "(" + MESH + ")V");
            t.registerMethodRedirect(UPLOADER, "draw", "(" + finished + ")V", DRAWS, "draw", "(" + MESH + ")V");
        }
        t.registerMethodRedirect(TESSELATOR, "end", "()V", DRAWS, "end", "(" + L_TESSELATOR + ")V", true);
    }

    private static boolean declares(ClassNode owner, String name, String desc) {
        if (owner == null) return false;
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean targetIn(String from, String before) {
        return targetAtLeast(from) && !targetAtLeast(before);
    }

    private static boolean targetAtLeast(String version) {
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, version) >= 0;
    }
}
