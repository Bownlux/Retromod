/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old mods' and Retromod's own low-level client rendering calls, written against 26.3, reach what 26.4 put in their place. */
class RenderLowLevel264Test {

    private static final String GL = LegacyGlStateManager264.GL;
    private static final String GL_HELPER = LegacyGlStateManager264.HELPER;
    private static final String TEXTURES = LegacyTextureCalls264.TEXTURES;
    private static final String TEXTURE = "net/minecraft/client/renderer/texture/";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String FLUID_RENDERER = RebuiltApiClasses.ROOT + "fabric/client/render/fluid/LegacyFluidRenderer";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(null);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void oldStaticGlCallsReachTheRebuiltClassAndA26_4InstanceCallKeepsItsSwitch() {
        RetromodTransformer t = freshTransformer();
        Mc26_3To26_4CoreMoves.register(t);
        ClassNode mod = read(t.transformClass(glMod(), "probe/GlMod"));

        assertTrue(calls(method(mod, "viewport"), GL_HELPER, "_viewport", "(IIII)V", Opcodes.INVOKESTATIC),
                "26.4 removed the static viewport wrapper, so the rebuilt one makes the same GL call");
        assertTrue(calls(method(mod, "bindStatic"), GL_HELPER, "_bindTexture", "(I)V", Opcodes.INVOKESTATIC),
                "an old static bind goes through the device's state manager");
        assertTrue(calls(method(mod, "bindOnInstance"), GL, "_bindTexture", "(I)V", Opcodes.INVOKEVIRTUAL),
                "a mod built for 26.4 calls the instance switch, which must stay");
        assertNotNull(t.getSyntheticClasses().get(GL_HELPER), "the rebuilt class ships with the mod that calls it");
        assertVerifies(t.getSyntheticClasses().get(GL_HELPER));
    }

