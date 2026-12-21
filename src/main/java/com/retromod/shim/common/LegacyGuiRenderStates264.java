/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

/** Keeps 26.3 GUI render states working on 26.4, which builds and draws them with a GuiPipeline instead of a RenderPipeline. */
final class LegacyGuiRenderStates264 {

    static final String FLAG = "gui-render-state-264";
    static final String STATES = "net/minecraft/client/renderer/state/gui/";
    static final String STATE = STATES + "GuiElementRenderState";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/state/gui/LegacyGuiRenderStates";
    static final String GUI_PIPELINES = Mc26_3To26_4CoreMoves.GUI_PIPELINES;
    static final String PIPELINE_TYPE = "com/mojang/blaze3d/pipeline/RenderPipeline";
    static final String GUI_PIPELINE = "Lnet/minecraft/client/gui/GuiPipeline;";
    static final String OLD_GETTER = "()L" + PIPELINE_TYPE + ";";
    static final String NEW_GETTER = "()" + GUI_PIPELINE;
    // A call compiled against 26.3 names the moved pipeline class; after the move back it names the restored one.
    private static final String[] PIPELINES = {"Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;", "L" + PIPELINE_TYPE + ";"};
    private static final String TEXTURES = "Lnet/minecraft/client/gui/render/TextureSetup;";
    private static final String RECT = "Lnet/minecraft/client/gui/navigation/ScreenRectangle;";
    private static final String POSE = "Lorg/joml/Matrix3x2f;";
    private static final String POSE_VIEW = "Lorg/joml/Matrix3x2fc;";

    /** Each vanilla state constructor that took a RenderPipeline first: owner, helper, and the arguments after the pipeline. */
    private static final String[][] CONSTRUCTORS = {
        {"BlitRenderState", "blit", TEXTURES + POSE + "IIIIFFFFI" + RECT},
        {"BlitRenderState", "blit", TEXTURES + POSE_VIEW + "IIIIFFFFI" + RECT + RECT},
        {"ColoredRectangleRenderState", "coloredRectangle", TEXTURES + POSE_VIEW + "IIIIII" + RECT},
        {"ColoredRectangleRenderState", "coloredRectangle", TEXTURES + POSE_VIEW + "IIIIII" + RECT + RECT},
        {"TiledBlitRenderState", "tiledBlit", TEXTURES + POSE + "IIIIIIFFFFI" + RECT},
        {"TiledBlitRenderState", "tiledBlit", TEXTURES + POSE + "IIIIIIFFFFI" + RECT + RECT},
    };

    /** The vanilla states whose pipeline() a mod reads, and the interface they share. */
    private static final String[] READERS = {
        "GuiElementRenderState", "BlitRenderState", "ColoredRectangleRenderState", "TiledBlitRenderState", "GlyphRenderState",
    };

    private LegacyGuiRenderStates264() {}

    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, HELPER);
        // An old constructor call builds the state from the GuiPipeline that draws the old pipeline.
        for (String[] constructor : CONSTRUCTORS) {
            String owner = STATES + constructor[0];
            String helperDesc = "(L" + PIPELINE_TYPE + ";" + constructor[2] + ")L" + owner + ";";
            for (String pipeline : PIPELINES) {
                t.registerConstructorRedirect(owner, "(" + pipeline + constructor[2] + ")V", HELPER, constructor[1], helperDesc);
            }
        }
        // An old read of a state's pipeline gets the render pipeline behind its GuiPipeline.
        for (String reader : READERS) {
            for (String pipeline : PIPELINES) {
                t.registerMethodRedirect(STATES + reader, "pipeline", "()" + pipeline, HELPER, "pipeline",
                        "(L" + STATE + ";)L" + PIPELINE_TYPE + ";", true);
            }
        }
        // A mod's own state still answers pipeline() with a RenderPipeline, so it gets the GuiPipeline method 26.4 calls.
        t.enablePostProcess(FLAG);
    }

    /** Gives each old GUI render state a GuiPipeline pipeline() made from its own; other bytes come back unchanged. */
    static byte[] apply(byte[] bytes) {
        // Parents named as the class pass names them, so an intermediary parent counts, and parents in a linked library.
        return apply(bytes, RetromodTransformer::readJarOrLibraryClassRemapped);
    }

    static byte[] apply(byte[] bytes, Function<String, byte[]> jarClasses) {
        if (bytes == null || !new String(bytes, StandardCharsets.ISO_8859_1).contains(OLD_GETTER)) return bytes;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        if (StaticFieldIdStamper.isMixin(node) || declares(node, NEW_GETTER) != null) return bytes;
        MethodNode old = declares(node, OLD_GETTER);
        if (old == null || (old.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) return bytes;
        if (!isGuiState(node, jarClasses)) return bytes;
        node.methods.add(bridge(node));
        // The bridge only loads, calls and returns, so the existing frames and sizes stay valid.
        ClassWriter writer = new SafeClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    // GuiPipeline pipeline() { return LegacyGuiPipelines.of(this.pipeline()); }, a default method on an interface.
    private static MethodNode bridge(ClassNode owner) {
        boolean iface = (owner.access & Opcodes.ACC_INTERFACE) != 0;
        MethodNode bridge = new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE, "pipeline", NEW_GETTER,
                null, null);
        bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        bridge.instructions.add(new MethodInsnNode(iface ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL, owner.name, "pipeline",
                OLD_GETTER, iface));
        bridge.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GUI_PIPELINES, "of",
                "(L" + PIPELINE_TYPE + ";)" + GUI_PIPELINE, false));
        bridge.instructions.add(new InsnNode(Opcodes.ARETURN));
        bridge.maxStack = 1;
        bridge.maxLocals = 1;
        return bridge;
    }

    // Whether the class reaches the GUI state interface through its own interfaces, or through supertypes a mod ships.
    private static boolean isGuiState(ClassNode node, Function<String, byte[]> jarClasses) {
        Set<String> seen = new HashSet<>();
        java.util.ArrayDeque<ClassNode> work = new java.util.ArrayDeque<>();
        work.add(node);
        while (!work.isEmpty() && seen.size() < 64) {
            ClassNode current = work.poll();
            if (!seen.add(current.name)) continue;
            if (current.interfaces.contains(STATE)) return true;
            for (String parent : parents(current)) {
                // A Minecraft class never implements the old shape, and an unreadable one proves nothing.
                if (parent.startsWith("net/minecraft/") || parent.startsWith("java/")) continue;
                ClassNode read = read(parent, jarClasses);
                if (read != null) work.add(read);
            }
        }
        return false;
    }

    private static Set<String> parents(ClassNode node) {
        Set<String> parents = new HashSet<>(node.interfaces);
        if (node.superName != null) parents.add(node.superName);
        return parents;
    }

    private static ClassNode read(String name, Function<String, byte[]> jarClasses) {
        byte[] bytes = jarClasses.apply(name);
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static MethodNode declares(ClassNode node, String desc) {
        for (MethodNode method : node.methods) {
            if ("pipeline".equals(method.name) && desc.equals(method.desc)) return method;
        }
        return null;
    }
}
