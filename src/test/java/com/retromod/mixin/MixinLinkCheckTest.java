/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RequiredLibraries;
import com.retromod.core.SyntheticLibraries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** What a repaired mixin's code would load: a mod class it initializes, through supertypes the host moved. */
class MixinLinkCheckTest {

    private static final String OLD_RULE = "net/minecraft/world/level/levelgen/SurfaceRules$RuleSource";
    private static final String NEW_RULE = "net/minecraft/world/level/levelgen/material/rule/MaterialRule";

    @TempDir
    Path dir;

    @Test
    @DisplayName("a mod class whose interface the host moved loads, as TerraBlender's rule source does on 26.3")
    void movedSupertypeLoads() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        ClassNode mixin = readsRuleCodec();
        Map<String, byte[]> jar = Map.of("mod/Rule", modRule(null, OLD_RULE));

        assertNull(new MixinLinkCheck(host, Map.of(OLD_RULE, NEW_RULE), jar::get).firstMissing(mixin, null),
                "the old rule interface moved to one the host has");
        String missing = new MixinLinkCheck(host, Map.of(), jar::get).firstMissing(mixin, null);
        assertNotNull(missing, "with no move, the old interface is still missing");
        assertTrue(missing.startsWith(OLD_RULE), missing);
    }

    @Test
    @DisplayName("a supertype the host has as the other kind, or as a final class, does not load, moved or not")
    void wrongKindOfSupertype() throws Exception {
        // The old interface moved to a host class, which a class cannot implement.
        FuzzyMethodResolver classHost = host(0);
        String missing = new MixinLinkCheck(classHost, Map.of(OLD_RULE, NEW_RULE), Map.of("mod/Rule", modRule(null, OLD_RULE))::get)
                .firstMissing(readsRuleCodec(), null);
        assertNotNull(missing);
        assertTrue(missing.startsWith(NEW_RULE + " is a class on this host"), missing);
        // A final host class named as the superclass, with no move involved.
        FuzzyMethodResolver finalHost = host(Opcodes.ACC_FINAL);
        missing = new MixinLinkCheck(finalHost, Map.of(), Map.of("mod/Rule", modRule(NEW_RULE, null))::get)
                .firstMissing(readsRuleCodec(), null);
        assertNotNull(missing);
        assertTrue(missing.startsWith(NEW_RULE + " is final on this host"), missing);
    }

    @Test
    @DisplayName("a class in another jar holds back a woken mixin, but not a point on a mixin that already applies")
    void classFromAnotherJar() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        // Tweakeroo's fog handler calls Malilib, a library mod in its own jar.
        MixinLinkCheck links = new MixinLinkCheck(host, Map.of(), Map.<String, byte[]>of()::get);

        assertNotNull(links.firstMissing(readsRuleCodec(), null), "a mixin that starts to apply must be readable in full");
        assertNull(links.firstMissingOnHost(readsRuleCodec()), "the library loaded on the old host too");
    }

    @Test
    @DisplayName("a mod class built on a class of a library mod it requires loads, as Zoomify's settings build on YACL's")
    void classFromARequiredLibraryLoads() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        SyntheticLibraries index = libraryIndex(libraryBase(null));

        MixinLinkCheck links = new MixinLinkCheck(host, Map.of(), modBuiltOnLibrary()::get,
                RequiredLibraries.of(index, Set.of("corelib")));

        assertNull(links.firstMissing(readsRuleCodec(), null), "lib/Base is read from the library the mod requires");
    }

    @Test
    @DisplayName("a library mod the jar does not declare as required is not read, even when it is installed")
    void libraryNotDeclaredAsRequiredIsNotRead() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        SyntheticLibraries index = libraryIndex(libraryBase(null));

        String missing = new MixinLinkCheck(host, Map.of(), modBuiltOnLibrary()::get,
                RequiredLibraries.of(index, Set.of())).firstMissing(readsRuleCodec(), null);

        assertEquals("lib/Base, which Retromod cannot read from this jar", missing);
    }

    @Test
    @DisplayName("a library class that names a Minecraft class the host lacks fails, and the reason names the library mod")
    void libraryClassNamingAnAbsentHostClassNamesTheLibrary() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        SyntheticLibraries index = libraryIndex(libraryBase("net/minecraft/world/Gone"));

        String missing = new MixinLinkCheck(host, Map.of(), modBuiltOnLibrary()::get,
                RequiredLibraries.of(index, Set.of("corelib"))).firstMissing(readsRuleCodec(), null);

        assertEquals("net/minecraft/world/Gone (named by lib/Base from the library mod corelib)", missing);
    }

    @Test
    @DisplayName("a class in no jar, while Retromod has no copy of a library mod the jar requires, names that library")
    void missingRequiredLibraryIsNamed() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);

        String missing = new MixinLinkCheck(host, Map.of(), modBuiltOnLibrary()::get,
                RequiredLibraries.of(SyntheticLibraries.create(), Set.of("corelib"))).firstMissing(readsRuleCodec(), null);

        assertEquals("lib/Base (not in this jar, and Retromod has no copy of the required library mod corelib to read)", missing);
    }

    @Test
    @DisplayName("a class a required library's supertype list names, from a library the mod does not require, fails and names that library")
    void classNamedByALibrarySupertypeListNamesTheLibrary() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        // corelib's base class extends one of otherlib's, which is installed but which the mod does not require.
        SyntheticLibraries index = libraryIndex(
                libraryJar("corelib", "lib/Base", libraryClass("lib/Base", "other/Dep", null)),
                libraryJar("otherlib", "other/Dep", libraryClass("other/Dep", "java/lang/Object", null)));

        String missing = new MixinLinkCheck(host, Map.of(), modBuiltOnLibrary()::get,
                RequiredLibraries.of(index, Set.of("corelib", "cfg"))).firstMissing(readsRuleCodec(), null);

        assertEquals("other/Dep (named by a supertype list in the library mod corelib, and in no jar Retromod reads for this mod)",
                missing, "otherlib is not read, and cfg, which Retromod has no copy of, has nothing to do with it");
    }

    @Test
    @DisplayName("a class no required library supplies, though Retromod read each of them, names those libraries")
    void classMissingFromEveryReadLibraryNamesThem() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        // Another version of corelib, without lib/Base.
        SyntheticLibraries index = libraryIndex(libraryJar("corelib", "lib/Other", libraryClass("lib/Other", "java/lang/Object", null)));

        String missing = new MixinLinkCheck(host, Map.of(), modBuiltOnLibrary()::get,
                RequiredLibraries.of(index, Set.of("corelib"))).firstMissing(readsRuleCodec(), null);

        assertEquals("lib/Base (not in this jar or in the required library mod corelib that Retromod read)", missing);
    }

    @Test
    @DisplayName("a class a jar the mod does not require took over from its required library names the library that was read")
    void classShadowedByAnUnrequiredJarNamesTheReadLibrary() throws Exception {
        FuzzyMethodResolver host = host(Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        // shader, indexed later and not required, now owns the name lib/Base.
        SyntheticLibraries index = libraryIndex(libraryJar("corelib", "lib/Base", libraryBase(null)),
                libraryJar("shader", "lib/Base", libraryBase(null)));

        String missing = new MixinLinkCheck(host, Map.of(), modBuiltOnLibrary()::get,
                RequiredLibraries.of(index, Set.of("corelib"))).firstMissing(readsRuleCodec(), null);

        assertEquals("lib/Base (not in this jar or in the required library mod corelib that Retromod read)", missing);
    }

    /** The mod's rule source, extending lib/Base from the library mod. */
    private static Map<String, byte[]> modBuiltOnLibrary() {
        return Map.of("mod/Rule", modRule("lib/Base", null));
    }

    /** The library's base class, naming {@code named} in a field when it is not null. */
    private static byte[] libraryBase(String named) {
        return libraryClass("lib/Base", "java/lang/Object", named);
    }

    /** A library class extending {@code superName}, naming {@code named} in a field when it is not null. */
    private static byte[] libraryClass(String name, String superName, String named) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        if (named != null) writer.visitField(Opcodes.ACC_PUBLIC, "value", "L" + named + ";", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** An index holding one library jar: the mod corelib, with {@code base} as lib/Base. */
    private SyntheticLibraries libraryIndex(byte[] base) throws Exception {
        return libraryIndex(libraryJar("corelib", "lib/Base", base));
    }

    /** An index holding {@code jars}. */
    private static SyntheticLibraries libraryIndex(Path... jars) {
        SyntheticLibraries index = SyntheticLibraries.create();
        for (Path jar : jars) index.add(jar);
        return index;
    }

    /** A library mod's jar: its fabric.mod.json naming {@code modId}, and the one class {@code className}. */
    private Path libraryJar(String modId, String className, byte[] bytes) throws Exception {
        Path jar = Files.createTempFile(dir, modId + "-", ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("fabric.mod.json"));
            out.write(("{\"schemaVersion\": 1, \"id\": \"" + modId + "\"}").getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new JarEntry(className + ".class"));
            out.write(bytes);
            out.closeEntry();
        }
        return jar;
    }

    /** TerraBlender's registry mixin reads its rule source's codec while the registry bootstraps. */
    private static ClassNode readsRuleCodec() {
        ClassNode mixin = new ClassNode();
        mixin.name = "mod/RegistryMixin";
        MethodNode lambda = new MethodNode(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "lambda$register$0", "()V", null, null);
        lambda.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, "mod/Rule", "CODEC", "Ljava/lang/Object;"));
        lambda.instructions.add(new InsnNode(Opcodes.POP));
        lambda.instructions.add(new InsnNode(Opcodes.RETURN));
        mixin.methods.add(lambda);
        return mixin;
    }

    /** A host whose only class is the new rule type, with {@code access}. */
    private FuzzyMethodResolver host(int access) throws Exception {
        Path jar = Files.createTempFile(dir, "host-", ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            ClassWriter writer = new ClassWriter(0);
            writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | access, NEW_RULE, null, "java/lang/Object", null);
            writer.visitEnd();
            out.putNextEntry(new JarEntry(NEW_RULE + ".class"));
            out.write(writer.toByteArray());
            out.closeEntry();
        }
        FuzzyMethodResolver host = new FuzzyMethodResolver();
        host.indexJar(jar);
        assertTrue(host.isIndexed());
        return host;
    }

    /** The mod's rule source as its jar holds it, extending {@code superName} or implementing {@code itf}. */
    private static byte[] modRule(String superName, String itf) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/Rule", null, superName == null ? "java/lang/Object" : superName,
                itf == null ? null : new String[]{itf});
        writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "CODEC", "Ljava/lang/Object;", null, null).visitEnd();
        writer.visitEnd();
        byte[] bytes = writer.toByteArray();
        assertEquals("mod/Rule", new ClassReader(bytes).getClassName());
        return bytes;
    }
}
