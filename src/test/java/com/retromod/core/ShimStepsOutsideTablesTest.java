/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import com.retromod.mixin.MixinCompatibilityTransformer;
import com.retromod.shim.ShimRegistration;
import com.retromod.shim.forge.Forge1122LifecycleSynthetics;
import com.retromod.shim.forge.ModConstructorHooks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Registries an old step fills outside the main tables also reach only the mods whose own chain holds that step. */
class ShimStepsOutsideTablesTest {

    private static final String BASE = "net/minecraft/probe/Base";
    private static final String SUB = "probe/Sub";
    private static final String OLD_PATHS = "net/minecraftforge/probe/Paths";
    private static final String NEW_PATHS = "net/neoforged/probe/Paths";

    private final RetromodTransformer t = RetromodTransformer.getInstance();

    @AfterEach
    void reset() {
        t.clearRedirectsForTesting();
        t.setJarClassBytesProvider(null);
        t.setModSourceVersion(null);
    }

    @Test
    void anInheritedFieldAccessorFromAnOldStepLeavesANewerModsReadAlone() {
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> r.registerInheritedFieldAccessorRedirect(
                BASE, "value", "I", "getValue", "()I", null, null)), t);
        // The jar's own subclass proves the access through it reads the host's field.
        byte[] sub = emptyClass(SUB, BASE);
        t.setJarClassBytesProvider(name -> SUB.equals(name) ? sub : null);

        assertEquals("GETFIELD value", fieldReadAs("26.3"), "a 26.3 mod's chain starts after 26.1");
        assertEquals("CALL getValue", fieldReadAs("1.21.1"), "a 1.21.1 mod crosses the 26.1 step");
        assertEquals("CALL getValue", fieldReadAs(null), "a mod whose version is unknown keeps every shim");
    }

    @Test
    void aConstructorHookFromAnOldStepPlansNothingForANewerMod() {
        ModConstructorHooks.JarPlan plan = (modClass, modId) -> List.of(new ModConstructorHooks.Call(
                ModConstructorHooks.Position.TAIL, "probe/Hooks", "install", "()V", List.of()));
        ShimRegistration.register(step("neoforge", "1.21.11", "26.1",
                r -> ModConstructorHooks.register(r, "probe-hook", (classes, modIds) -> plan)), t);
        List<byte[]> jar = List.of(modClass());

        assertNull(withVersion("26.3", () -> ModConstructorHooks.forJar(t, jar)),
                "the CLI never registers the 26.1 step's hook for a 26.3 mod");
        assertNotNull(withVersion("1.21.1", () -> ModConstructorHooks.forJar(t, jar)));
        assertNotNull(withVersion(null, () -> ModConstructorHooks.forJar(t, jar)));
    }

    @Test
    void theForge1122UpgradeRunsOnlyForAModWhoseChainHoldsTheForge1122Step() {
        ShimRegistration.register(step("forge", "1.12.2", "1.13.2", Forge1122LifecycleSynthetics::register), t);
        byte[] legacyMod = legacyModClass();

        assertTrue(Arrays.equals(legacyMod, withVersion("26.3", () ->
                Forge1122LifecycleSynthetics.upgradeLegacyModClass(legacyMod))),
                "a 26.3 mod's classes never pass through the 1.12 upgrade");
        assertFalse(Arrays.equals(legacyMod, withVersion("1.12.2", () ->
                Forge1122LifecycleSynthetics.upgradeLegacyModClass(legacyMod))),
                "a 1.12.2 mod's @Mod still takes its modern shape");
    }

    @Test
    void aForge1122JarWithAStaleNewerModsTomlStillTakesTheForge1122Step(@TempDir Path dir) throws IOException {
        ShimRegistration.register(step("forge", "1.12.2", "1.13.2", Forge1122LifecycleSynthetics::register), t);
        byte[] legacyMod = legacyModClass();
        // mcmod.info says 1.12.2; a mods.toml copied from a later template says 1.16.5.
        Path stale = modJar(dir.resolve("stale.jar"), "[{\"modid\": \"probe\", \"mcversion\": \"1.12.2\"}]");
        Path modern = modJar(dir.resolve("modern.jar"), null);

        assertEquals(Forge1122LifecycleSynthetics.PRE_EVENT,
                withJar("1.16.5", stale, () -> t.classRedirectForCurrentMod(OLD_PRE)),
                "the 1.12 lifecycle event still moves onto its stand-in");
        assertTrue(withJar("1.16.5", stale, () -> t.isPostProcessEnabled(Forge1122LifecycleSynthetics.FLAG)));
        assertFalse(Arrays.equals(legacyMod, withJar("1.16.5", stale, () ->
                Forge1122LifecycleSynthetics.upgradeLegacyModClass(legacyMod))),
                "its @Mod still takes its modern shape, as the game gave it before steps were followed");
        assertEquals(OLD_PRE, withJar("1.16.5", modern, () -> t.classRedirectForCurrentMod(OLD_PRE)),
                "a jar the same toml describes without 1.12 signs is a 1.16.5 mod");
    }

    @Test
    void aMixinSelectorFollowsOnlyTheRedirectsOfTheModsOwnChain() {
        ShimRegistration.register(step("fabric", "1.21.1", "1.21.2", r -> r.registerMethodRedirect(
                "net/minecraft/class_99999101", "method_99999101", "()V",
                "net/minecraft/class_99999101", "renamedByOldStep", "()V", false)), t);
        // Built once before any mod, as the Forge path builds it, then used for each mod in turn.
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);
        byte[] mixin = invokerMixin("method_99999101");

        assertEquals("method_99999101", withVersion("26.3", () -> invokerValue(mixins.transformMixinClass(mixin))));
        assertEquals("renamedByOldStep", withVersion("1.21.1", () -> invokerValue(mixins.transformMixinClass(mixin))));
        assertEquals("method_99999101", withVersion("26.3", () -> invokerValue(mixins.transformMixinClass(mixin))),
                "the tables a 1.21.1 mod read are rebuilt for the next mod");
    }

    @Test
    void aReflectionStringFollowsOnlyTheClassMovesOfTheModsOwnChain() {
        ShimRegistration.register(step("neoforge", "1.20.4", "1.20.5", r -> r.registerClassRedirect(OLD_PATHS, NEW_PATHS)), t);

        assertEquals(OLD_PATHS.replace('/', '.'), forNameArgumentAs("26.3"),
                "a 26.3 mod's own branch for the old loader keeps its probe");
        assertEquals(NEW_PATHS.replace('/', '.'), forNameArgumentAs("1.20.1"));
    }

    @Test
    void embeddedCodeTakesOnlyTheClassMovesOfTheModsOwnChain() {
        ShimRegistration.register(step("neoforge", "1.20.4", "1.20.5", r -> r.registerClassRedirect(OLD_PATHS, NEW_PATHS)), t);

        assertNull(withVersion("26.3", () -> t.getClassRedirectsForHostCode().get(OLD_PATHS)));
        assertEquals(NEW_PATHS, withVersion("1.20.1", () -> t.getClassRedirectsForHostCode().get(OLD_PATHS)));
        assertEquals(NEW_PATHS, withVersion(null, () -> t.getClassRedirectsForHostCode().get(OLD_PATHS)));
    }

    @Test
    void embeddedCodeTakesOnlyTheHostCodeRedirectsOfTheModsOwnChain() {
        ShimRegistration.register(step("fabric", "1.21.11", "26.1", r -> r.registerAlsoForHostCode(() ->
                r.registerMethodRedirect(HOST_OWNER, "old", "()V", HOST_OWNER, "renamed", "()V"))), t);
        t.registerSyntheticClass(HELPER, helperCalling("old"));

        assertEquals("old", hostCallInHelperAs("26.3"), "a 26.3 mod's chain starts after 26.1");
        assertEquals("renamed", hostCallInHelperAs("1.21.1"));
        assertEquals("old", hostCallInHelperAs("26.3"), "the rewrite one mod embedded is not kept for the next");
    }

    // ---- fixtures ----

    private static final String HOST_OWNER = "net/minecraft/probe/Host";
    private static final String HELPER = "com/retromod/probe/Helper";

    /** The host method Retromod's helper calls, as the helper is embedded into a mod of {@code version}. */
    private String hostCallInHelperAs(String version) {
        byte[] embedded = withVersion(version, () -> t.getSyntheticClassesForHost().get(HELPER));
        for (AbstractInsnNode insn : method(embedded, "call").instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(HOST_OWNER)) return call.name;
        }
        throw new AssertionError("the helper lost its host call");
    }

    /** A Retromod helper whose static {@code call()} calls {@code Host.<name>()}. */
    private static byte[] helperCalling(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, HELPER, null, "java/lang/Object", null);
        MethodVisitor call = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call", "()V", null, null);
        call.visitCode();
        call.visitMethodInsn(Opcodes.INVOKESTATIC, HOST_OWNER, name, "()V", false);
        call.visitInsn(Opcodes.RETURN);
        call.visitMaxs(0, 0);
        call.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final String OLD_PRE = "net/minecraftforge/fml/common/event/FMLPreInitializationEvent";

    private <T> T withJar(String version, Path jar, Supplier<T> action) {
        t.setModSourceVersion(version);
        t.setModSourceJar(jar);
        try {
            return action.get();
        } finally {
            t.setModSourceVersion(null);
        }
    }

    /** A Forge jar whose mods.toml declares 1.16.5, with {@code mcmodInfo} beside it when not null. */
    private static Path modJar(Path jar, String mcmodInfo) throws IOException {
        String toml = "modLoader=\"javafml\"\nloaderVersion=\"[36,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"probe\"\n"
                + "[[dependencies.probe]]\nmodId=\"minecraft\"\nmandatory=true\nversionRange=\"[1.16.5]\"\n";
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream zip = new JarOutputStream(out)) {
            zip.putNextEntry(new JarEntry("META-INF/mods.toml"));
            zip.write(toml.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            if (mcmodInfo != null) {
                zip.putNextEntry(new JarEntry("mcmod.info"));
                zip.write(mcmodInfo.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return jar;
    }

    private <T> T withVersion(String version, Supplier<T> action) {
        t.setModSourceVersion(version);
        try {
            return action.get();
        } finally {
            t.setModSourceVersion(null);
        }
    }

    /** How {@code probe/Reader.read(Sub)} reads {@code sub.value} once transformed as a mod of {@code version}. */
    private String fieldReadAs(String version) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/Reader", null, "java/lang/Object", null);
        MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "(L" + SUB + ";)I", null, null);
        read.visitCode();
        read.visitVarInsn(Opcodes.ALOAD, 0);
        read.visitFieldInsn(Opcodes.GETFIELD, SUB, "value", "I");
        read.visitInsn(Opcodes.IRETURN);
        read.visitMaxs(0, 0);
        read.visitEnd();
        cw.visitEnd();
        byte[] out = withVersion(version, () -> t.transformClass(cw.toByteArray(), "probe/Reader"));
        for (AbstractInsnNode insn : method(out, "read").instructions) {
            if (insn instanceof FieldInsnNode field && field.name.equals("value")) return "GETFIELD value";
            if (insn instanceof MethodInsnNode call && call.name.equals("getValue")) return "CALL getValue";
        }
        throw new AssertionError("the read is gone");
    }

    /** The class name {@code probe/Prober} passes to {@code Class.forName} once transformed as a mod of {@code version}. */
    private String forNameArgumentAs(String version) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/Prober", null, "java/lang/Object", null);
        MethodVisitor probe = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "probe", "()Ljava/lang/Class;",
                null, new String[] {"java/lang/ClassNotFoundException"});
        probe.visitCode();
        probe.visitLdcInsn(OLD_PATHS.replace('/', '.'));
        probe.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Class", "forName",
                "(Ljava/lang/String;)Ljava/lang/Class;", false);
        probe.visitInsn(Opcodes.ARETURN);
        probe.visitMaxs(0, 0);
        probe.visitEnd();
        cw.visitEnd();
        byte[] out = withVersion(version, () -> t.transformClass(cw.toByteArray(), "probe/Prober"));
        for (AbstractInsnNode insn : method(out, "probe").instructions) {
            if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String name) return name;
        }
        throw new AssertionError("the probe lost its name");
    }

    private static MethodNode method(byte[] classBytes, String name) {
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static byte[] emptyClass(String name, String superName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A NeoForge {@code @Mod("probe")} class. */
    private static byte[] modClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/ProbeMod", null, "java/lang/Object", null);
        AnnotationVisitor mod = cw.visitAnnotation("Lnet/neoforged/fml/common/Mod;", true);
        mod.visit("value", "probe");
        mod.visitEnd();
        constructor(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A 1.12.2 {@code @Mod(modid = "probe")} class, the shape the upgrade rewrites. */
    private static byte[] legacyModClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/LegacyMod", null, "java/lang/Object", null);
        AnnotationVisitor mod = cw.visitAnnotation("Lnet/minecraftforge/fml/common/Mod;", true);
        mod.visit("modid", "probe");
        mod.visit("name", "Probe");
        mod.visitEnd();
        constructor(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void constructor(ClassWriter cw) {
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    /** A mixin interface with one {@code @Invoker(value = target)} method. */
    private static byte[] invokerMixin(String target) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                "probe/ProbeInvoker", null, "java/lang/Object", null);
        cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false).visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "call", "()V", null, null);
        AnnotationVisitor invoker = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/gen/Invoker;", false);
        invoker.visit("value", target);
        invoker.visitEnd();
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static String invokerValue(byte[] mixin) {
        for (AnnotationNode annotation : List.of(method(mixin, "call").invisibleAnnotations.toArray(new AnnotationNode[0]))) {
            if (!annotation.desc.equals("Lorg/spongepowered/asm/mixin/gen/Invoker;")) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if ("value".equals(annotation.values.get(i))) return String.valueOf(annotation.values.get(i + 1));
            }
        }
        throw new AssertionError("the invoker lost its value");
    }

    private static VersionShim step(String loader, String source, String target, Consumer<RetromodTransformer> body) {
        return new VersionShim() {
            @Override public String getShimName() { return loader + " " + source + " to " + target; }
            @Override public String getSourceVersion() { return source; }
            @Override public String getTargetVersion() { return target; }
            @Override public String getModLoaderType() { return loader; }
            @Override public void registerRedirects(RetromodTransformer transformer) { body.accept(transformer); }
        };
    }
}
