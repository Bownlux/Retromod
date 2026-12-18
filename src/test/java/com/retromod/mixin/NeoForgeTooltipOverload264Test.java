/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** GlitchCore's and Iceberg's NeoForge hooks on the patched tooltip overload with the stack follow 26.4's line count there. */
class NeoForgeTooltipOverload264Test {

    private static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String TOOLTIP_ARGS = "Lnet/minecraft/client/gui/Font;Ljava/util/List;II"
            + "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String MODIFY_VARIABLE = "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;";
    // NeoForge 26.3's overload took the gap flag and the stack; NeoForge 26.4's takes vanilla's line count and the stack.
    private static final String NEO_263 = "tooltip(" + TOOLTIP_ARGS + "Z" + STACK + ")V";
    private static final String NEO_264 = "tooltip(" + TOOLTIP_ARGS + "I" + STACK + ")V";

    @TempDir
    Path dir;

    @AfterEach
    void clearLoader() {
        McReflect.setForceNeoForge(false);
    }

    @Test
    @DisplayName("Offline for NeoForge 26.4, Iceberg's pre-tooltip hook moves to the patched overload and reads the old flag")
    void injectFollowsThePatchedOverloadOffline() throws Exception {
        McReflect.setForceNeoForge(true);
        ClassNode out = repair(Host.VANILLA_264, icebergPreHook());

        MethodNode hook = method(out, "preRenderTooltipForge");
        assertEquals(List.of(NEO_264), selector(hook, INJECT), "the hook names NeoForge 26.4's overload, not vanilla's");
        assertEquals("(" + TOOLTIP_ARGS + "I" + STACK + CALLBACK + ")V", hook.desc);
        assertSignumPrologue(hook, 7);
        verify(out);
    }

    @Test
    @DisplayName("GlitchCore's @ModifyVariable on the tooltip lines keeps its captures, with the flag retyped to the count")
    void modifyVariableWithCapturesIsRetyped() throws Exception {
        McReflect.setForceNeoForge(true);
        ClassWriter cw = mixinWriter();
        String desc = "(Ljava/util/List;" + TOOLTIP_ARGS + "Z" + STACK + ")Ljava/util/List;";
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "modifyRenderTooltipComponents", desc, null, null);
        modifyVariable(mv, NEO_263, "LOAD", 0);
        mv.visitCode();
        // Reads the flag (slot 8) so the conversion shows, then returns the list it was given.
        mv.visitVarInsn(Opcodes.ILOAD, 8);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = repair(Host.VANILLA_264, finish(cw));

