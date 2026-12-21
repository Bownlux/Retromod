/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.loaderapi.LoaderApiTestSupport;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.render.LegacyRendererRegistries;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Batch H4: the renderer registries 26.4 removed reach its client registries, from old mods and from mods built for 26.3. */
class Host264RowsTest {

    private static final String RENDERING = "net/fabricmc/fabric/api/client/rendering/v1/";
    private static final String ENTITY_REGISTRY = RENDERING + "EntityRendererRegistry";
    private static final String BLOCK_ENTITY_REGISTRY = RENDERING + "BlockEntityRendererRegistry";
    private static final String HELPER = "com/retromod/loaderapi/fabric/v26/render/LegacyRendererRegistries";
    private static final String MOD = "fixture/h4/Renderers";
    private static final String HELPER_CALLS = "(Ljava/lang/Object;Ljava/lang/Object;)V";

    // A mod built for 1.20.1 names the intermediary types; one built for 26.1 to 26.3 names the 26.x types.
    private static final Map<String, String[]> TYPES = Map.of(
            "1.20.1", new String[]{"net/minecraft/class_1299", "net/minecraft/class_5617",
                    "net/minecraft/class_2591", "net/minecraft/class_5614"},
            "26.3", new String[]{"net/minecraft/world/entity/EntityType",
                    "net/minecraft/client/renderer/entity/EntityRendererProvider",
                    "net/minecraft/world/level/block/entity/BlockEntityType",
                    "net/minecraft/client/renderer/blockentity/BlockEntityRendererProvider"});

    private AutoCloseable runtime;
    private String savedHost;

    @TempDir
    Path dir;