    @Test
    void aHostThatStillHasTheStaticGlCallsKeepsThem() {
        RetromodTransformer t = freshTransformer();
        ClassNode gl = new ClassNode();
        gl.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "_viewport", "(IIII)V", null, null));
        gl.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "_bindTexture", "(I)V", null, null));
        LegacyGlStateManager264.register(t, name -> name.equals(GL) ? gl : null);
        ClassNode mod = read(t.transformClass(glMod(), "probe/GlMod"));

        assertTrue(calls(method(mod, "viewport"), GL, "_viewport", "(IIII)V", Opcodes.INVOKESTATIC), "a 26.3 host keeps its wrapper");
        assertTrue(calls(method(mod, "bindStatic"), GL, "_bindTexture", "(I)V", Opcodes.INVOKESTATIC), "and its static switch");
    }

    @Test
    void retromodsOwnBlendSwitchReachesTheStateManagerOn26_4() {
        RetromodTransformer t = freshTransformer();
        String blend = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyBlendCalls";
        RebuiltApiClasses.registerTree(t, blend);
        Mc26_3To26_4CoreMoves.register(t);
        ClassNode host = read(t.getSyntheticClassesForHost().get(blend));

        assertTrue(calls(method(host, "enableBlend"), GL_HELPER, "_enableBlend", "(I)V", Opcodes.INVOKESTATIC),
                "26.4 made _enableBlend(int) an instance method, so a static call would stop with IncompatibleClassChangeError");
        assertFalse(calls(method(host, "disableBlend"), GL, "_disableBlend", "(I)V", Opcodes.INVOKESTATIC));
    }

    @Test
    void oldRendererRegistrationsGoToThe26_4ClientRegistries() {
        RetromodTransformer t = freshTransformer();
        Mc26_3To26_4CoreMoves.register(t);
        ClassNode mod = read(t.transformClass(rendererMod(), "probe/RendererMod"));
        String helper = LegacyRendererRegistrations264.HELPER;

        assertTrue(calls(method(mod, "blockEntity"), helper, "registerBlockEntity", LegacyRendererRegistrations264.REGISTER_BLOCK_ENTITY,
                Opcodes.INVOKESTATIC), "26.4's register takes the client registry and is private");
        assertTrue(calls(method(mod, "entity"), helper, "registerEntity", LegacyRendererRegistrations264.REGISTER_ENTITY,
                Opcodes.INVOKESTATIC));
        assertTrue(calls(method(mod, "providers"), helper, "blockEntityProviders", "()Ljava/util/Map;", Opcodes.INVOKESTATIC),
                "the providers map is read through a live view of the registry");
        byte[] rebuilt = t.getSyntheticClasses().get(helper);
        assertTrue(reads(read(rebuilt), "net/minecraft/client/core/registries/BuiltInClientRegistries", "BLOCK_ENTITY_RENDERER"));
        assertVerifies(rebuilt);
    }

    @Test
    void oldTextureCallsAndInterfacesReachTheRebuiltTextures() {
        RetromodTransformer t = freshTransformer();
        Mc26_3To26_4CoreMoves.register(t);
        ClassNode mod = read(t.transformClass(textureMod(), "probe/TextureMod"));

        assertTrue(mod.interfaces.contains(LegacyTextureCalls264.TICKABLE), "26.4 removed TickableTexture, so the rebuilt one stands in");
        String legacy = "L" + RebuiltApiClasses.ROOT + "minecraft/client/renderer/texture/LegacyAbstractTexture;";
        assertTrue(calls(method(mod, "lookup"), TEXTURES, "getTexture", "(L" + TEXTURE + "TextureManager;" + ID + legacy + ")" + legacy,
                Opcodes.INVOKESTATIC), "the lookup with a fallback is gone from 26.4's texture manager");
        assertTrue(calls(method(mod, "atlas"), TEXTURES, "newAtlas", "(" + ID + ")L" + TEXTURE + "TextureAtlas;", Opcodes.INVOKESTATIC),
                "26.4's atlas takes the texture manager first");
    }

    @Test
    void theRebuiltFluidRendererPutsQuadsOn26_4() {
        RetromodTransformer t = freshTransformer();
        RebuiltApiClasses.registerTree(t, FLUID_RENDERER);
        Mc26_3To26_4CoreMoves.register(t);
        Map<String, byte[]> host = t.getSyntheticClassesForHost();
        ClassNode renderer = read(host.get(FLUID_RENDERER));
        String output = LegacyFluidOutput264.OUTPUT;

        for (MethodNode method : renderer.methods) {
            assertFalse(calls(method, output, "getBuilder", null, -1), method.name + " must not ask 26.4's output for a consumer");
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy) {
                    assertFalse(indy.name.equals("getBuilder"), method.name + " must not build an output without put");
                }
            }
        }
        // The rebuilt renderer hands 26.4 its own output, which answers both getBuilder and put.
        ClassNode intoConsumer = read(host.get(FLUID_RENDERER + "$IntoConsumer"));
        assertTrue(intoConsumer.interfaces.contains(output), "the renderer's output implements the host's output");
        assertTrue(intoConsumer.methods.stream().anyMatch(m -> m.name.equals("put")), "the renderer's output has 26.4's put");
        assertNotNull(t.getSyntheticClasses().get(LegacyFluidOutput264.HELPER));
        assertVerifies(host.get(FLUID_RENDERER));
    }

    @Test
    void theFluidOutputRewriteLeavesOtherClassesAsTheyAre() {
        byte[] plain = textureMod();
        assertArrayEquals(plain, LegacyFluidOutput264.apply(plain));
    }

    // ---- Mods written against 26.3 ----

    /** Calls GlStateManager's static viewport and bind, and the instance bind a 26.4 mod writes. */
    private static byte[] glMod() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/GlMod", null, "java/lang/Object", null);
        MethodVisitor viewport = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "viewport", "()V", null, null);
        viewport.visitCode();
        for (int i = 0; i < 4; i++) viewport.visitInsn(Opcodes.ICONST_0 + i);
        viewport.visitMethodInsn(Opcodes.INVOKESTATIC, GL, "_viewport", "(IIII)V", false);
        viewport.visitInsn(Opcodes.RETURN);
        viewport.visitMaxs(0, 0);
        viewport.visitEnd();
        MethodVisitor bindStatic = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "bindStatic", "()V", null, null);
        bindStatic.visitCode();
        bindStatic.visitInsn(Opcodes.ICONST_1);
        bindStatic.visitMethodInsn(Opcodes.INVOKESTATIC, GL, "_bindTexture", "(I)V", false);
        bindStatic.visitInsn(Opcodes.RETURN);
        bindStatic.visitMaxs(0, 0);
        bindStatic.visitEnd();
        MethodVisitor bindOnInstance = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "bindOnInstance", "(L" + GL + ";)V",
                null, null);
        bindOnInstance.visitCode();
        bindOnInstance.visitVarInsn(Opcodes.ALOAD, 0);
        bindOnInstance.visitInsn(Opcodes.ICONST_1);
        bindOnInstance.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GL, "_bindTexture", "(I)V", false);
        bindOnInstance.visitInsn(Opcodes.RETURN);
        bindOnInstance.visitMaxs(0, 0);
        bindOnInstance.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Registers a block entity and an entity renderer the 1.18 to 26.3 way, and reads the providers map. */
    private static byte[] rendererMod() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/RendererMod", null, "java/lang/Object", null);
        String[][] registrations = {
            {"blockEntity", LegacyRendererRegistrations264.BLOCK_ENTITY_RENDERERS, LegacyRendererRegistrations264.REGISTER_BLOCK_ENTITY},
            {"entity", LegacyRendererRegistrations264.ENTITY_RENDERERS, LegacyRendererRegistrations264.REGISTER_ENTITY},
        };
        for (String[] registration : registrations) {
            MethodVisitor register = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, registration[0], registration[2], null, null);
            register.visitCode();
            register.visitVarInsn(Opcodes.ALOAD, 0);
            register.visitVarInsn(Opcodes.ALOAD, 1);
            register.visitMethodInsn(Opcodes.INVOKESTATIC, registration[1], "register", registration[2], false);
            register.visitInsn(Opcodes.RETURN);
            register.visitMaxs(0, 0);
            register.visitEnd();
        }
        MethodVisitor providers = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "providers", "()Ljava/util/Map;", null, null);
        providers.visitCode();
        providers.visitFieldInsn(Opcodes.GETSTATIC, LegacyRendererRegistrations264.BLOCK_ENTITY_RENDERERS, "PROVIDERS", "Ljava/util/Map;");
        providers.visitInsn(Opcodes.ARETURN);
        providers.visitMaxs(0, 0);
        providers.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A tickable texture that looks a texture up with a fallback and builds an atlas from its id. */
    private static byte[] textureMod() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/TextureMod", null, "java/lang/Object", new String[] {TEXTURE + "TickableTexture"});
        MethodVisitor tick = cw.visitMethod(Opcodes.ACC_PUBLIC, "tick", "()V", null, null);
        tick.visitCode();
        tick.visitInsn(Opcodes.RETURN);
        tick.visitMaxs(0, 1);
        tick.visitEnd();
        String abstractTexture = "L" + TEXTURE + "AbstractTexture;";
        String lookupDesc = "(L" + TEXTURE + "TextureManager;" + ID + abstractTexture + ")" + abstractTexture;
        MethodVisitor lookup = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "lookup", lookupDesc, null, null);
        lookup.visitCode();
        lookup.visitVarInsn(Opcodes.ALOAD, 0);
        lookup.visitVarInsn(Opcodes.ALOAD, 1);
        lookup.visitVarInsn(Opcodes.ALOAD, 2);
        lookup.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TEXTURE + "TextureManager", "getTexture",
                "(" + ID + abstractTexture + ")" + abstractTexture, false);
        lookup.visitInsn(Opcodes.ARETURN);
        lookup.visitMaxs(0, 0);
        lookup.visitEnd();
        MethodVisitor atlas = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "atlas", "(" + ID + ")Ljava/lang/Object;", null, null);
        atlas.visitCode();
        atlas.visitTypeInsn(Opcodes.NEW, TEXTURE + "TextureAtlas");
        atlas.visitInsn(Opcodes.DUP);
        atlas.visitVarInsn(Opcodes.ALOAD, 0);
        atlas.visitMethodInsn(Opcodes.INVOKESPECIAL, TEXTURE + "TextureAtlas", "<init>", "(" + ID + ")V", false);
        atlas.visitInsn(Opcodes.ARETURN);
        atlas.visitMaxs(0, 0);
        atlas.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // ---- Helpers ----

    private static RetromodTransformer freshTransformer() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        return t;
    }

    // The basic verifier checks stack and local shapes without loading Minecraft classes, which are not on the test path.
    private static void assertVerifies(byte[] bytes) {
        ClassNode node = read(bytes);
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class must be registered");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        MethodNode found = node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElse(null);
        assertNotNull(found, name + " must exist");
        return found;
    }

    /** Whether the method makes the call; a null desc or an opcode of -1 matches any. */
    private static boolean calls(MethodNode method, String owner, String name, String desc, int opcode) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc)) && (opcode < 0 || call.getOpcode() == opcode)) {
                return true;
            }
        }
        return false;
    }

    private static boolean reads(ClassNode node, String owner, String name) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field && field.owner.equals(owner) && field.name.equals(name)) return true;
            }
        }
        return false;
    }
}
