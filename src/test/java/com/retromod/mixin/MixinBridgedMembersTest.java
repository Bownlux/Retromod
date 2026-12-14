/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.mapping.IntermediaryToMojangMapper;
import com.retromod.shim.ShimRegistry;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** A mixin's shadow, accessor or invoker of a member 26.4 removed reaches it through the bridge Retromod built for mod code. */
class MixinBridgedMembersTest {

    private static final String SCREEN = "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen";
    private static final String SLOT = "net/minecraft/world/inventory/Slot";
    private static final String L_SLOT = "L" + SLOT + ";";
    private static final String HOVERED = "com/retromod/legacyapi/minecraft/client/gui/screens/inventory/LegacyHoveredSlot";
    private static final String SLOTS = "com/retromod/legacyapi/minecraft/client/gui/screens/inventory/LegacyContainerSlots";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";
    private static final String ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;";
    private static final String INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;";
    private static final String SCREEN_MIXIN = "com/example/mixin/ContainerScreenMixin";
    private static final String SCREEN_ACCESSOR = "com/example/mixin/ContainerScreenAccessor";
    private static final String OPTIONS = "net/minecraft/client/Options";
    private static final String OPTIONS_MIXIN = "com/example/mixin/DebugOptionMixin";

    @TempDir
    Path dir;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void clearRedirects() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    @DisplayName("Controlify's container screen mixin on 26.4: the hovered slot shadow reads and writes the rebuilt field")
    void shadowFieldGoesThroughTheRebuiltHoveredSlot() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode out = read(mixins.applyPostRemapRepairs(shadowMixin()));

