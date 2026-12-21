/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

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

/** A fake 26.x host for the batch V1 to V4 helpers, in its own class loader. */
final class V0FakeHost implements AutoCloseable {

    /** The two renderer registry shapes: Fabric API's on 26.1 to 26.3, the client registries through batch H4 on 26.4. */
    enum Shape {
        FABRIC_API_RENDERERS("host-263"), CLIENT_REGISTRIES("host-264");

        private final String overlay;

        Shape(String overlay) {
            this.overlay = overlay;
        }
    }

    static final String FIXTURES = "fixture.V0Fixtures";
    private static final Path SOURCES = Path.of("src/test/resources/loaderapi/fakehost-v0");
    private static final Map<Shape, Path> COMPILED = new HashMap<>();

    private final URLClassLoader loader;

    private V0FakeHost(URLClassLoader loader) {
        this.loader = loader;
    }

    /** A fresh host of {@code shape}: a new class loader, so every static field starts empty. */
    static V0FakeHost start(Shape shape) throws IOException {
        List<URL> urls = new ArrayList<>();
        // The fakes come first, so the 26.4 stand-in for batch H4 wins over the real class.
        urls.add(compiled(shape).toUri().toURL());
        urls.add(Path.of("target/classes").toUri().toURL());
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (entry.contains("/org/ow2/asm/") || entry.contains("/org/slf4j/")
                    || entry.contains("/com/google/code/gson/")) {
                urls.add(Path.of(entry).toUri().toURL());
            }
        }
        return new V0FakeHost(new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader()));
    }

    // Compiled apart from the test class path, so no other test sees a net/minecraft class.
    private static synchronized Path compiled(Shape shape) throws IOException {
        Path out = COMPILED.get(shape);
        if (out != null) return out;
        out = Files.createTempDirectory("retromod-v0host");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn",
                "-Xlint:none", "-proc:none"));
        for (Path root : List.of(SOURCES.resolve("host"), SOURCES.resolve(shape.overlay))) {
            try (Stream<Path> files = Files.walk(root)) {
                files.filter(path -> path.toString().endsWith(".java")).forEach(path -> args.add(path.toString()));
            }
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        if (javac.run(null, null, errors, args.toArray(new String[0])) != 0) {
            throw new IllegalStateException("The V0 fake host did not compile:\n" + errors);
        }
        COMPILED.put(shape, out);
        return out;
    }

    Class<?> type(String binaryName) throws ClassNotFoundException {
        return Class.forName(binaryName, true, loader);
    }

    /** Calls a static method by name and argument count, package-private ones included. */
    Object call(String className, String method, Object... args) throws Throwable {
        for (Method candidate : type(className).getDeclaredMethods()) {
            if (candidate.getName().equals(method) && candidate.getParameterCount() == args.length) {
                candidate.setAccessible(true);
                try {
                    return candidate.invoke(null, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new NoSuchMethodException(className + "." + method + " with " + args.length + " arguments");
    }

    /** Calls a public instance method by name and argument count. */
    Object invoke(Object target, String method, Object... args) throws Throwable {
        for (Method candidate : target.getClass().getMethods()) {
            if (candidate.getName().equals(method) && candidate.getParameterCount() == args.length) {
                candidate.setAccessible(true);
                try {
                    return candidate.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + method + " with " + args.length + " arguments");
    }

    Object field(String className, String name) throws ReflectiveOperationException {
        return type(className).getField(name).get(null);
    }

    /** What the fake host and fixtures recorded. */
    @SuppressWarnings("unchecked")
    List<String> events() throws ReflectiveOperationException {
        return List.copyOf((List<String>) field(FIXTURES, "EVENTS"));
    }

    @Override
    public void close() throws IOException {
        loader.close();
    }
}
