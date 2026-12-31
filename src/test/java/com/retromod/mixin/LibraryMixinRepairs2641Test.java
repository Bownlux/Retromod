/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.ModVersionDetector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.util.McReflect;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/** Library mixins built for 26.1 that Mixin refused on 26.4.1 name real 26.4.1 members in a layout Mixin accepts once translated. */
class LibraryMixinRepairs2641Test {

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development", "Minecraft", "RetroMod",
            ".retromod-work", "poc-changedb");
    private static final Path CLIENT = WORK.resolve("jars/client-26.4.1.jar");
    private static final Path FABRIC_API = WORK.resolve("jars/fapi-0.170.0+26.4.1");
    private static final Path LOADER = WORK.resolve("srv2641/lib/fabric-loader-0.20.1.jar");
    private static final String CALLBACK = "org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String CALLBACK_RETURNABLE = "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable";
    private static final List<String> INJECTORS = List.of("Lorg/spongepowered/asm/mixin/injection/Inject;",
            "Lorg/spongepowered/asm/mixin/injection/Redirect;", "Lorg/spongepowered/asm/mixin/injection/ModifyArg;",
            "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;", "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;",
            "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;");

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();
    private Field indexField;
    private FuzzyMethodResolver savedIndex;

    @TempDir
    Path dir;

    @BeforeEach
    void saveIndex() throws Exception {
        indexField = RetromodTransformer.class.getDeclaredField("fuzzyResolver");
        indexField.setAccessible(true);
        savedIndex = (FuzzyMethodResolver) indexField.get(transformer);
    }

    /** The batch indexes the 26.4.1 client and registers every shim; later tests start from the state before it. */
    @AfterEach
    void restore() throws Exception {
        ClassResourceInspector.setOfflineHost(null);
        indexField.set(transformer, savedIndex);
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        ModVersionDetector.setDefaultPreferredLoader(null);
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource({
            "debugify-26.1.2.3.jar, dev/isxander/debugify/mixins/basic/mc298066/LivingEntityMixin",
            "collective-26.1.2-9.8.jar, com/natamus/collective/fabric/mixin/BlockMixin",
            "collective-26.1.2-9.8.jar, com/natamus/collective/fabric/mixin/AbstractFurnaceBlockEntityMixin",
            "YungsApi-26.1.2-Fabric-6.1.3.jar, com/yungnickyoung/minecraft/yungsapi/mixin/NoVinesInStructuresMixin",
            "notenoughanimations-fabric-1.12.8-mc26.1.jar, dev/tr7zw/notenoughanimations/mixins/LevelRendererMixin"})
    @DisplayName("the translated mixin targets members the 26.4.1 client has, in a layout Mixin accepts")
    void repairedMixinResolvesOnTheRealClient(String mod, String mixin) throws Exception {
        Path original = WORK.resolve("corpus/dl").resolve(mod);
        Assumptions.assumeTrue(Files.isRegularFile(original) && Files.isRegularFile(CLIENT) && Files.isDirectory(FABRIC_API),
                "no corpus jar or 26.4.1 client at " + WORK);

        ClassNode translated = translate(original, mixin);

        try (ZipFile client = new ZipFile(CLIENT.toFile())) {
            String target = target(translated);
            ClassNode host = read(client, target);
            assertNotNull(host, mixin + " targets " + target + ", which the client lacks");
            List<String> problems = new ArrayList<>();
            for (MethodNode handler : translated.methods) checkHandler(client, host, translated, handler, problems);
            for (FieldNode field : translated.fields) {
                if (has(field.visibleAnnotations, field.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")
                        && findField(client, target, field.name, field.desc) == null) {
                    problems.add("@Shadow field " + field.name + field.desc);
                }
            }
            assertEquals(List.of(), problems, mixin + " still names members the 26.4.1 client lacks");
        }
    }

    /** Translates the original jar for a 26.4.1 Fabric host, as the survey does, and returns the mixin class it wrote. */
    private ClassNode translate(Path original, String mixin) throws Exception {
        Path in = Files.createDirectories(dir.resolve("in"));
        Path out = Files.createDirectories(dir.resolve("out"));
        Files.copy(original, in.resolve(original.getFileName()));
        List<java.net.URL> hostJars = new ArrayList<>(List.of(CLIENT.toUri().toURL()));
        try (Stream<Path> modules = Files.list(FABRIC_API)) {
            for (Path module : modules.sorted().toList()) hostJars.add(module.toUri().toURL());
        }
        if (Files.isRegularFile(LOADER)) hostJars.add(LOADER.toUri().toURL());
        // The host jars answer which classes the 26.4.1 host has while the shims register, as --host-jar does in the survey.
        ClassResourceInspector.setOfflineHost(new java.net.URLClassLoader(hostJars.toArray(java.net.URL[]::new), null));
        // The loader API runtime is on, as the CLI decides for this snapshot, so a Fabric mod's fuel table is its stand-in.
        try (AutoCloseable runtime = LoaderApiTestSupport.runtimeOn()) {
            CliHarness.batch(in, out, "26.4.1", "--target-loader", "fabric", "--mc-jar", CLIENT.toString());
        }
        try (Stream<Path> jars = Files.list(out)) {
            Path jar = jars.filter(path -> path.toString().endsWith(".jar")).findFirst().orElseThrow();
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                ClassNode node = read(zip, mixin);
                assertNotNull(node, mixin + " is missing from " + jar.getFileName());
                return node;
            }
        }
    }

    /** Checks one handler's selectors against the target and, for an @Inject, its parameter layout. */
    private static void checkHandler(ZipFile client, ClassNode host, ClassNode mixin, MethodNode handler, List<String> problems)
            throws IOException {
        if (has(handler.visibleAnnotations, handler.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;")) {
            if (findMethod(client, host.name, handler.name, handler.desc) == null) {
                problems.add("@Shadow method " + handler.name + handler.desc);
            }
            return;
        }
        for (String injector : INJECTORS) {
            AnnotationNode annotation = annotation(handler, injector);
            if (annotation == null) continue;
            for (Object selector : (List<?>) value(annotation, "method")) {
                MethodNode target = resolve(host, (String) selector);
                if (target == null) {
                    problems.add(handler.name + ": selector " + selector + " matches nothing in " + host.name);
                } else if (injector.endsWith("/Inject;")) {
                    String layout = injectLayoutProblem(handler, target);
                    if (layout != null) problems.add(handler.name + " on " + target.name + target.desc + ": " + layout);
                }
            }
        }
    }

    /** The method Mixin binds a selector to: an exact name and descriptor, or for a bare name the first one declared. */
    private static MethodNode resolve(ClassNode host, String selector) {
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        String desc = paren < 0 ? null : selector.substring(paren);
        for (MethodNode method : host.methods) {
            if (method.name.equals(name) && (desc == null || method.desc.equals(desc))) return method;
        }
        return null;
    }

    /** Why Mixin would refuse the handler on this target, or null: the callback alone or every argument, then the callback. */
    private static String injectLayoutProblem(MethodNode handler, MethodNode target) {
        Type[] args = Type.getArgumentTypes(handler.desc);
        Type[] targetArgs = Type.getArgumentTypes(target.desc);
        boolean returns = Type.getReturnType(target.desc).getSort() != Type.VOID;
        String callback = returns ? CALLBACK_RETURNABLE : CALLBACK;
        int index = -1;
        for (int i = 0; i < args.length; i++) {
            if (args[i].getSort() == Type.OBJECT && (args[i].getInternalName().equals(CALLBACK)
                    || args[i].getInternalName().equals(CALLBACK_RETURNABLE))) {
                index = i;
                break;
            }
        }
        if (index < 0) return "no callback";
        if (!args[index].getInternalName().equals(callback)) return "needs " + callback;
        if (index != 0 && index != targetArgs.length) return "captures " + index + " of " + targetArgs.length + " arguments";
        for (int i = 0; i < index; i++) {
            if (!args[i].equals(targetArgs[i])) return "argument " + i + " is " + args[i] + ", the target's is " + targetArgs[i];
        }
        boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        boolean targetStatic = (target.access & Opcodes.ACC_STATIC) != 0;
        return handlerStatic == targetStatic ? null : "static does not match";
    }

    private static String target(ClassNode mixin) {
        AnnotationNode annotation = annotation(mixin.visibleAnnotations, mixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;");
        assertNotNull(annotation, mixin.name + " has no @Mixin");
        List<?> targets = (List<?>) value(annotation, "value");
        assertNotNull(targets, mixin.name + " names no target class");
        assertEquals(1, targets.size(), mixin.name + " has one target");
        return ((Type) targets.get(0)).getInternalName();
    }

    /** A field on the class or a superclass, as a shadow resolves it. */
    private static FieldNode findField(ZipFile client, String owner, String name, String desc) throws IOException {
        for (ClassNode node = read(client, owner); node != null; node = node.superName == null ? null : read(client, node.superName)) {
            for (FieldNode field : node.fields) if (field.name.equals(name) && field.desc.equals(desc)) return field;
        }
        return null;
    }

    private static MethodNode findMethod(ZipFile client, String owner, String name, String desc) throws IOException {
        for (ClassNode node = read(client, owner); node != null; node = node.superName == null ? null : read(client, node.superName)) {
            for (MethodNode method : node.methods) if (method.name.equals(name) && method.desc.equals(desc)) return method;
        }
        return null;
    }

    private static ClassNode read(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name + ".class");
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            ClassNode node = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_CODE);
            return node;
        }
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        return annotation(method.visibleAnnotations, method.invisibleAnnotations, desc);
    }

    private static AnnotationNode annotation(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(visible, invisible)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    private static boolean has(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
        return annotation(visible, invisible, desc) != null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (annotation.values.get(i).equals(key)) return annotation.values.get(i + 1);
        }
        return null;
    }
}
