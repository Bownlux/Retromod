/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** An old Yarn mod's {@code @WrapOperation}, whose point resolves through its refmap, takes the grown call's layout on every path. */
class RefmapCallMirroringWiringTest {

    private static final String TARGET_VERSION = "26.4";
    private static final String CALLEE = "net/minecraft/test/RefmapCallee";
    private static final String OUTER = "net/minecraft/test/RefmapOuter";
    private static final String MIXIN = "com/example/mixin/WrapMixin";
    private static final String CONFIG_ENTRY = "wrap.mixins.json";
    private static final String REFMAP_ENTRY = "wrap-refmap.json";
    private static final String OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/Operation;";
    // Yarn source names, which only the refmap relates to the host; the host's call gained a trailing int.
    private static final String SOURCE_KEY = "Lnet/minecraft/yarn/SourceCallee;describe(Ljava/lang/String;)Ljava/lang/String;";
    private static final String OLD_CALL = "L" + CALLEE + ";describe(Ljava/lang/String;)Ljava/lang/String;";
    private static final String NEW_CALL = "L" + CALLEE + ";describe(Ljava/lang/String;I)Ljava/lang/String;";
    private static final String OLD_HANDLER = "(L" + CALLEE + ";Ljava/lang/String;" + OPERATION + ")Ljava/lang/String;";
    private static final String NEW_HANDLER = "(L" + CALLEE + ";Ljava/lang/String;I" + OPERATION + ")Ljava/lang/String;";

    @TempDir
    Path tempDir;

    private String savedTargetVersion;
    private Field fuzzyResolverField;
    private FuzzyMethodResolver savedFuzzyResolver;

    @BeforeEach
    void installHostIndex() throws Exception {
        savedTargetVersion = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = TARGET_VERSION;
        Path hostJar = tempDir.resolve("minecraft-host.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(hostJar))) {
            writeEntry(out, CALLEE + ".class", hostClass(CALLEE, "describe", "(Ljava/lang/String;I)Ljava/lang/String;"));
            writeEntry(out, OUTER + ".class", hostClass(OUTER, "run", "()V"));
        }
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(hostJar);
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        fuzzyResolverField = RetromodTransformer.class.getDeclaredField("fuzzyResolver");
        fuzzyResolverField.setAccessible(true);
        savedFuzzyResolver = (FuzzyMethodResolver) fuzzyResolverField.get(transformer);
        fuzzyResolverField.set(transformer, resolver);
    }

    @AfterEach
    void restoreTransformer() throws Exception {
        RetromodVersion.TARGET_MC_VERSION = savedTargetVersion;
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearJarClassBytesProvider();
        if (fuzzyResolverField != null) fuzzyResolverField.set(transformer, savedFuzzyResolver);
    }

    @Test
    @DisplayName("The Fabric runtime transform moves the refmap value and retypes the handler with it")
    void fabricRuntimeRetypesTheHandler() throws Exception {
        Path source = tempDir.resolve("wrap-fabric.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(source))) {
            writeEntry(out, "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"wrap_refmap\",\"version\":\"1.0.0\","
                    + "\"mixins\":[\"" + CONFIG_ENTRY + "\"],\"depends\":{\"fabricloader\":\"*\",\"minecraft\":\"1.20.1\"}}");
            writeFixture(out);
        }

        Path output = new FabricModTransformer(TARGET_VERSION).transformMod(source,
                Files.createDirectories(tempDir.resolve("fabric-out")));

        assertNotNull(output);
        assertRetyped(output);
    }

    @Test
    @DisplayName("The Forge runtime transform does the same for a Forge jar with a refmap")
    void forgeRuntimeRetypesTheHandler() throws Exception {
        Path source = tempDir.resolve("wrap-forge.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(source))) {
            writeEntry(out, "META-INF/mods.toml", "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n"
                    + "[[mods]]\nmodId=\"wrap_refmap\"\nversion=\"1.0.0\"\n");
            writeFixture(out);
        }

        Path output = new ForgeModTransformer(TARGET_VERSION).transformMod(source,
                Files.createDirectories(tempDir.resolve("forge-out")));

        assertNotNull(output);
        assertRetyped(output);
    }

    /** The handler gained the int before its Operation, builds two-element arrays, and the refmap names the grown call. */
    private static void assertRetyped(Path jar) throws Exception {
        ClassNode mixin = new ClassNode();
        new ClassReader(readEntry(jar, MIXIN + ".class")).accept(mixin, 0);
        MethodNode handler = mixin.methods.stream().filter(m -> m.name.equals("handler")).findFirst().orElseThrow();
        assertEquals(NEW_HANDLER, handler.desc, "the int the call gained goes before the Operation");
        assertEquals(SOURCE_KEY, atTarget(handler), "the annotation keeps the source name, the refmap key");
        assertEquals(List.of(3), arraySizes(handler), "Operation.call gets the receiver, the string and the int");
        String refmap = new String(readEntry(jar, REFMAP_ENTRY), StandardCharsets.UTF_8);
        assertEquals(NEW_CALL, JsonParser.parseString(refmap).getAsJsonObject().getAsJsonObject("mappings")
                .getAsJsonObject(MIXIN.replace('/', '.')).get(SOURCE_KEY).getAsString());
    }

