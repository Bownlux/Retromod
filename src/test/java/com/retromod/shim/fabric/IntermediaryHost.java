/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.fabric.FabricNetworkingPolyfill;
import com.retromod.shim.api.fabric.FabricClientNetworkingV1Shim;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** A fake Fabric 1.21.1 or 1.21.11 game in its own class loader, in intermediary names, with a 1.20.1 mod translated for it. */
final class IntermediaryHost implements AutoCloseable {

    private static final Path ROOT = Path.of("src/test/resources/loaderapi");
    private static final String WIRE = "net.fabricmc.fabric.impl.networking.IntermediaryWire";
    private static final Map<String, Path> COMPILED_HOSTS = new HashMap<>();
    private static final List<Path> TEMP_FOLDERS = new ArrayList<>();
    private static Map<String, byte[]> translatedMod;

    private final URLClassLoader loader;
    private final ClassLoader mod;

    private IntermediaryHost(URLClassLoader loader) {
        this.loader = loader;
        this.mod = defineMod(loader, translatedMod());
    }

    /** A fresh Fabric 1.21.1 game: a new class loader, so every registry and receiver starts empty. */
    static IntermediaryHost start() throws IOException {
        return start("1.21.1");
    }

    /** A fresh game of one host shape; 1.21.11 differs where the bridge reads its classes. */
    static IntermediaryHost start(String shape) throws IOException {
        List<URL> urls = new ArrayList<>();
        urls.add(compiledHost(shape).toUri().toURL());
        // Retromod's bridges load again in this loader, so their host lookups find the fakes.
        urls.add(Path.of("target/classes").toUri().toURL());
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.contains("/org/ow2/asm/") || entry.contains("/org/slf4j/") || entry.contains("/com/google/code/gson/")) {
                urls.add(Path.of(entry).toUri().toURL());
            }
        }
        return new IntermediaryHost(new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader()));
    }

    /** The fake Fabric 1.21.1 game's classes alone, with no mod and no Retromod class. */
    static Path gameClasses() throws IOException {
        return compiledHost("1.21.1");
    }

    /** Calls a public static method of a game or mod class by name and argument count. */
    Object call(String className, String method, Object... args) throws Throwable {
        for (Method candidate : Class.forName(className, true, mod).getMethods()) {
            if (candidate.getName().equals(method) && candidate.getParameterCount() == args.length) {
                try {
                    return candidate.invoke(null, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new NoSuchMethodException(className + "." + method + " with " + args.length + " arguments");
    }

    /** A public static field of a game class. */
    Object field(String className, String name) throws ReflectiveOperationException {
        return Class.forName(className, true, mod).getField(name).get(null);
    }

    /** A new instance of a mod or game class through its no-argument constructor. */
    Object create(String className) throws ReflectiveOperationException {
        var ctor = Class.forName(className, true, mod).getDeclaredConstructor();
        ctor.setAccessible(true);
        return ctor.newInstance();
    }

    Class<?> type(String className) throws ClassNotFoundException {
        return Class.forName(className, true, mod);
    }

    /** An {@code Identifier}. */
    Object id(String text) throws Throwable {
        String[] parts = text.split(":", 2);
        return call("net.minecraft.class_2960", "method_60655", parts[0], parts[1]);
    }

    /** The frames this side wrote towards the other side, removed from its outbox. */
    @SuppressWarnings("unchecked")
    List<byte[]> takeFrames(String outbox) throws ReflectiveOperationException {
        List<byte[]> frames = (List<byte[]>) field(WIRE, outbox);
        List<byte[]> taken = new ArrayList<>(frames);
        frames.clear();
        return taken;
    }

    @SuppressWarnings("unchecked")
    List<String> events() throws ReflectiveOperationException {
        return List.copyOf((List<String>) field("fixture.Wire", "EVENTS"));
    }

    @SuppressWarnings("unchecked")
    List<String> log() throws ReflectiveOperationException {
        return List.copyOf((List<String>) field(WIRE, "LOG"));
    }

    @Override
    public void close() throws IOException {
        loader.close();
    }

    private static ClassLoader defineMod(ClassLoader parent, Map<String, byte[]> classes) {
        return new ClassLoader(parent) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    /** The fake game: the 26.x fake host's netty fakes, the 1.21.1 classes, and a later shape's replacements. */
    private static synchronized Path compiledHost(String shape) throws IOException {
        Path compiled = COMPILED_HOSTS.get(shape);
        if (compiled != null) return compiled;
        List<Path> roots = new ArrayList<>(List.of(ROOT.resolve("fakehost/io"), ROOT.resolve("fakehost-intermediary/host")));
        Path overlay = ROOT.resolve("fakehost-intermediary/host-" + shape.replace(".", ""));
        if (Files.isDirectory(overlay)) roots.add(overlay);
        compiled = compile(roots, null);
        COMPILED_HOSTS.put(shape, compiled);
        return compiled;
    }

    /**
     * The 1.20.1 mod, compiled against 1.20.1-shaped API stubs and translated for a Fabric 1.21.1
     * host the way the game registers it there. Its per-mod interfaces come with it.
     */
    private static synchronized Map<String, byte[]> translatedMod() {
        if (translatedMod != null) return translatedMod;
        try {
            Path stubs = compile(List.of(ROOT.resolve("fakehost/io"), ROOT.resolve("fakehost-intermediary/old-api")), null);
            Path modOut = compile(List.of(ROOT.resolve("fakehost-intermediary/old-mod")), stubs);
            RetromodTransformer transformer = RetromodTransformer.getInstance();
            String savedTarget = RetromodVersion.TARGET_MC_VERSION;
            RetromodVersion.TARGET_MC_VERSION = "1.21.1";
            transformer.clearRedirectsForTesting();
            try {
                Pre1_20_5ServerNetworkingBridge.registerRedirects(transformer);
                new FabricClientNetworkingV1Shim().registerRedirects(transformer);
                new FabricNetworkingPolyfill().registerPolyfills(transformer);
                Map<String, byte[]> classes = new HashMap<>(transformer.getSyntheticClasses());
                try (Stream<Path> files = Files.walk(modOut)) {
                    for (Path file : files.filter(p -> p.toString().endsWith(".class")).toList()) {
                        String name = modOut.relativize(file).toString().replace(File.separatorChar, '/');
                        name = name.substring(0, name.length() - ".class".length());
                        classes.put(name, transformer.transformClass(Files.readAllBytes(file), name));
                    }
                }
                translatedMod = classes;
                return classes;
            } finally {
                transformer.clearRedirectsForTesting();
                RetromodVersion.TARGET_MC_VERSION = savedTarget;
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // Compiled apart from the test class path, so no other test sees a net/minecraft class.
    private static Path compile(List<Path> sourceRoots, Path classPath) throws IOException {
        Path out = tempFolder();
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn", "-Xlint:none",
                "-proc:none"));
        if (classPath != null) args.addAll(List.of("-cp", classPath.toString()));
        // A later root's file replaces the file with the same path in an earlier root.
        Map<Path, Path> sources = new java.util.LinkedHashMap<>();
        for (Path root : sourceRoots) {
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(path -> path.toString().endsWith(".java")).forEach(path -> sources.put(root.relativize(path), path));
            }
        }
        sources.values().forEach(path -> args.add(path.toString()));
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        if (javac.run(null, null, errors, args.toArray(new String[0])) != 0) {
            throw new IllegalStateException("The fake 1.21.1 host did not compile:\n" + errors);
        }
        return out;
    }

    /** A temporary folder deleted when the test JVM exits. */
    private static synchronized Path tempFolder() throws IOException {
        if (TEMP_FOLDERS.isEmpty()) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> TEMP_FOLDERS.forEach(IntermediaryHost::deleteTree)));
        }
        Path folder = Files.createTempDirectory("retromod-intermediary-host");
        TEMP_FOLDERS.add(folder);
        return folder;
    }

    private static void deleteTree(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException ignored) {
            // A folder the system already removed is fine.
        }
    }
}
