/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.mapping.IntermediaryToMojangMapper;
import com.retromod.mapping.SrgToMojangMapper;
import com.retromod.shim.ShimRegistration;
import com.retromod.shim.ShimRegistry;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

/** Every class-transform path sends an old mod's block model element reads to the host record and the helper embedded in the same jar. */
class LegacyBlockElementPathParityTest {

    private static final String ELEMENT = "net/minecraft/client/resources/model/cuboid/CuboidModelElement";
    private static final String HELPERS = "com/retromod/legacyapi/minecraft/client/renderer/block/model/LegacyBlockElements";
    private static final String MODEL = "net/minecraft/client/renderer/block/model/";

    /** Each loader's names for the element, its rotation, and the from, to and rotation fields and angle(). */
    private record Names(String element, String rotation, String from, String to, String rotationField, String angle) {}

    private static final Map<String, Names> NAMES = Map.of(
            "fabric", new Names("net/minecraft/class_785", "net/minecraft/class_789", "field_4228", "field_4231",
                    "field_4232", "comp_1120"),
            "forge", new Names(MODEL + "BlockElement", MODEL + "BlockElementRotation", "f_111308_", "f_111309_",
                    "f_111311_", "f_111380_"),
            "neoforge", new Names(MODEL + "BlockElement", MODEL + "BlockElementRotation", "from", "to", "rotation", "angle"));

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final boolean savedForge = McReflect.isForceForge();
    private final boolean savedNeoForge = McReflect.isForceNeoForge();