        assertTrue(out.fields.stream().noneMatch(f -> f.name.equals("hoveredSlot")),
                "Mixin stops at a shadow 26.4 lacks, and with it every injector of the mixin");
        assertEquals(HOVERED + ".hoveredSlot", firstCall(method(out, "mod$hovered")));
        assertEquals(HOVERED + ".setHoveredSlot", firstCall(method(out, "mod$clear")));
        assertEquals(SCREEN, target(out), "the shadow gate keeps the mixin on its target once nothing is missing");
        verify(out);
    }

    @Test
    @DisplayName("An accessor interface on 26.4: the getter, setter and invoker call the same bridges as the mod's own code")
    void accessorsAndInvokersCallTheBridges() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode out = read(mixins.applyPostRemapRepairs(accessorMixin()));

        for (String name : List.of("mod$getHoveredSlot", "mod$setHoveredSlot", "mod$isHovering")) {
            MethodNode accessor = method(out, name);
            assertEquals(0, accessor.access & Opcodes.ACC_ABSTRACT, name + " needs a body, since Mixin will not generate one");
            assertNotEquals(0, accessor.access & Opcodes.ACC_SYNTHETIC, "Mixin leaves synthetic methods out of an accessor mixin");
            assertNull(annotation(accessor, ACCESSOR));
            assertNull(annotation(accessor, INVOKER));
        }
        assertEquals(HOVERED + ".hoveredSlot", firstCall(method(out, "mod$getHoveredSlot")));
        assertEquals(HOVERED + ".setHoveredSlot", firstCall(method(out, "mod$setHoveredSlot")));
        assertEquals(SLOTS + ".isHovering", firstCall(method(out, "mod$isHovering")));
        assertEquals("width", fieldAccessor(method(out, "mod$getWidth")), "an accessor of a field 26.4 kept stays for Mixin");
        verify(out);
    }

    @Test
    @DisplayName("On a 26.3 host the shadow, accessors and invoker bind as written")
    void hostWithTheMembersIsLeftAlone() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(false));

        ClassNode shadow = read(mixins.applyPostRemapRepairs(shadowMixin()));
        ClassNode accessor = read(mixins.applyPostRemapRepairs(accessorMixin()));

        assertTrue(shadow.fields.stream().anyMatch(f -> f.name.equals("hoveredSlot")));
        assertEquals(SCREEN_MIXIN + ".hoveredSlot", fieldOwnerAndName(method(shadow, "mod$hovered")));
        for (String name : List.of("mod$getHoveredSlot", "mod$setHoveredSlot", "mod$isHovering")) {
            assertNotEquals(0, method(accessor, name).access & Opcodes.ACC_ABSTRACT, name + " stays for Mixin to generate");
        }
    }

    @Test
    @DisplayName("A mixin with a nested class keeps its shadow, since Mixin copies the nested class's accesses as they are")
    void nestedClassesKeepTheShadow() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = shadowMixinWriter();
        cw.visitInnerClass(SCREEN_MIXIN + "$1", null, null, 0);

        ClassNode out = read(mixins.bridgeShadowFields(finish(cw)));

        assertTrue(out.fields.stream().anyMatch(f -> f.name.equals("hoveredSlot")));
    }

    @Test
    @DisplayName("A 26.x mod's accessor of a field 26.4 removed answers empty even where another field has its type")
    void exactNamesProveAGoneMemberForUnobfuscatedMods() throws Exception {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, SCREEN_ACCESSOR, null,
                "java/lang/Object", null);
        mixinAnnotation(cw);
        // 26.4's stand-in screen still has an int field, width, so only the exact name shows titleLabelX is gone.
        abstractMethod(cw, "mod$getTitleLabelX", "()I", ACCESSOR, "titleLabelX");
        byte[] bytes = finish(cw);
        com.retromod.core.FuzzyMethodResolver host = transformer(true).getFuzzyResolver();

        ClassNode older = read(bytes);
        assertEquals(List.of(), MixinMissingAccessorFallback.apply(older, host, null, null),
                "a mod a refmap may rename keeps the old proof: no member of that type at all");
        ClassNode current = read(bytes);
        assertEquals(List.of("com/retromod/mixin/runtime/MissingAccessorBridge"),
                MixinMissingAccessorFallback.apply(current, host, null, new MixinMissingAccessorFallback.ExactNames(name -> false)));
        assertEquals(0, method(current, "mod$getTitleLabelX").access & Opcodes.ACC_ABSTRACT,
                "the accessor answers instead of failing the whole interface");
    }

    @Test
    @DisplayName("A 1.20.1 Fabric mixin takes the shim chain and the remap to 26.4 and keeps its shadow: only 26.x mods take the bridges")
    void fabric1201MixinKeepsItsShadow() throws Exception {
        RetromodTransformer t = fabricChainFrom1201("26.4", hostJar(true));
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);
        // As Loom ships it for 1.20.1: the shadow and its type in intermediary names.
        byte[] shipped = intermediary(shadowMixin());
        byte[] remapped = t.transformClass(mixins.transformMixinClass(shipped), SCREEN_MIXIN);
        assertNotNull(MixinBridgedMembers.of(t).instanceField(SCREEN, "hoveredSlot", L_SLOT), "the 26.4 step lends this bridge to mixins");

        ClassNode out = read(mixins.applyPostRemapRepairs(remapped));

        assertTrue(out.fields.stream().anyMatch(f -> f.name.equals("hoveredSlot")),
                "an older mod's mixin was written against other code around the field, so it stays as Mixin would leave it");
        assertEquals(SCREEN_MIXIN + ".hoveredSlot", fieldOwnerAndName(method(out, "mod$hovered")));
    }

    @Test
    @DisplayName("A bridge an older step registered stays off a 26.x mod's mixin, even on 26.4")
    void olderStepBridgeStaysOffMixins() throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer t = constructor.newInstance();
        t.initFuzzyResolver(hostJar(true));
        // The same bridge the 26.4 step registers, but outside registerAlsoForMixins, as every older step registers its own.
        t.registerTypedFieldStaticBridge(SCREEN, "hoveredSlot", L_SLOT, HOVERED, "hoveredSlot", "(L" + SCREEN + ";)" + L_SLOT,
                "setHoveredSlot", "(L" + SCREEN + ";" + L_SLOT + ")V");
        t.setModSourceVersion("26.3");
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);

        ClassNode out = read(mixins.bridgeShadowFields(shadowMixin()));

        assertTrue(out.fields.stream().anyMatch(f -> f.name.equals("hoveredSlot")));
        assertEquals(SCREEN_MIXIN + ".hoveredSlot", fieldOwnerAndName(method(out, "mod$clear")));
    }

    @Test
    @DisplayName("BetterF3's 1.20.1 Options mixin on 26.3 keeps its renderDebug shadow, so its constructor hook stays inert")
    void fabric1201OptionsMixinStaysAsWrittenOn263() throws Exception {
        RetromodTransformer t = fabricChainFrom1201("26.3", optionsHostJar());
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);
        assertNotNull(t.instanceFieldBridgeFor(OPTIONS, "renderDebug", "Z"),
                "the 1.20.1 bridge for the mod's own code is registered; it must not reach the mixin");

        ClassNode out = read(mixins.applyPostRemapRepairs(debugOptionMixin()));

        assertTrue(out.fields.stream().anyMatch(f -> f.name.equals("renderDebug")),
                "the bridge's setter reads Minecraft.debugEntries, which the Minecraft constructor has not set when Options runs");
        assertEquals(OPTIONS_MIXIN + ".renderDebug", fieldOwnerAndName(method(out, "addAutomaticDebugOption")));
    }

    /** The chain a 1.20.1 Fabric mod takes to {@code target}, as the CLI and the game register it, over a stand-in host. */
    private RetromodTransformer fabricChainFrom1201(String target, Path host) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = target;
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer t = constructor.newInstance();
        t.initFuzzyResolver(host);
        IntermediaryToMojangMapper.applyTo(t);
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain("fabric", "1.20.1", target)) shim.registerRedirects(t);
        t.setModSourceVersion("1.20.1");
        return t;
    }

    /** A 26.3-shaped host whose Options has no renderDebug, as on every host since 1.20.2. */
    private Path optionsHostJar() throws Exception {
        Path jar = dir.resolve("client-26.3-options.jar");
        ClassWriter options = new ClassWriter(0);
        options.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, OPTIONS, null, "java/lang/Object", null);
        options.visitField(Opcodes.ACC_PUBLIC, "hideGui", "Z", null, null).visitEnd();
        options.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null).visitEnd();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            byte[] bytes = finish(options);
            out.putNextEntry(new JarEntry(OPTIONS + ".class"));
            out.write(bytes);
            out.closeEntry();
        }
        return jar;
    }

    /** BetterF3's auto F3 mixin after the remap: a renderDebug shadow written from a hook at the end of the constructor. */
    private static byte[] debugOptionMixin() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, OPTIONS_MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation(MIXIN, false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(OPTIONS));
        value.visitEnd();
        mixin.visitEnd();
        FieldVisitor field = cw.visitField(Opcodes.ACC_PUBLIC, "renderDebug", "Z", null, null);
        field.visitAnnotation(SHADOW, false).visitEnd();
        field.visitEnd();
        MethodVisitor hook = cw.visitMethod(Opcodes.ACC_PRIVATE, "addAutomaticDebugOption",
                "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", null, null);
        AnnotationVisitor inject = hook.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, "<init>");
        method.visitEnd();
        AnnotationVisitor at = inject.visitArray("at");
        AnnotationVisitor point = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        point.visit("value", "RETURN");
        point.visitEnd();
        at.visitEnd();
        inject.visitEnd();
        hook.visitCode();
        hook.visitVarInsn(Opcodes.ALOAD, 0);
        hook.visitInsn(Opcodes.ICONST_1);
        hook.visitFieldInsn(Opcodes.PUTFIELD, OPTIONS_MIXIN, "renderDebug", "Z");
        hook.visitInsn(Opcodes.RETURN);
        hook.visitMaxs(0, 0);
        hook.visitEnd();
        return finish(cw);
    }

    private static byte[] intermediary(byte[] mojang) {
        Map<String, String> names = Map.of(SCREEN, "net/minecraft/class_465", SLOT, "net/minecraft/class_1735",
                SCREEN_MIXIN + ".hoveredSlot", "field_2787");
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(mojang).accept(new ClassRemapper(writer, new SimpleRemapper(names)), 0);
        return writer.toByteArray();
    }

    /** A transformer with the 26.4 shim's bridges registered, indexing a 26.4 or 26.3 shaped host. */
    private RetromodTransformer transformer(boolean host264) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar(host264));
        Mc26_3To26_4CoreMoves.register(transformer);
        // A mod built for 26.3, the only kind whose mixins the 26.4 bridges reach.
        transformer.setModSourceVersion("26.3");
        return transformer;
    }

    private Path hostJar(boolean host264) throws Exception {
        Path jar = dir.resolve(host264 ? "client-26.4.jar" : "client-26.3.jar");
        ClassWriter screen = new ClassWriter(0);
        screen.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, SCREEN, null, "java/lang/Object", null);
        screen.visitField(Opcodes.ACC_PROTECTED, "width", "I", null, null).visitEnd();
        if (host264) {
            screen.visitMethod(Opcodes.ACC_PROTECTED, "isHovering", "(IIIIDD)Z", null, null).visitEnd();
        } else {
            screen.visitField(Opcodes.ACC_PROTECTED, "hoveredSlot", L_SLOT, null, null).visitEnd();
            screen.visitMethod(Opcodes.ACC_PRIVATE, "isHovering", "(" + L_SLOT + "DD)Z", null, null).visitEnd();
        }
        ClassWriter slot = new ClassWriter(0);
        slot.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SLOT, null, "java/lang/Object", null);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (ClassWriter cw : List.of(screen, slot)) {
                byte[] bytes = finish(cw);
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** A class mixin that shadows the hovered slot, reads it in one method and clears it in another. */
    private static byte[] shadowMixin() {
        return finish(shadowMixinWriter());
    }

    private static ClassWriter shadowMixinWriter() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, SCREEN_MIXIN, null, "java/lang/Object", null);
        mixinAnnotation(cw);
        FieldVisitor field = cw.visitField(Opcodes.ACC_PROTECTED, "hoveredSlot", L_SLOT, null, null);
        field.visitAnnotation(SHADOW, false).visitEnd();
        field.visitEnd();
        MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC, "mod$hovered", "()" + L_SLOT, null, null);
        read.visitCode();
        read.visitVarInsn(Opcodes.ALOAD, 0);
        read.visitFieldInsn(Opcodes.GETFIELD, SCREEN_MIXIN, "hoveredSlot", L_SLOT);
        read.visitInsn(Opcodes.ARETURN);
        read.visitMaxs(0, 0);
        read.visitEnd();
        MethodVisitor clear = cw.visitMethod(Opcodes.ACC_PUBLIC, "mod$clear", "()V", null, null);
        clear.visitCode();
        clear.visitVarInsn(Opcodes.ALOAD, 0);
        clear.visitInsn(Opcodes.ACONST_NULL);
        clear.visitFieldInsn(Opcodes.PUTFIELD, SCREEN_MIXIN, "hoveredSlot", L_SLOT);
        clear.visitInsn(Opcodes.RETURN);
        clear.visitMaxs(0, 0);
        clear.visitEnd();
        return cw;
    }

    /** An accessor interface with a getter and setter of the hovered slot, an invoker of the old isHovering, and a kept field. */
    private static byte[] accessorMixin() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, SCREEN_ACCESSOR, null,
                "java/lang/Object", null);
        mixinAnnotation(cw);
        abstractMethod(cw, "mod$getHoveredSlot", "()" + L_SLOT, ACCESSOR, "hoveredSlot");
        abstractMethod(cw, "mod$setHoveredSlot", "(" + L_SLOT + ")V", ACCESSOR, "hoveredSlot");
        abstractMethod(cw, "mod$isHovering", "(" + L_SLOT + "DD)Z", INVOKER, "isHovering");
        abstractMethod(cw, "mod$getWidth", "()I", ACCESSOR, "width");
        return finish(cw);
    }

    private static void mixinAnnotation(ClassWriter cw) {
        AnnotationVisitor mixin = cw.visitAnnotation(MIXIN, false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(SCREEN));
        value.visitEnd();
        mixin.visitEnd();
    }

    private static void abstractMethod(ClassWriter cw, String name, String desc, String annotation, String member) {
        MethodVisitor method = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, desc, null, null);
        AnnotationVisitor av = method.visitAnnotation(annotation, true);
        av.visit("value", member);
        av.visitEnd();
        method.visitEnd();
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    private static String firstCall(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) return call.owner + "." + call.name;
        }
        return null;
    }

    private static String fieldOwnerAndName(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode access) return access.owner + "." + access.name;
        }
        return null;
    }

    private static String fieldAccessor(MethodNode method) {
        AnnotationNode accessor = annotation(method, ACCESSOR);
        return accessor == null ? null : (String) accessor.values.get(1);
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        List<AnnotationNode> all = new ArrayList<>();
        if (method.visibleAnnotations != null) all.addAll(method.visibleAnnotations);
        if (method.invisibleAnnotations != null) all.addAll(method.invisibleAnnotations);
        return all.stream().filter(a -> a.desc.equals(desc)).findFirst().orElse(null);
    }

    private static String target(ClassNode mixin) {
        for (AnnotationNode annotation : mixin.invisibleAnnotations) {
            if (!annotation.desc.equals(MIXIN)) continue;
            Object value = annotation.values.get(1);
            if (value instanceof List<?> list && !list.isEmpty()) {
                Object first = list.get(0);
                return first instanceof Type type ? type.getInternalName() : String.valueOf(first);
            }
        }
        return null;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_ABSTRACT) != 0) continue;
            new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
    }
}
