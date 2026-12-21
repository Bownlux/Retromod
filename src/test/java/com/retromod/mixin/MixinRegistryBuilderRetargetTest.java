/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.mapping.IntermediaryToMojangMapper;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TerraBlender's registry bootstrap mixin moves onto 26.4's registry builder and stays as it was on 26.3. */
class MixinRegistryBuilderRetargetTest {

    private static final String REGISTRIES = MixinRegistryBuilderRetarget.REGISTRIES;
    private static final String BUILDER = MixinRegistryBuilderRetarget.BUILDER;
    private static final String OLD = MixinRegistryBuilderRetarget.OLD_BOOTSTRAP;
    private static final String NEW = MixinRegistryBuilderRetarget.NEW_BOOTSTRAP;
    private static final String MIXIN = "terrablender/mixin/MixinBuiltInRegistries";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String REGISTRY = "net/minecraft/core/Registry";
    private static final String WRITABLE = "net/minecraft/core/WritableRegistry";
    private static final String CIR = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final String OLD_SELECTOR = "registerSimple(" + KEY + "L" + OLD + ";)L" + REGISTRY + ";";
    private static final String OLD_INTERNAL = "(" + KEY + "L" + WRITABLE + ";L" + OLD + ";)L" + WRITABLE + ";";
    private static final String LIFECYCLE_DESC = "(" + KEY + "Lcom/mojang/serialization/Lifecycle;L" + OLD + ";)L" + REGISTRY + ";";
    private static final String REGISTRY_KEYS = "net/minecraft/core/registries/Registries";
    private static final String MAPPED = "net/minecraft/core/MappedRegistry";
    private static final String MATERIAL_RULE = "net/minecraft/world/level/levelgen/material/rule/MaterialRule";
    private static final String RULE_SOURCE = "terrablender/worldgen/surface/NamespacedSurfaceRuleSource";
    private static final String HANDLER_DESC = "(" + KEY + "L" + NEW + ";L" + CIR + ";)V";

    @TempDir
    Path tempDir;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    void movesTheBootstrapHandlerOntoTheBuilderOn264() throws Exception {
        byte[] out = retarget(terraBlenderMixin(false), host264());
        ClassNode mixin = read(out);

        assertEquals(List.of(BUILDER), MixinMaterialRuleRepair.targets(mixin));
        MethodNode handler = method(mixin, "registerSimple", "(" + KEY + "L" + NEW + ";L" + CIR + ";)V");
        assertEquals(0, handler.access & Opcodes.ACC_STATIC, "the builder's registerSimple is an instance method");
        assertEquals(List.of(MixinRegistryBuilderRetarget.REGISTER_SIMPLE.replace("(", "registerSimple(")),
                MixinMaterialRuleRepair.selectors(MixinMaterialRuleRepair.annotation(handler,
                        "Lorg/spongepowered/asm/mixin/injection/Inject;")));
        MethodNode shadow = method(mixin, "internalRegister", MixinRegistryBuilderRetarget.INTERNAL_REGISTER);
        assertEquals(0, shadow.access & Opcodes.ACC_STATIC);
        MethodInsnNode call = call(handler, "internalRegister");
        assertEquals(Opcodes.INVOKESPECIAL, call.getOpcode(), "the private shadow is called on this");
        // The old lambda body runs as the builder's bootstrap, which returns nothing.
        InvokeDynamicInsnNode indy = indy(handler);
        assertEquals(Type.getMethodType(MixinRegistryBuilderRetarget.NEW_RUN), indy.bsmArgs[0]);
        assertEquals(Type.getMethodType(MixinRegistryBuilderRetarget.NEW_RUN), indy.bsmArgs[2]);
        MethodNode lambda = method(mixin, "lambda$registerSimple$0", "(L" + NEW + ";L" + REGISTRY + ";)Ljava/lang/Object;");
        MethodInsnNode run = call(lambda, "run");
        assertEquals(MixinRegistryBuilderRetarget.NEW_RUN, run.desc);
        assertEquals(Opcodes.CHECKCAST, run.getPrevious().getOpcode());
        assertEquals(Opcodes.ACONST_NULL, run.getNext().getOpcode());
        verifies(mixin);
    }