    @TempDir
    Path dir;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(savedForge);
        McReflect.setForceNeoForge(savedNeoForge);
        ModVersionDetector.setDefaultPreferredLoader(null);
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "{0} {1} on {2}")
    @CsvSource({"fabric, runtime, 26.3", "fabric, transform, 26.2", "fabric, batch, 26.3", "fabric, aot, 26.3",
            "forge, runtime, 26.2", "forge, runtime, 26.3", "forge, transform, 26.2", "forge, batch, 26.3",
            "forge, aot, 26.2", "neoforge, runtime, 26.3", "neoforge, transform, 26.3", "neoforge, batch, 26.3",
            "neoforge, aot, 26.3"})
    @DisplayName("each path reads the element through the host record and the embedded helper, in the mod and its nested library")
    void everyPathReadsThroughTheRecord(String loader, String path, String host) throws Exception {
        Path input = Files.createDirectories(dir.resolve("in")).resolve("backpacks.jar");
        Files.write(input, modJar(loader));

        Path output = translate(loader, path, host, input);

        String found = "[helper.from, helper.to, host.rotation, helper.angle] and no field read";
        assertEquals(Map.of("mod/BackpackModel", found, "nested:lib/LibModel", found), summary(output, loader));
    }

    @ParameterizedTest(name = "{0} {1} on {2}")
    @CsvSource({"fabric, runtime, 1.21.11"})
    @DisplayName("a host before 26.1 keeps the element's own fields")
    void olderHostKeepsTheFields(String loader, String path, String host) throws Exception {
        Path input = Files.createDirectories(dir.resolve("in")).resolve("backpacks.jar");
        Files.write(input, modJar(loader));

        Path output = translate(loader, path, host, input);

        assertTrue(summary(output, loader).get("mod/BackpackModel").endsWith("and 3 field reads"),
                summary(output, loader).toString());
    }

    @ParameterizedTest(name = "fabric {0} on {1}")
    @CsvSource({"runtime, 26.3", "transform, 26.2", "transform, 26.3", "batch, 26.3", "aot, 26.3"})
    @DisplayName("each path builds an old Fabric face through the helper, though its UVs class sits two renames from the rebuilt one")
    void everyPathBuildsTheFaceThroughTheHelper(String path, String host) throws Exception {
        Path input = Files.createDirectories(dir.resolve("in")).resolve("faces.jar");
        Map<String, byte[]> lib = new LinkedHashMap<>();
        lib.put("fabric.mod.json", metadata("fabric", "modellib", false));
        lib.put("lib/LibFaces.class", faceBuilder("lib/LibFaces"));
        Map<String, byte[]> mod = new LinkedHashMap<>();
        mod.put("fabric.mod.json", metadata("fabric", "faces", true));
        mod.put("mod/Faces.class", faceBuilder("mod/Faces"));
        mod.put(nestedPath("fabric"), LoaderApiFixtures.jar(lib));
        Files.write(input, LoaderApiFixtures.jar(mod));

        Path output = translate("fabric", path, host, input);

        try (JarFile jar = new JarFile(output.toFile())) {
            assertEquals("helper.face", faceCall(jar, "mod/Faces"));
            Path nested = Files.createTempFile("nested-", ".jar");
            try {
                Files.write(nested, jar.getInputStream(jar.getJarEntry(nestedPath("fabric"))).readAllBytes());
                try (JarFile libJar = new JarFile(nested.toFile())) {
                    assertEquals("helper.face", faceCall(libJar, "lib/LibFaces"));
                }
            } finally {
                Files.deleteIfExists(nested);
            }
        }
    }

    /** How {@code build()} makes its face: the embedded helper's factory, or the host constructor it lacks. */
    private static String faceCall(JarFile jar, String className) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(jar.getInputStream(jar.getJarEntry(className + ".class")).readAllBytes()).accept(node, 0);
        MethodNode build = node.methods.stream().filter(m -> m.name.equals("build")).findFirst().orElseThrow();
        for (AbstractInsnNode insn : build.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            if (call.owner.startsWith(SyntheticEmbedder.PREFIX) && call.owner.endsWith(HELPERS) && call.name.equals("face")
                    && jar.getJarEntry(call.owner + ".class") != null) {
                return "helper.face";
            }
            if (call.name.equals("<init>") && call.owner.endsWith("/CuboidFace")) return "host " + call.owner + call.desc;
        }
        return "no face built";
    }

    /** {@code static Object build()} making {@code new class_783(null, 2, "#all", new class_787(uvs, 90))}, as a Fabric 1.20.1 model loader does. */
    private static byte[] faceBuilder(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "build", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, "net/minecraft/class_783");
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitLdcInsn("#all");
        mv.visitTypeInsn(Opcodes.NEW, "net/minecraft/class_787");
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ICONST_4);
        mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_FLOAT);
        mv.visitIntInsn(Opcodes.BIPUSH, 90);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/class_787", "<init>", "([FI)V", false);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/class_783", "<init>",
                "(Lnet/minecraft/class_2350;ILjava/lang/String;Lnet/minecraft/class_787;)V", false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Translates {@code input} for a {@code loader} host through one path and returns the output jar. */
    private Path translate(String loader, String path, String host, Path input) throws Exception {
        McReflect.setForceForge(loader.equals("forge"));
        McReflect.setForceNeoForge(loader.equals("neoforge"));
        ModVersionDetector.setDefaultPreferredLoader(loader.equals("fabric") ? null : loader);
        Path out = Files.createDirectories(dir.resolve("out"));
        Path output = switch (path) {
            case "runtime" -> runtime(loader, host, input, out);
            case "transform" -> {
                CliHarness.transform(input, out.resolve("backpacks.jar"), host);
                yield out.resolve("backpacks.jar");
            }
            case "aot" -> {
                CliHarness.aot(input, out.resolve("backpacks.jar"), host);
                yield out.resolve("backpacks.jar");
            }
            default -> {
                CliHarness.batch(input.getParent(), out, host);
                try (var jars = Files.list(out)) {
                    List<Path> all = jars.filter(jar -> jar.toString().endsWith(".jar")).toList();
                    assertEquals(1, all.size(), "the batch wrote one jar: " + all);
                    yield all.get(0);
                }
            }
        };
        assertNotNull(output, path + " must produce a jar");
        assertTrue(Files.isRegularFile(output), path + " must produce " + output);
        return output;
    }

    /** Registers what the loader's entry point registers on {@code host}, then runs its mod transformer. */
    private Path runtime(String loader, String host, Path input, Path out) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = host;
        transformer.clearRedirectsForTesting();
        if (loader.equals("fabric")) {
            RetromodPreLaunch.registerShimsForTransform(host);
            return new FabricModTransformer(host).transformMod(input, out);
        }
        Set<String> types = loader.equals("forge") ? Set.of("forge", "common") : Set.of("neoforge", "forge", "common");
        for (VersionShim shim : ServiceLoader.load(VersionShim.class)) {
            if (types.contains(shim.getModLoaderType()) && ShimRegistry.isAvailableOnHost(shim, host)) {
                ShimRegistration.register(shim, transformer);
            }
        }
        SrgToMojangMapper.getInstance().applyTo(transformer);
        IntermediaryToMojangMapper.applyClassMovesOnly(transformer);
        return new ForgeModTransformer(host).transformMod(input, out);
    }

    /** Where each class's element reads go, for the mod and its nested library. */
    private static Map<String, String> summary(Path output, String loader) throws Exception {
        Map<String, String> found = new TreeMap<>();
        try (JarFile jar = new JarFile(output.toFile())) {
            found.put("mod/BackpackModel", describe(jar, "mod/BackpackModel"));
            Path nested = Files.createTempFile("nested-", ".jar");
            try {
                JarEntry entry = jar.getJarEntry(nestedPath(loader));
                assertNotNull(entry, "the nested library is missing from " + output.getFileName());
                Files.write(nested, jar.getInputStream(entry).readAllBytes());
                try (JarFile lib = new JarFile(nested.toFile())) {
                    found.put("nested:lib/LibModel", describe(lib, "lib/LibModel"));
                }
            } finally {
                Files.deleteIfExists(nested);
            }
        }
        return found;
    }

    /** The calls {@code read()} makes, by whether they reach the host record or a helper copy inside this jar, and its field reads. */
    private static String describe(JarFile jar, String className) throws Exception {
        JarEntry entry = jar.getJarEntry(className + ".class");
        assertNotNull(entry, className + " is missing from " + jar.getName());
        ClassNode node = new ClassNode();
        new ClassReader(jar.getInputStream(entry).readAllBytes()).accept(node, 0);
        MethodNode read = node.methods.stream().filter(m -> m.name.equals("read")).findFirst().orElseThrow();
        List<String> calls = new ArrayList<>();
        int fields = 0;
        for (AbstractInsnNode insn : read.instructions) {
            if (insn instanceof FieldInsnNode) fields++;
            if (!(insn instanceof MethodInsnNode call)) continue;
            boolean embedded = call.owner.startsWith(SyntheticEmbedder.PREFIX) && call.owner.endsWith(HELPERS)
                    && jar.getJarEntry(call.owner + ".class") != null;
            calls.add(embedded ? "helper." + call.name : call.owner.equals(ELEMENT) ? "host." + call.name
                    : call.owner + "." + call.name);
        }
        return calls + (fields == 0 ? " and no field read" : " and " + fields + " field reads");
    }

    private static String nestedPath(String loader) {
        return loader.equals("fabric") ? "META-INF/jars/lib.jar" : "META-INF/jarjar/lib.jar";
    }

    /** A mod for {@code loader}'s 1.20.1 or 1.21.1 that reads an element as Sophisticated Backpacks does, and a nested library mod that does the same. */
    private static byte[] modJar(String loader) throws Exception {
        Map<String, byte[]> lib = new LinkedHashMap<>();
        lib.put(metadataPath(loader), metadata(loader, "modellib", false));
        lib.put("lib/LibModel.class", readerClass("lib/LibModel", loader));
        Map<String, byte[]> mod = new LinkedHashMap<>();
        mod.put(metadataPath(loader), metadata(loader, "backpacks", true));
        mod.put("mod/BackpackModel.class", readerClass("mod/BackpackModel", loader));
        mod.put(nestedPath(loader), LoaderApiFixtures.jar(lib));
        return LoaderApiFixtures.jar(mod);
    }

    private static String metadataPath(String loader) {
        return switch (loader) {
            case "fabric" -> "fabric.mod.json";
            case "forge" -> "META-INF/mods.toml";
            default -> "META-INF/neoforge.mods.toml";
        };
    }

    private static byte[] metadata(String loader, String modId, boolean nestsLibrary) {
        String text = switch (loader) {
            case "fabric" -> "{\"schemaVersion\":1,\"id\":\"" + modId + "\",\"version\":\"1.0.0\","
                    + "\"depends\":{\"minecraft\":\"1.21.1\",\"fabricloader\":\">=0.15.0\"}"
                    + (nestsLibrary ? ",\"jars\":[{\"file\":\"META-INF/jars/lib.jar\"}]" : "") + "}";
            case "forge" -> "modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\""
                    + modId + "\"\nversion=\"1.0.0\"\n[[dependencies." + modId + "]]\nmodId=\"minecraft\"\n"
                    + "mandatory=true\nversionRange=\"[1.20.1,1.20.2)\"\nordering=\"NONE\"\nside=\"BOTH\"\n";
            default -> "modLoader=\"javafml\"\nloaderVersion=\"[4,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\""
                    + modId + "\"\nversion=\"1.0.0\"\n[[dependencies." + modId + "]]\nmodId=\"minecraft\"\n"
                    + "type=\"required\"\nversionRange=\"[1.21.1,1.22)\"\nordering=\"NONE\"\nside=\"BOTH\"\n";
        };
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** {@code static void read(Object)} reading from, to and rotation.angle() by {@code loader}'s names. */
    private static byte[] readerClass(String name, String loader) {
        Names names = NAMES.get(loader);
        String rotation = "L" + names.rotation() + ";";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "(Ljava/lang/Object;)V", null, null);
        mv.visitCode();
        for (String vector : List.of(names.from(), names.to())) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.CHECKCAST, names.element());
            mv.visitFieldInsn(Opcodes.GETFIELD, names.element(), vector, "Lorg/joml/Vector3f;");
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.CHECKCAST, names.element());
        mv.visitFieldInsn(Opcodes.GETFIELD, names.element(), names.rotationField(), rotation);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, names.rotation(), names.angle(), "()F", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
