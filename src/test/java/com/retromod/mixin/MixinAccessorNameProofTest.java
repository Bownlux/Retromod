/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.McReflect;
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
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** A 26.x mod's accessor counts as dead by its name only where nothing else can give the target that name. */
class MixinAccessorNameProofTest {

    private static final String STATE = "net/minecraft/client/renderer/entity/state/AvatarRenderState";
    private static final String ITEM = "net/minecraft/world/item/Item";
    private static final String ITEM_EXTENSION = "net/neoforged/neoforge/common/extensions/IItemExtension";
    private static final String ACCESSOR = "com/example/mixin/StateAccessor";
    private static final String STATE_MIXIN = "com/example/mixin/StateMixin";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

    @TempDir
    Path dir;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceNeoForge(savedNeoForge);
    }

    @Test
    @DisplayName("Talk Bubbles' accessor of a field its own render state mixin adds keeps working on 26.4")
    void fieldAddedByASiblingMixinKeepsTheAccessor() throws Exception {
        byte[] accessor = accessor("talkBubbles$width");
        MixinCompatibilityTransformer mixins = mixins(hostJar(false), modJar(true));

        assertSame(accessor, mixins.fallBackMissingAccessors(accessor),
                "Mixin binds the accessor after StateMixin added talkBubbles$width, so nothing is missing");
    }

    @Test
    @DisplayName("Without the mixin that adds it, the same accessor gets the empty fallback")
    void missingFieldWithoutASiblingFallsBack() throws Exception {
        MixinCompatibilityTransformer mixins = mixins(hostJar(false), modJar(false));

        assertTrue(isFallback(mixins.fallBackMissingAccessors(accessor("talkBubbles$width"))));
    }

    @Test
    @DisplayName("When the mod's jar is unknown, any name may come from its own mixins, so the accessor stays")
    void unknownJarKeepsTheAccessor() throws Exception {
        byte[] accessor = accessor("gone");
        assertSame(accessor, mixins(hostJar(false), null).fallBackMissingAccessors(accessor));
    }

    @Test
    @DisplayName("A name that differs only in case binds, as Mixin matches it, so the accessor stays")
    void nameInAnotherCaseKeepsTheAccessor() throws Exception {
        byte[] accessor = accessor("ID");
        assertSame(accessor, mixins(hostJar(false), modJar(false)).fallBackMissingAccessors(accessor));
    }

    @Test
    @DisplayName("A NeoForge target over a vanilla index, as the offline CLI has, keeps the type rule")
    void neoForgeOverAVanillaIndexKeepsTheTypeRule() throws Exception {
        McReflect.setForceNeoForge(true);
        byte[] accessor = accessor("gone");

        assertSame(accessor, mixins(hostJar(false), modJar(false)).fallBackMissingAccessors(accessor),
                "NeoForge patches fields into vanilla classes that a vanilla jar does not show");
        assertTrue(isFallback(mixins(hostJar(true), modJar(false)).fallBackMissingAccessors(accessor)),
                "the patched jar a NeoForge game runs shows its extension interface on Item, so the name is proof there");
    }

    @Test
    @DisplayName("On a 26.3 host a 26.x mod's accessors keep the type rule, as before 26.4")
    void olderHostKeepsTheTypeRule() throws Exception {
        MixinCompatibilityTransformer mixins = mixins(hostJar(false), modJar(false));
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        byte[] accessor = accessor("gone");

        assertSame(accessor, mixins.fallBackMissingAccessors(accessor));
    }

    /** A transformer for a mod built for 26.3 from {@code modJar}, translated for a 26.4 host indexed from {@code host}. */
    private MixinCompatibilityTransformer mixins(Path host, Path modJar) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(host);
        transformer.setModSourceVersion("26.3");
        transformer.setModSourceJar(modJar);
        return new MixinCompatibilityTransformer(transformer);
    }

    /** The render state with an int field named id, and Item with or without NeoForge's extension interface. */
    private Path hostJar(boolean neoForgePatched) throws Exception {
        Path jar = dir.resolve(neoForgePatched ? "client-patched.jar" : "client.jar");
        ClassWriter state = new ClassWriter(0);
        state.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, STATE, null, "java/lang/Object", null);
        state.visitField(Opcodes.ACC_PUBLIC, "id", "I", null, null).visitEnd();
        ClassWriter item = new ClassWriter(0);
        item.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, ITEM, null, "java/lang/Object",
                neoForgePatched ? new String[] {ITEM_EXTENSION} : null);
        write(jar, List.of(finish(state), finish(item)));
        return jar;
    }

    /** The mod's jar, with or without a class mixin that adds talkBubbles$width to the render state. */
    private Path modJar(boolean withSibling) throws Exception {
        Path jar = dir.resolve(withSibling ? "mod-with-sibling.jar" : "mod.jar");
        ClassWriter sibling = new ClassWriter(0);
        sibling.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, STATE_MIXIN, null, "java/lang/Object", null);
        mixinAnnotation(sibling);
        FieldVisitor added = sibling.visitField(Opcodes.ACC_PRIVATE, "talkBubbles$width", "I", null, null);
        added.visitAnnotation("Lorg/spongepowered/asm/mixin/Unique;", false).visitEnd();
        added.visitEnd();
        write(jar, withSibling ? List.of(accessor("talkBubbles$width"), finish(sibling)) : List.of(accessor("talkBubbles$width")));
        return jar;
    }

    /** An accessor interface with one int getter of {@code field} on the render state. */
    private static byte[] accessor(String field) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, ACCESSOR, null, "java/lang/Object", null);
        mixinAnnotation(cw);
        MethodVisitor getter = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "mod$get", "()I", null, null);
        // Accessor annotations are runtime-visible, the only set Mixin reads them from.
        AnnotationVisitor annotation = getter.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Accessor;", true);
        annotation.visit("value", field);
        annotation.visitEnd();
        getter.visitEnd();
        return finish(cw);
    }

    private static boolean isFallback(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().anyMatch(m -> m.name.equals("mod$get") && (m.access & Opcodes.ACC_ABSTRACT) == 0);
    }

    private static void mixinAnnotation(ClassWriter cw) {
        AnnotationVisitor mixin = cw.visitAnnotation(MIXIN, false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(STATE));
        value.visitEnd();
        mixin.visitEnd();
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void write(Path jar, List<byte[]> classes) throws Exception {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (byte[] bytes : classes) {
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
    }
}