    @Test
    void rebuildsThe1201LifecycleOverloadOnTheBuilder() throws Exception {
        ClassNode mixin = read(retarget(terraBlenderMixin(true), host264()));

        MethodNode overload = method(mixin, "registerSimple", LIFECYCLE_DESC.replace(OLD, NEW));
        assertNotNull(MixinMaterialRuleRepair.annotation(overload, "Lorg/spongepowered/asm/mixin/Unique;"));
        assertEquals(Opcodes.ACC_PRIVATE, overload.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC));
        assertEquals("internalRegister", call(overload, "internalRegister").name);
        MethodNode internal = method(mixin, "internalRegister", MixinRegistryBuilderRetarget.INTERNAL_REGISTER);
        assertNotNull(MixinMaterialRuleRepair.annotation(internal, "Lorg/spongepowered/asm/mixin/Shadow;"));
        assertEquals(0, internal.access & Opcodes.ACC_STATIC);
        MethodNode handler = method(mixin, "registerSimple", "(" + KEY + "L" + NEW + ";L" + CIR + ";)V");
        assertEquals(Opcodes.INVOKESPECIAL, call(handler, "registerSimple").getOpcode());
        verifies(mixin);
    }

    @Test
    void thePostRemapPipelineMovesItOnTheIndexedHost() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformerFor(jar264()));
        ClassNode out = read(mixins.applyPostRemapRepairs(terraBlenderMixin(false)));

        assertEquals(List.of(BUILDER), MixinMaterialRuleRepair.targets(out), "no later repair or gate takes the move back");
        assertEquals(0, method(out, "registerSimple", "(" + KEY + "L" + NEW + ";L" + CIR + ";)V").access & Opcodes.ACC_STATIC);
    }

    @Test
    void leavesTheMixinAloneOn263() throws Exception {
        byte[] in = terraBlenderMixin(false);
        assertSame(in, retarget(in, host263()));
    }

    @Test
    void movesAMixinWhoseLambdaReadsAModClassThatLinksOn264() throws Exception {
        byte[] in = terraBlenderMixin(false, readsRuleSourceCodec());
        Map<String, byte[]> jar = Map.of(RULE_SOURCE, modClass(RULE_SOURCE, "java/lang/Record", MATERIAL_RULE));

        ClassNode mixin = read(MixinRegistryBuilderRetarget.apply(in, host264(), Map.of(), jar::get));
        assertEquals(List.of(BUILDER), MixinMaterialRuleRepair.targets(mixin), "TerraBlender's rule source links on 26.4");
    }

    @Test
    void leavesTheMixinAloneWhenAClassItLoadsStillImplementsTheOldBootstrap() throws Exception {
        // The moved handler runs in Bootstrap, where an inner class on the removed bootstrap type would stop the game.
        String inner = MIXIN + "$1";
        byte[] in = terraBlenderMixin(false, lambda -> {
            lambda.visitTypeInsn(Opcodes.NEW, inner);
            lambda.visitInsn(Opcodes.DUP);
            lambda.visitMethodInsn(Opcodes.INVOKESPECIAL, inner, "<init>", "()V", false);
            lambda.visitInsn(Opcodes.POP);
        });
        Map<String, byte[]> jar = Map.of(inner, modClass(inner, "java/lang/Object", OLD));

        assertSame(in, MixinRegistryBuilderRetarget.apply(in, host264(), Map.of(), jar::get));
    }

    @Test
    void leavesTheMixinAloneWhenTheHostLacksWhatTheHandlerReads() throws Exception {
        byte[] in = terraBlenderMixin(false);
        assertSame(in, retarget(in, index("host264-no-keys.jar", builderClasses(false))),
                "without Registries.MATERIAL_RULE_TYPE the moved handler would fail in Bootstrap");
    }

    @Test
    void aFabric1201MixinTakesTheShimChainAndTheRemapOntoTheBuilder() throws Exception {
        RetromodTransformer t = fabricChainFrom1201(jar264());
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);
        // TerraBlender 1.20.1 as shipped: intermediary names, with its selector in Mojang names for the refmap.
        byte[] shipped = intermediary(terraBlenderMixin(true));
        byte[] remapped = t.transformClass(mixins.transformMixinClass(shipped), MIXIN);
        ClassNode mixin = read(mixins.applyPostRemapRepairs(remapped));

        assertEquals(List.of(BUILDER), MixinMaterialRuleRepair.targets(mixin));
        MethodNode overload = method(mixin, "registerSimple", LIFECYCLE_DESC.replace(OLD, NEW));
        assertNotNull(MixinMaterialRuleRepair.annotation(overload, "Lorg/spongepowered/asm/mixin/Unique;"),
                "the shadow of the removed lifecycle overload, method_47477, is rebuilt on the builder");
        assertEquals(0, overload.access & Opcodes.ACC_STATIC);
        MethodNode handler = method(mixin, "registerSimple", HANDLER_DESC);
        assertEquals(0, handler.access & Opcodes.ACC_STATIC);
        assertEquals(Opcodes.INVOKESPECIAL, call(handler, "registerSimple").getOpcode());
        verifies(mixin);
    }

    // ---- stand-ins ---------------------------------------------------------------------------

    /** TerraBlender 26.3's mixin: a static head handler that registers its rule type through the static internalRegister. */
    private static byte[] terraBlenderMixin(boolean lifecycleShadow) {
        return terraBlenderMixin(lifecycleShadow, lambda -> { });
    }

    /** The same mixin, with {@code lambdaStart} first in the bootstrap lambda's body. */
    private static byte[] terraBlenderMixin(boolean lifecycleShadow, Consumer<MethodVisitor> lambdaStart) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                return "java/lang/Object";
            }
        };
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_SUPER, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor target = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = target.visitArray("value");
        targets.visit(null, Type.getObjectType(REGISTRIES));
        targets.visitEnd();
        target.visitEnd();
        cw.visitInnerClass(OLD, REGISTRIES, "RegistryBootstrap", Opcodes.ACC_STATIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);

        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        String shadowName = lifecycleShadow ? "registerSimple" : "internalRegister";
        String shadowDesc = lifecycleShadow ? LIFECYCLE_DESC : OLD_INTERNAL;
        MethodVisitor shadow = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, shadowName, shadowDesc, null, null);
        shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd();
        shadow.visitInsn(Opcodes.ACONST_NULL);
        shadow.visitInsn(Opcodes.ARETURN);
        shadow.visitMaxs(0, 0);
        shadow.visitEnd();

        MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "registerSimple",
                "(" + KEY + "L" + OLD + ";L" + CIR + ";)V", null, null);
        AnnotationVisitor inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, OLD_SELECTOR);
        method.visitEnd();
        AnnotationVisitor at = inject.visitArray("at");
        AnnotationVisitor head = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        head.visit("value", "HEAD");
        head.visitEnd();
        at.visitEnd();
        inject.visit("cancellable", true);
        inject.visitEnd();
        Label skip = new Label();
        handler.visitVarInsn(Opcodes.ALOAD, 0);
        handler.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/core/registries/Registries", "MATERIAL_RULE_TYPE", KEY);
        handler.visitJumpInsn(Opcodes.IF_ACMPNE, skip);
        handler.visitVarInsn(Opcodes.ALOAD, 2);
        handler.visitVarInsn(Opcodes.ALOAD, 0);
        if (lifecycleShadow) {
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, "com/mojang/serialization/Lifecycle", "stable",
                    "()Lcom/mojang/serialization/Lifecycle;", false);
        } else {
            handler.visitTypeInsn(Opcodes.NEW, "net/minecraft/core/MappedRegistry");
            handler.visitInsn(Opcodes.DUP);
            handler.visitVarInsn(Opcodes.ALOAD, 0);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, "com/mojang/serialization/Lifecycle", "stable",
                    "()Lcom/mojang/serialization/Lifecycle;", false);
            handler.visitInsn(Opcodes.ICONST_0);
            handler.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/core/MappedRegistry", "<init>",
                    "(" + KEY + "Lcom/mojang/serialization/Lifecycle;Z)V", false);
        }
        handler.visitVarInsn(Opcodes.ALOAD, 1);
        handler.visitInvokeDynamicInsn("run", "(L" + OLD + ";)L" + OLD + ";",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;", false),
                Type.getMethodType(MixinRegistryBuilderRetarget.OLD_RUN),
                new Handle(Opcodes.H_INVOKESTATIC, MIXIN, "lambda$registerSimple$0",
                        "(L" + OLD + ";L" + REGISTRY + ";)Ljava/lang/Object;", false),
                Type.getMethodType(MixinRegistryBuilderRetarget.OLD_RUN));
        handler.visitMethodInsn(Opcodes.INVOKESTATIC, MIXIN, shadowName, shadowDesc, false);
        handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CIR, "setReturnValue", "(Ljava/lang/Object;)V", false);
        handler.visitLabel(skip);
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(0, 0);
        handler.visitEnd();

        MethodVisitor lambda = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                "lambda$registerSimple$0", "(L" + OLD + ";L" + REGISTRY + ";)Ljava/lang/Object;", null, null);
        lambdaStart.accept(lambda);
        lambda.visitVarInsn(Opcodes.ALOAD, 0);
        lambda.visitVarInsn(Opcodes.ALOAD, 1);
        lambda.visitMethodInsn(Opcodes.INVOKEINTERFACE, OLD, "run", MixinRegistryBuilderRetarget.OLD_RUN, true);
        lambda.visitInsn(Opcodes.POP);
        lambda.visitVarInsn(Opcodes.ALOAD, 1);
        lambda.visitInsn(Opcodes.ARETURN);
        lambda.visitMaxs(0, 0);
        lambda.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** 26.4: the static helpers are gone and the builder owns them as instance methods. */
    private Path jar264() throws IOException {
        return writeJar("host264.jar", builderClasses(true));
    }

    /** The 26.4 classes the moved mixin uses, with or without the registry keys its handler compares against. */
    private static ClassWriter[] builderClasses(boolean withKeys) {
        ClassWriter registries = classWriter(REGISTRIES, 0);
        staticMethod(registries, "bootStrap", "()V");
        ClassWriter builder = classWriter(BUILDER, 0);
        instanceMethod(builder, Opcodes.ACC_PUBLIC, "registerSimple", MixinRegistryBuilderRetarget.REGISTER_SIMPLE);
        instanceMethod(builder, Opcodes.ACC_PRIVATE, "internalRegister", MixinRegistryBuilderRetarget.INTERNAL_REGISTER);
        ClassWriter bootstrap = classWriter(NEW, Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        bootstrap.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "run", MixinRegistryBuilderRetarget.NEW_RUN, null, null).visitEnd();
        ClassWriter keys = classWriter(REGISTRY_KEYS, 0);
        if (withKeys) {
            for (String name : new String[] {"MATERIAL_RULE", "MATERIAL_RULE_TYPE"}) {
                keys.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, name, KEY, null, null).visitEnd();
            }
        }
        ClassWriter mapped = classWriter(MAPPED, 0);
        instanceMethod(mapped, Opcodes.ACC_PUBLIC, "<init>", "(" + KEY + "Lcom/mojang/serialization/Lifecycle;Z)V");
        return new ClassWriter[] {registries, builder, bootstrap, keys, mapped, classWriter("net/minecraft/resources/ResourceKey", 0),
                classWriter(REGISTRY, Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT),
                classWriter(WRITABLE, Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT),
                classWriter(MATERIAL_RULE, Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT)};
    }

    // TerraBlender's lambda reads its rule source's codec, which loads that class of the mod.
    private static Consumer<MethodVisitor> readsRuleSourceCodec() {
        return lambda -> {
            lambda.visitFieldInsn(Opcodes.GETSTATIC, RULE_SOURCE, "CODEC", "Lcom/mojang/serialization/MapCodec;");
            lambda.visitInsn(Opcodes.POP);
        };
    }

    private static byte[] modClass(String name, String superName, String iface) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_FINAL, name, null, superName, new String[] {iface});
        writer.visitEnd();
        return writer.toByteArray();
    }

    /** The Mojang-named stand-in as Loom ships it for 1.20.1: intermediary names everywhere but the selector text. */
    private static byte[] intermediary(byte[] mojang) {
        Map<String, String> names = Map.of(
                REGISTRIES, "net/minecraft/class_7923",
                OLD, "net/minecraft/class_7923$class_6889",
                REGISTRY_KEYS, "net/minecraft/class_7924",
                REGISTRY_KEYS + ".MATERIAL_RULE_TYPE", "field_41205",
                "net/minecraft/resources/ResourceKey", "net/minecraft/class_5321",
                REGISTRY, "net/minecraft/class_2378",
                MIXIN + ".registerSimple" + LIFECYCLE_DESC, "method_47477");
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(mojang).accept(new ClassRemapper(writer, new SimpleRemapper(names)), 0);
        return writer.toByteArray();
    }

    /** A transformer with the shim chain a 1.20.1 Fabric mod takes to 26.4, as the CLI and the game register it. */
    private static RetromodTransformer fabricChainFrom1201(Path host) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = transformerFor(host);
        IntermediaryToMojangMapper.applyTo(t);
        ShimRegistry registry = new ShimRegistry();
        ServiceLoader.load(VersionShim.class).forEach(registry::register);
        for (VersionShim shim : registry.findShimChain("fabric", "1.20.1", "26.4")) shim.registerRedirects(t);
        t.setModSourceVersion("1.20.1");
        return t;
    }

    private static byte[] retarget(byte[] mixin, FuzzyMethodResolver host) {
        Function<String, byte[]> noJar = name -> null;
        return MixinRegistryBuilderRetarget.apply(mixin, host, Map.of(), noJar);
    }

    /** 26.3: the static helpers on BuiltInRegistries take its own bootstrap type. */
    private FuzzyMethodResolver host263() throws IOException {
        ClassWriter registries = classWriter(REGISTRIES, 0);
        staticMethod(registries, "registerSimple", "(" + KEY + "L" + OLD + ";)L" + REGISTRY + ";");
        staticMethod(registries, "internalRegister", OLD_INTERNAL);
        ClassWriter bootstrap = classWriter(OLD, Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT);
        return index("host263.jar", registries, bootstrap);
    }

    private FuzzyMethodResolver host264() throws IOException {
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(jar264());
        return resolver;
    }

    private FuzzyMethodResolver index(String name, ClassWriter... classes) throws IOException {
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(writeJar(name, classes));
        return resolver;
    }

    private Path writeJar(String name, ClassWriter... classes) throws IOException {
        Path jar = tempDir.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (ClassWriter writer : classes) {
                byte[] bytes = writer.toByteArray();
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** A transformer of its own whose host index is this jar, as the CLI and the runtime build one. */
    private static com.retromod.core.RetromodTransformer transformerFor(Path jar) throws Exception {
        java.lang.reflect.Constructor<com.retromod.core.RetromodTransformer> constructor =
                com.retromod.core.RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        com.retromod.core.RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(jar);
        return transformer;
    }

    private static ClassWriter classWriter(String name, int extra) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | extra, name, null, "java/lang/Object", null);
        return writer;
    }

    private static void staticMethod(ClassWriter writer, String name, String desc) {
        writer.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE, name, desc, null, null).visitEnd();
    }

    private static void instanceMethod(ClassWriter writer, int access, String name, String desc) {
        writer.visitMethod(access | Opcodes.ACC_NATIVE, name, desc, null, null).visitEnd();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        throw new AssertionError("no " + name + desc + " in " + node.name);
    }

    private static MethodInsnNode call(MethodNode method, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals(name)) return call;
        }
        throw new AssertionError("no call to " + name + " in " + method.name);
    }

    private static InvokeDynamicInsnNode indy(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof InvokeDynamicInsnNode indy) return indy;
        }
        throw new AssertionError("no lambda in " + method.name);
    }

    /** Every method passes ASM's basic verifier, so the slot shift and the spilled arguments line up. */
    private static void verifies(ClassNode mixin) throws Exception {
        for (MethodNode method : mixin.methods) {
            if (method.instructions.size() == 0) continue;
            new Analyzer<>(new BasicVerifier()).analyze(mixin.name, method);
        }
        assertTrue(mixin.innerClasses.stream().anyMatch(inner -> inner.name.equals(NEW) && inner.outerName.equals(BUILDER)));
    }
}