    @AfterEach
    void tearDown() throws Exception {
        if (runtime != null) runtime.close();
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        if (savedHost != null) RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @ParameterizedTest(name = "a mod built for {0}")
    @ValueSource(strings = {"1.20.1", "26.3"})
    @DisplayName("On 26.4 both renderer registries reach the client registries, under each type's id")
    void renderersReachTheClientRegistries(String built) throws Throwable {
        Map<String, byte[]> classes = translate("h4mod", built, "26.4");
        assertEquals(List.of("INVOKESTATIC " + HELPER + ".registerEntityRenderer" + HELPER_CALLS,
                "INVOKESTATIC " + HELPER + ".registerBlockEntityRenderer" + HELPER_CALLS), calls(classes.get(MOD)));
        assertEquals(List.of(HELPER + ".registerEntityRenderer" + HELPER_CALLS), handles(classes.get(MOD)),
                "a method reference to register also reaches the helper");

        try (Host264 host = Host264.start()) {
            Class<?> mod = Class.forName(MOD.replace('/', '.'), true, host.defineMod(classes));
            Object boat = host.registerType("ENTITY_TYPE", "net.minecraft.world.entity.EntityType", "mod:boat");
            Object chest = host.registerType("BLOCK_ENTITY_TYPE",
                    "net.minecraft.world.level.block.entity.BlockEntityType", "mod:chest");
            Object boatRenderer = host.provider("net.minecraft.client.renderer.entity.EntityRendererProvider");
            Object chestRenderer = host.provider("net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider");

            invoke(mod, "entity", boat, boatRenderer);
            invoke(mod, "blockEntity", chest, chestRenderer);

            assertSame(boatRenderer, host.renderer("ENTITY_RENDERER", "mod:boat"));
            assertSame(chestRenderer, host.renderer("BLOCK_ENTITY_RENDERER", "mod:chest"));
            Object viaReference = host.provider("net.minecraft.client.renderer.entity.EntityRendererProvider");
            Object raft = host.registerType("ENTITY_TYPE", "net.minecraft.world.entity.EntityType", "mod:raft");
            invoke(mod, "entityByReference", raft, viaReference);
            assertSame(viaReference, host.renderer("ENTITY_RENDERER", "mod:raft"));
        }
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3"})
    @DisplayName("Hosts before 26.4 keep their own renderer registries")
    void olderHostsKeepTheFabricCalls(String host) throws Exception {
        Map<String, byte[]> classes = translate("h4old", "1.20.1", host);
        List<String> calls = calls(classes.get(MOD));
        assertTrue(calls.get(0).startsWith("INVOKESTATIC " + ENTITY_REGISTRY + ".register("), calls.toString());
        assertTrue(calls.get(1).startsWith("INVOKESTATIC " + BLOCK_ENTITY_REGISTRY + ".register("), calls.toString());
    }

    @Test
    @DisplayName("A second, late or unregistered renderer is skipped with a log line, never thrown into the mod")
    void refusedRenderersAreSkipped() throws Throwable {
        try (Host264 host = Host264.start()) {
            Class<?> helper = host.type(HELPER.replace('/', '.'));
            Method register = helper.getMethod("registerEntityRenderer", Object.class, Object.class);
            Object boat = host.registerType("ENTITY_TYPE", "net.minecraft.world.entity.EntityType", "mod:boat");
            Object first = host.provider("net.minecraft.client.renderer.entity.EntityRendererProvider");
            Object second = host.provider("net.minecraft.client.renderer.entity.EntityRendererProvider");
            register.invoke(null, boat, first);
            register.invoke(null, boat, second);
            assertSame(first, host.renderer("ENTITY_RENDERER", "mod:boat"), "26.4 cannot replace an entry");

            Object unknown = host.type("net.minecraft.world.entity.EntityType").getConstructor(String.class)
                    .newInstance("mod:ghost");
            register.invoke(null, unknown, second);
            assertNull(host.renderer("ENTITY_RENDERER", "mod:ghost"), "a type without an id has nowhere to go");

            Object late = host.registerType("ENTITY_TYPE", "net.minecraft.world.entity.EntityType", "mod:late");
            host.freeze("ENTITY_RENDERER");
            register.invoke(null, late, second);
            assertNull(host.renderer("ENTITY_RENDERER", "mod:late"), "a frozen registry takes nothing more");
        }
    }

    @Test
    @DisplayName("The rows start at 26.4, where the surfaces show both registries gone")
    void rowsFollowTheSurfaces() {
        String entityDesc = "(Lnet/minecraft/world/entity/EntityType;"
                + "Lnet/minecraft/client/renderer/entity/EntityRendererProvider;)V";
        String blockEntityDesc = "(Lnet/minecraft/world/level/block/entity/BlockEntityType;"
                + "Lnet/minecraft/client/renderer/blockentity/BlockEntityRendererProvider;)V";
        for (String line : List.of("26.1", "26.2", "26.3")) {
            HostSurface surface = HostSurface.forLine(line);
            assertEquals(HostSurface.Presence.PRESENT, surface.member(ENTITY_REGISTRY, "register", entityDesc), line);
            assertEquals(HostSurface.Presence.PRESENT, surface.member(BLOCK_ENTITY_REGISTRY, "register", blockEntityDesc), line);
        }
        HostSurface newest = HostSurface.forLine("26.4");
        assertTrue(!newest.hasClass(ENTITY_REGISTRY) && !newest.hasClass(BLOCK_ENTITY_REGISTRY));
        // The permission check row serves every 26.x host; the others replace what 26.4 removed.
        List<FabricApi26Rows.Row> rows = FabricApi26Rows.bundled().rows().stream()
                .filter(row -> "H4".equals(row.batch()) && !"hasPermission".equals(row.oldName())).toList();
        assertEquals(18, rows.size(), "two renderer registries and the argument type registry, each a class and a "
                + "register row, the two renderer registry internals, the fluid extension, and nine client command "
                + "source members");
        for (FabricApi26Rows.Row row : rows) {
            assertTrue(row.appliesTo("26.4") && row.appliesTo("26.5"), row.oldOwner() + " reaches newer hosts");
            assertTrue(!row.appliesTo("26.3.2"), row.oldOwner() + " stays off 26.3");
        }
    }

    @Test
    @DisplayName("On 26.4 the entity fluid extension of 26.2 and 26.3 is the block API's, which keeps the tag check")
    void fluidExtensionMovesToTheBlockApi() {
        String old = "net/fabricmc/fabric/api/registry/fluid/EntityFluidExtension";
        String moved = "net/fabricmc/fabric/api/block/v1/fluid/EntityFluidExtension";
        String isInFluid = "(Lnet/minecraft/tags/TagKey;)Z";
        assertEquals(HostSurface.Presence.PRESENT, HostSurface.forLine("26.3").member(old, "isInFluid", isInFluid));
        assertEquals(HostSurface.Presence.PRESENT, HostSurface.forLine("26.4").member(moved, "isInFluid", isInFluid));
        assertTrue(!HostSurface.forLine("26.4").hasClass(old));

        assertEquals(List.of("CHECKCAST " + moved, "INVOKEINTERFACE " + moved + ".isInFluid" + isInFluid),
                fluidCheck(old, isInFluid, "26.4"));
        assertEquals(List.of("CHECKCAST " + old, "INVOKEINTERFACE " + old + ".isInFluid" + isInFluid),
                fluidCheck(old, isInFluid, "26.3"), "26.3 keeps its own extension");
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("A client command source's old permission level check asks its permission set")
    void clientSourcePermissionCheck(String host) {
        String source = "net/fabricmc/fabric/api/client/command/v2/FabricClientCommandSource";
        assertEquals(List.of("INVOKESTATIC com/retromod/shim/fabric/embedded/ItemSafetyShim.hasPermission(Ljava/lang/Object;I)Z"),
                transformedFor(host, "(L" + source + ";)Z", mv -> {
                    mv.visitVarInsn(Opcodes.ALOAD, 0);
                    mv.visitInsn(Opcodes.ICONST_2);
                    mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, source, "hasPermission", "(I)Z", true);
                    mv.visitInsn(Opcodes.IRETURN);
                }));
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("On 26.4 a client command source's old suggestion getters reach the suggestion context's")
    void clientSourceGettersFollowTheSuggestionContext(String host) {
        String source = "net/fabricmc/fabric/api/client/command/v2/FabricClientCommandSource";
        List<String> calls = transformedFor(host, "(L" + source + ";)V", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, source, "getOnlinePlayerNames", "()Ljava/util/Collection;", true);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, source, "registryAccess", "()Lnet/minecraft/core/RegistryAccess;", true);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
        });
        if (host.equals("26.3")) {
            assertEquals(List.of("INVOKEINTERFACE " + source + ".getOnlinePlayerNames()Ljava/util/Collection;",
                    "INVOKEINTERFACE " + source + ".registryAccess()Lnet/minecraft/core/RegistryAccess;"), calls,
                    "26.3's source is still a SharedSuggestionProvider");
            return;
        }
        String suggestions = "net/minecraft/commands/suggestions/SuggestionContext";
        assertEquals(List.of("INVOKEINTERFACE " + suggestions + ".onlinePlayerNames()Ljava/util/Collection;",
                "INVOKESTATIC com/retromod/legacyapi/fabric/command/LegacyClientCommandSources.registryAccess(L" + source
                        + ";)Lnet/minecraft/core/RegistryAccess;"), calls);
    }