    private static List<Integer> arraySizes(MethodNode handler) {
        List<Integer> sizes = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions) {
            if (!(insn instanceof TypeInsnNode type) || type.getOpcode() != Opcodes.ANEWARRAY) continue;
            AbstractInsnNode size = insn.getPrevious();
            sizes.add(size instanceof IntInsnNode push ? push.operand : size.getOpcode() - Opcodes.ICONST_0);
        }
        return sizes;
    }

    private static String atTarget(MethodNode handler) {
        List<AnnotationNode> annotations = handler.visibleAnnotations != null ? handler.visibleAnnotations : handler.invisibleAnnotations;
        for (AnnotationNode annotation : annotations) {
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if (!"at".equals(annotation.values.get(i))) continue;
                Object value = annotation.values.get(i + 1);
                AnnotationNode at = value instanceof List<?> list ? (AnnotationNode) list.get(0) : (AnnotationNode) value;
                for (int j = 0; j + 1 < at.values.size(); j += 2) if ("target".equals(at.values.get(j))) return (String) at.values.get(j + 1);
            }
        }
        throw new AssertionError("no @At target");
    }

    private static void writeFixture(JarOutputStream out) throws Exception {
        writeEntry(out, MIXIN + ".class", mixinClass());
        writeEntry(out, CONFIG_ENTRY, "{\"required\":true,\"package\":\"com.example.mixin\",\"refmap\":\"" + REFMAP_ENTRY
                + "\",\"mixins\":[\"WrapMixin\"]}");
        writeEntry(out, REFMAP_ENTRY, "{\"mappings\":{\"" + MIXIN.replace('/', '.') + "\":{\"" + SOURCE_KEY + "\":\"" + OLD_CALL
                + "\",\"run\":\"L" + OUTER + ";run()V\"}}}");
    }

    /** A Yarn mod's wrap of {@code describe} in {@code Outer.run}, handing the receiver and the string to Operation.call. */
    private static byte[] mixinClass() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor owners = mixin.visitArray("value");
        owners.visit(null, Type.getObjectType(OUTER));
        owners.visitEnd();
        mixin.visitEnd();
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE, "handler", OLD_HANDLER, null, null);
        AnnotationVisitor wrap = handler.visitAnnotation("Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;", true);
        AnnotationVisitor methods = wrap.visitArray("method");
        methods.visit(null, "run");
        methods.visitEnd();
        AnnotationVisitor ats = wrap.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", SOURCE_KEY);
        at.visitEnd();
        ats.visitEnd();
        wrap.visitEnd();
        handler.visitCode();
        handler.visitVarInsn(Opcodes.ALOAD, 3);
        handler.visitInsn(Opcodes.ICONST_2);
        handler.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        handler.visitInsn(Opcodes.DUP);
        handler.visitInsn(Opcodes.ICONST_0);
        handler.visitVarInsn(Opcodes.ALOAD, 1);
        handler.visitInsn(Opcodes.AASTORE);
        handler.visitInsn(Opcodes.DUP);
        handler.visitInsn(Opcodes.ICONST_1);
        handler.visitVarInsn(Opcodes.ALOAD, 2);
        handler.visitInsn(Opcodes.AASTORE);
        handler.visitMethodInsn(Opcodes.INVOKEINTERFACE, OPERATION.substring(1, OPERATION.length() - 1), "call",
                "([Ljava/lang/Object;)Ljava/lang/Object;", true);
        handler.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
        handler.visitInsn(Opcodes.ARETURN);
        handler.visitMaxs(0, 0);
        handler.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] hostClass(String name, String method, String desc) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor body = writer.visitMethod(Opcodes.ACC_PUBLIC, method, desc, null, null);
        body.visitCode();
        body.visitInsn(Opcodes.ACONST_NULL);
        body.visitInsn(Type.getReturnType(desc).getSort() == Type.VOID ? Opcodes.RETURN : Opcodes.ARETURN);
        body.visitMaxs(1, 4);
        body.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void writeEntry(JarOutputStream out, String name, String content) throws Exception {
        writeEntry(out, name, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeEntry(JarOutputStream out, String name, byte[] content) throws Exception {
        out.putNextEntry(new JarEntry(name));
        out.write(content);
        out.closeEntry();
    }

    private static byte[] readEntry(Path jar, String name) throws Exception {
        try (JarFile archive = new JarFile(jar.toFile())) {
            JarEntry entry = archive.getJarEntry(name);
            return entry == null ? null : archive.getInputStream(entry).readAllBytes();
        }
    }
}