        MethodNode hook = method(out, "modifyRenderTooltipComponents");
        assertEquals(List.of(NEO_264), selector(hook, MODIFY_VARIABLE));
        assertEquals("(Ljava/util/List;" + TOOLTIP_ARGS + "I" + STACK + ")Ljava/util/List;", hook.desc);
        assertSignumPrologue(hook, 8);
        verify(out);
    }

    @Test
    @DisplayName("Iceberg's @ModifyVariable without captures only moves to the patched overload")
    void modifyVariableWithoutCapturesMovesItsSelector() throws Exception {
        McReflect.setForceNeoForge(true);
        ClassWriter cw = mixinWriter();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "makeComponentsMutableForge", "(Ljava/util/List;)Ljava/util/List;", null, null);
        modifyVariable(mv, NEO_263, "HEAD", -1);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = repair(Host.VANILLA_264, finish(cw));

        MethodNode hook = method(out, "makeComponentsMutableForge");
        assertEquals(List.of(NEO_264), selector(hook, MODIFY_VARIABLE));
        assertEquals("(Ljava/util/List;)Ljava/util/List;", hook.desc);
    }

    @Test
    @DisplayName("In the game, whose index has NeoForge's patches, the hook picks the patched overload among the two")
    void patchedIndexPicksThePatchedOverload() throws Exception {
        McReflect.setForceNeoForge(true);
        ClassNode out = repair(Host.PATCHED_264, icebergPreHook());

        MethodNode hook = method(out, "preRenderTooltipForge");
        assertEquals(List.of(NEO_264), selector(hook, INJECT));
        assertSignumPrologue(hook, 7);
    }

    @Test
    @DisplayName("A bare tooltip selector, which Mixin resolves to the first overload, keeps following vanilla's as before")
    void bareSelectorKeepsTheVanillaOverload() throws Exception {
        // FancyMenu's NeoForge build hooks "tooltip" with vanilla's captures; NeoForge declares vanilla's overload first.
        McReflect.setForceNeoForge(true);
        ClassNode out = repair(Host.VANILLA_264, fancyMenuHeadHook());

        MethodNode hook = method(out, "head_tooltip");
        assertEquals(List.of("tooltip(" + TOOLTIP_ARGS + "I)V"), selector(hook, INJECT));
        assertSignumPrologue(hook, 7);
    }

    @Test
    @DisplayName("In the game, whose index has NeoForge's patches, a bare tooltip selector follows vanilla's overload as offline")
    void bareSelectorOnThePatchedIndexKeepsTheVanillaOverload() throws Exception {
        McReflect.setForceNeoForge(true);
        ClassNode out = repair(Host.PATCHED_264, fancyMenuHeadHook());

        MethodNode hook = method(out, "head_tooltip");
        assertEquals(List.of("tooltip(" + TOOLTIP_ARGS + "I)V"), selector(hook, INJECT),
                "the game's index resolves the bare name to the overload the offline index sees");
        assertSignumPrologue(hook, 7);
    }

    @Test
    @DisplayName("A @ModifyVariable without captures stays put when its target's retype has no ADAPTS entry")
    void modifyVariableOnAnUnlistedRetypeIsDeclined() throws Exception {
        // 26.4's int count is listed as the old boolean flag's successor; a float is not, so its meaning is unproven.
        ClassWriter cw = mixinWriter();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mutableLines", "(Ljava/util/List;)Ljava/util/List;", null, null);
        modifyVariable(mv, "tooltip(" + TOOLTIP_ARGS + "F)V", "HEAD", -1);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        byte[] input = finish(cw);

        assertArrayEquals(input, repairBytes(Host.VANILLA_264, input));
    }

    @Test
    @DisplayName("Off NeoForge, a vanilla 26.4 index has no stack overload, so the hook stays as it was")
    void fabricLeavesTheHookAlone() throws Exception {
        byte[] input = icebergPreHook();
        assertArrayEquals(input, repairBytes(Host.VANILLA_264, input));
    }

    @Test
    @DisplayName("On NeoForge 26.3 the hook's overload is still the host's, so nothing changes")
    void neoForge263LeavesTheHookAlone() throws Exception {
        McReflect.setForceNeoForge(true);
        byte[] input = icebergPreHook();
        assertArrayEquals(input, repairBytes(Host.PATCHED_263, input));
    }

    // ---- fixtures ----

    private enum Host { VANILLA_264, PATCHED_264, PATCHED_263 }

    /** Iceberg's NeoForge pre-tooltip hook: an {@code @Inject} at HEAD that reads the flag (slot 7) and the stack (slot 8). */
    private static byte[] icebergPreHook() {
        ClassWriter cw = mixinWriter();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "preRenderTooltipForge",
                "(" + TOOLTIP_ARGS + "Z" + STACK + CALLBACK + ")V", null, null);
        AnnotationVisitor inject = mv.visitAnnotation(INJECT, true);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, NEO_263);
        method.visitEnd();
        point(inject, "HEAD", -1);
        inject.visit("cancellable", true);
        inject.visitEnd();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 7);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 8);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        return finish(cw);
    }

    /** FancyMenu's NeoForge head hook: a bare {@code tooltip} selector with vanilla's captures, reading the flag (slot 7). */
    private static byte[] fancyMenuHeadHook() {
        ClassWriter cw = mixinWriter();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "head_tooltip", "(" + TOOLTIP_ARGS + "Z" + CALLBACK + ")V", null, null);
        AnnotationVisitor inject = mv.visitAnnotation(INJECT, true);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, "tooltip");
        method.visitEnd();
        point(inject, "HEAD", -1);
        inject.visitEnd();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 7);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        return finish(cw);
    }

    private static void modifyVariable(MethodVisitor mv, String target, String at, int ordinal) {
        AnnotationVisitor modify = mv.visitAnnotation(MODIFY_VARIABLE, true);
        AnnotationVisitor method = modify.visitArray("method");
        method.visit(null, target);
        method.visitEnd();
        point(modify, at, ordinal);
        if (ordinal >= 0) modify.visit("ordinal", ordinal);
        modify.visit("argsOnly", true);
        modify.visitEnd();
    }

    private static void point(AnnotationVisitor injector, String value, int ordinal) {
        AnnotationVisitor ats = injector.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", value);
        if (ordinal >= 0) at.visit("ordinal", ordinal);
        at.visitEnd();
        ats.visitEnd();
    }

    private ClassNode repair(Host host, byte[] mixin) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(repairBytes(host, mixin)).accept(node, 0);
        return node;
    }

    private byte[] repairBytes(Host host, byte[] mixin) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar(host));
        return new MixinCompatibilityTransformer(transformer).applyPostRemapRepairs(mixin);
    }

    /** The host's extractor: vanilla 26.4's int tooltip and frame getters, plus NeoForge's stack overload when patched. */
    private Path hostJar(Host host) throws Exception {
        Path jar = dir.resolve(host + ".jar");
        boolean host264 = host != Host.PATCHED_263;
        String flag = host264 ? "I" : "Z";
        ClassWriter extractor = new ClassWriter(0);
        extractor.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, EXTRACTOR, null, "java/lang/Object", null);
        extractor.visitMethod(Opcodes.ACC_PUBLIC, "tooltip", "(" + TOOLTIP_ARGS + flag + ")V", null, null).visitEnd();
        if (host != Host.VANILLA_264) {
            extractor.visitMethod(Opcodes.ACC_PUBLIC, "tooltip", "(" + TOOLTIP_ARGS + flag + STACK + ")V", null, null).visitEnd();
        }
        if (host264) {
            extractor.visitMethod(Opcodes.ACC_PUBLIC, "mouseX", "()I", null, null).visitEnd();
            extractor.visitMethod(Opcodes.ACC_PUBLIC, "mouseY", "()I", null, null).visitEnd();
            extractor.visitMethod(Opcodes.ACC_PUBLIC, "partialTicks", "()F", null, null).visitEnd();
        }
        // NeoForge patches its extension interface onto Item, which is how a patched index is told apart.
        ClassWriter item = new ClassWriter(0);
        String[] extensions = host == Host.VANILLA_264 ? null : new String[]{"net/neoforged/neoforge/common/extensions/IItemExtension"};
        item.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, ITEM, null, "java/lang/Object", extensions);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (ClassWriter cw : List.of(extractor, item)) {
                byte[] bytes = finish(cw);
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    private static ClassWriter mixinWriter() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "com/example/neoforge/mixin/GuiGraphicsMixin", null,
                "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(EXTRACTOR));
        value.visitEnd();
        mixin.visitEnd();
        return cw;
    }

    /** The handler starts by turning the count in {@code slot} into the old flag with {@code Integer.signum}. */
    private static void assertSignumPrologue(MethodNode hook, int slot) {
        AbstractInsnNode first = hook.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        assertEquals(Opcodes.ILOAD, first.getOpcode());
        assertEquals(slot, ((VarInsnNode) first).var, "the count comes from its own parameter");
        MethodInsnNode sign = (MethodInsnNode) first.getNext();
        assertEquals("java/lang/Integer.signum(I)I", sign.owner + "." + sign.name + sign.desc);
        int flag = ((VarInsnNode) sign.getNext()).var;
        boolean read = false;
        for (AbstractInsnNode insn : hook.instructions) {
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ILOAD && var.var == flag) read = true;
        }
        assertTrue(read, "the old code reads the flag from the new local");
    }

    @SuppressWarnings("unchecked")
    private static List<String> selector(MethodNode hook, String injector) {
        for (AnnotationNode annotation : hook.visibleAnnotations) {
            if (!annotation.desc.equals(injector)) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (annotation.values.get(i).equals("method")) return new ArrayList<>((List<String>) annotation.values.get(i + 1));
            }
        }
        throw new AssertionError("no " + injector + " on " + hook.name);
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_ABSTRACT) == 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
    }
}