    @Test
    @DisplayName("The Minecraft members the helper calls are in the local 26.4 client jar")
    void helperMembersAreInThe264ClientJar() throws Exception {
        Path jar = client264();
        assumeTrue(jar != null, "no local 26.4 client jar; it is local test material");
        List<String> missing = new ArrayList<>();
        int checked = 0;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (Field field : LegacyRendererRegistries.class.getDeclaredFields()) {
                if (field.getType() != Member.class || !Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                Member member = (Member) field.get(null);
                checked++;
                if (!declaredInHierarchy(zip, member.owner(), member)) {
                    missing.add(member.owner() + "." + member.name() + member.desc());
                }
            }
        }
        assertTrue(checked >= 8, "the helper lost its member constants");
        assertEquals(List.of(), missing);
    }

    // ---- fixtures ----

    /** A cast of an entity to the extension and its tag check, transformed for {@code host}. */
    private static List<String> fluidCheck(String extension, String desc, String host) {
        return transformedFor(host, "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/tags/TagKey;)Z", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitTypeInsn(Opcodes.CHECKCAST, extension);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, extension, "isInFluid", desc, true);
            mv.visitInsn(Opcodes.IRETURN);
        });
    }

    /** One static method with {@code body}, transformed after the runtime registered for {@code host}; its casts and calls. */
    private static List<String> transformedFor(String host, String desc, java.util.function.Consumer<MethodVisitor> body) {
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        String saved = RetromodVersion.TARGET_MC_VERSION;
        try {
            transformer.clearRedirectsForTesting();
            RetromodVersion.TARGET_MC_VERSION = host;
            LoaderApiRuntime.prepareForced(transformer,
                    new LoaderApiContext("fabric", host, LoaderApiContext.TransformPath.TEST, null));
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/h4/Caller", null, "java/lang/Object", null);
            MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call", desc, null, null);
            mv.visitCode();
            body.accept(mv);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();
            byte[] bytes = cw.toByteArray();
            byte[] out = transformer.transformClass(bytes, "fixture/h4/Caller");
            List<String> seen = new ArrayList<>();
            for (MethodNode method : node(out != null ? out : bytes).methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof TypeInsnNode cast) seen.add("CHECKCAST " + cast.desc);
                    if (insn instanceof MethodInsnNode call) {
                        String opcode = call.getOpcode() == Opcodes.INVOKESTATIC ? "INVOKESTATIC" : "INVOKEINTERFACE";
                        seen.add(opcode + " " + call.owner + "." + call.name + call.desc);
                    }
                }
            }
            return seen;
        } finally {
            transformer.clearRedirectsForTesting();
            RetromodVersion.TARGET_MC_VERSION = saved;
        }
    }

    /** Translates the renderer caller, built for {@code built}, for {@code host} through the CLI path. */
    private Map<String, byte[]> translate(String id, String built, String host) throws Exception {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        if (runtime == null) runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        entries.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0\","
                + "\"environment\":\"client\",\"depends\":{\"minecraft\":\"" + built + "\",\"fabric-api\":\"*\"}}")
                .getBytes(StandardCharsets.UTF_8));
        entries.put(MOD + ".class", rendererCalls(TYPES.get(built)));
        Path input = dir.resolve(id + "-" + built + ".jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve(id + "-" + built + "-" + host + ".jar");
        CliHarness.transform(input, output, host);
        Map<String, byte[]> translated = new HashMap<>();
        try (JarFile file = new JarFile(output.toFile())) {
            for (var it = file.entries(); it.hasMoreElements(); ) {
                var entry = it.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                translated.put(entry.getName().substring(0, entry.getName().length() - 6),
                        file.getInputStream(entry).readAllBytes());
            }
        }
        return translated;
    }

    /** {@code entity}, {@code blockEntity} and {@code entityByReference}, each one old registry call. */
    private static byte[] rendererCalls(String[] types) {
        String entityDesc = "(L" + types[0] + ";L" + types[1] + ";)V";
        String blockEntityDesc = "(L" + types[2] + ";L" + types[3] + ";)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, MOD, null, "java/lang/Object", null);
        staticCall(cw, "entity", entityDesc, ENTITY_REGISTRY);
        staticCall(cw, "blockEntity", blockEntityDesc, BLOCK_ENTITY_REGISTRY);
        // A BiConsumer built on the register method, as libraries that forward registrations write it.
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "entityByReference",
                "(Ljava/lang/Object;Ljava/lang/Object;)V", null, null);
        mv.visitCode();
        mv.visitInvokeDynamicInsn("accept", "()Ljava/util/function/BiConsumer;",
                new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                                + "Ljava/lang/invoke/CallSite;", false),
                Type.getType("(Ljava/lang/Object;Ljava/lang/Object;)V"),
                new Handle(Opcodes.H_INVOKESTATIC, ENTITY_REGISTRY, "register", entityDesc, false),
                Type.getType(entityDesc));
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/function/BiConsumer", "accept",
                "(Ljava/lang/Object;Ljava/lang/Object;)V", true);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void staticCall(ClassWriter cw, String name, String desc, String owner) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, owner, "register", desc, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static List<String> calls(byte[] bytes) {
        List<String> calls = new ArrayList<>();
        for (MethodNode method : node(bytes).methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKESTATIC) {
                    calls.add("INVOKESTATIC " + call.owner + "." + call.name + call.desc);
                }
            }
        }
        return calls;
    }

    private static List<String> handles(byte[] bytes) {
        List<String> handles = new ArrayList<>();
        for (MethodNode method : node(bytes).methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof InvokeDynamicInsnNode indy && indy.bsmArgs.length > 1
                        && indy.bsmArgs[1] instanceof Handle handle) {
                    handles.add(handle.getOwner() + "." + handle.getName() + handle.getDesc());
                }
            }
        }
        return handles;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static void invoke(Class<?> mod, String name, Object... args) throws Throwable {
        for (Method method : mod.getMethods()) {
            if (!method.getName().equals(name)) continue;
            try {
                method.invoke(null, args);
                return;
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
        throw new NoSuchMethodException(name);
    }

    /** A local 26.4 client jar, from the launcher's library or the issue test folder, or null. */
    private static Path client264() {
        for (Path candidate : List.of(
                Path.of(System.getProperty("user.home"), "Library/Application Support/PrismLauncher/libraries",
                        "com/mojang/minecraft/26.4/minecraft-26.4-client.jar"),
                Path.of("..", "..", "issuetest", "v264", "h264fab", "client-26.4.jar"))) {
            if (Files.exists(candidate)) return candidate;
        }
        return null;
    }

    /** Whether the owner or a supertype in the jar declares the member, as a handle lookup finds it. */
    private static boolean declaredInHierarchy(ZipFile zip, String owner, Member member) throws Exception {
        List<String> pending = new ArrayList<>(List.of(owner));
        while (!pending.isEmpty()) {
            var entry = zip.getEntry(pending.remove(0) + ".class");
            if (entry == null) continue;
            ClassNode node = new ClassNode();
            new ClassReader(zip.getInputStream(entry).readAllBytes()).accept(node, ClassReader.SKIP_CODE);
            boolean found = member.desc().startsWith("(")
                    ? node.methods.stream().anyMatch(m -> m.name.equals(member.name()) && m.desc.equals(member.desc()))
                    : node.fields.stream().anyMatch(f -> f.name.equals(member.name()) && f.desc.equals(member.desc()));
            if (found) return true;
            if (node.superName != null) pending.add(node.superName);
            pending.addAll(node.interfaces);
        }
        return false;
    }

    /** A fake 26.4 client with only the registries the helper reaches, in its own class loader. */
    static final class Host264 implements AutoCloseable {

        private static final Path SOURCES = Path.of("src/test/resources/loaderapi/fakehost264");
        private static Path compiled;
        private final URLClassLoader loader;

        private Host264(URLClassLoader loader) {
            this.loader = loader;
        }

        static Host264 start() throws Exception {
            List<URL> urls = new ArrayList<>();
            urls.add(compiledHost().toUri().toURL());
            // Retromod's classes load again here, so the helper's host lookups find these fakes.
            urls.add(Path.of("target/classes").toUri().toURL());
            for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
                if (entry.contains("/org/ow2/asm/") || entry.contains("/org/slf4j/")) {
                    urls.add(Path.of(entry).toUri().toURL());
                }
            }
            return new Host264(new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader()));
        }

        static synchronized Path compiledHost() throws Exception {
            if (compiled != null) return compiled;
            Path out = Files.createTempDirectory("retromod-fakehost264");
            List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn"));
            try (Stream<Path> files = Files.walk(SOURCES)) {
                files.filter(path -> path.toString().endsWith(".java")).forEach(path -> args.add(path.toString()));
            }
            ByteArrayOutputStream errors = new ByteArrayOutputStream();
            int status = ToolProvider.getSystemJavaCompiler().run(null, null, errors, args.toArray(new String[0]));
            if (status != 0) throw new IllegalStateException("The fake 26.4 host did not compile:\n" + errors);
            compiled = out;
            return out;
        }

        Class<?> type(String name) throws ClassNotFoundException {
            return Class.forName(name, true, loader);
        }

        ClassLoader defineMod(Map<String, byte[]> classes) {
            return new ClassLoader(loader) {
                @Override
                protected Class<?> findClass(String name) throws ClassNotFoundException {
                    byte[] bytes = classes.get(name.replace('.', '/'));
                    if (bytes == null) throw new ClassNotFoundException(name);
                    return defineClass(name, bytes, 0, bytes.length);
                }
            };
        }

        /** A new type registered in the named built-in registry under {@code id}. */
        Object registerType(String registry, String typeClass, String id) throws Exception {
            Object type = type(typeClass).getConstructor(String.class).newInstance(id);
            Object target = type("net.minecraft.core.registries.BuiltInRegistries").getField(registry).get(null);
            type("net.minecraft.core.MappedRegistry").getMethod("add", type("net.minecraft.resources.Identifier"),
                    Object.class).invoke(target, id(id), type);
            return type;
        }

        /** A renderer provider of the given interface that is never asked to build. */
        Object provider(String iface) throws Exception {
            Class<?> type = type(iface);
            return Proxy.newProxyInstance(loader, new Class<?>[]{type}, (proxy, method, args) ->
                    "toString".equals(method.getName()) ? "provider@" + System.identityHashCode(proxy) : null);
        }

        Object renderer(String registry, String id) throws Exception {
            Object target = clientRegistry(registry);
            return target.getClass().getMethod("getValue", type("net.minecraft.resources.Identifier"))
                    .invoke(target, id(id));
        }

        void freeze(String registry) throws Exception {
            Object target = clientRegistry(registry);
            target.getClass().getField("frozen").setBoolean(target, true);
        }

        private Object clientRegistry(String registry) throws Exception {
            return type("net.minecraft.client.core.registries.BuiltInClientRegistries").getField(registry).get(null);
        }

        private Object id(String text) throws Exception {
            String[] parts = text.split(":", 2);
            return type("net.minecraft.resources.Identifier").getMethod("fromNamespaceAndPath", String.class,
                    String.class).invoke(null, parts[0], parts[1]);
        }

        @Override
        public void close() throws Exception {
            loader.close();
        }
    }
}
