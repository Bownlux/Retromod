package retromodcensus.probe;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Writes every registry entry the server holds to census-probe.tsv once the server has started. */
public final class RegistryProbe implements net.fabricmc.api.ModInitializer {
    private static final String TAG = "[RMCENSUS-PROBE] ";
    private static final Pattern REGISTRY_KEY = Pattern.compile("/ ([a-z0-9_.\\-]+:[a-z0-9_./\\-]+)\\]");

    @Override
    public void onInitialize() {
        // Reflection keeps the probe free of a compile-time Fabric API version; any version since 1.16 has this event.
        try {
            Class<?> events = Class.forName("net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents");
            Class<?> listenerType = Class.forName(events.getName() + "$ServerStarted");
            Object event = events.getField("SERVER_STARTED").get(null);
            InvocationHandler handler = (proxy, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    return objectMethod(proxy, method, args);
                }
                dumpSafely(args[0]);
                return null;
            };
            Object listener = Proxy.newProxyInstance(listenerType.getClassLoader(), new Class<?>[] {listenerType}, handler);
            Class.forName("net.fabricmc.fabric.api.event.Event").getMethod("register", Object.class).invoke(event, listener);
        } catch (ReflectiveOperationException | LinkageError e) {
            System.out.println(TAG + "skipped: Fabric API lifecycle events are not available (" + e + ")");
        }
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        switch (method.getName()) {
            case "equals":
                return proxy == args[0];
            case "hashCode":
                return System.identityHashCode(proxy);
            default:
                return "RegistryProbe listener";
        }
    }

    private static void dumpSafely(Object server) {
        try {
            dump(server);
        } catch (Throwable t) {
            System.out.println(TAG + "failed: " + t);
        }
    }

    private static void dump(Object server) throws Exception {
        Set<String> rows = new TreeSet<>();
        int registries = 0;
        // Built-in registries are the static fields of BuiltInRegistries; names are Mojang's on 26.1+, intermediary before.
        Class<?> builtIn = firstClass("net.minecraft.core.registries.BuiltInRegistries", "net.minecraft.class_7923");
        for (Field field : builtIn.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && addRegistry(rows, field.get(null), field.getName().toLowerCase())) {
                registries++;
            }
        }
        // Data-driven registries (worldgen, enchantments and the like) come from registryAccess().registries().
        Object access = call(server, "registryAccess", "method_30611");
        Object stream = call(access, "registries", "method_40311");
        for (Object entry : ((Stream<?>) stream).toList()) {
            Object key = null;
            Object value = null;
            for (RecordComponent component : entry.getClass().getRecordComponents()) {
                Method accessor = component.getAccessor();
                accessor.setAccessible(true);
                Object part = accessor.invoke(entry);
                if (part != null && part.toString().startsWith("ResourceKey[")) {
                    key = part;
                } else {
                    value = part;
                }
            }
            if (value != null && addRegistry(rows, value, key == null ? "unknown" : registryName(key.toString(), "unknown"))) {
                registries++;
            }
        }
        // The census reads this file from the game folder; one registry and entry id per line.
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(Paths.get("census-probe.tsv"), StandardCharsets.UTF_8))) {
            for (String row : rows) {
                out.println(row);
            }
        } catch (IOException e) {
            System.out.println(TAG + "could not write census-probe.tsv: " + e);
            return;
        }
        System.out.println(TAG + "wrote " + rows.size() + " entries from " + registries + " registries to census-probe.tsv");
    }

    private static boolean addRegistry(Set<String> rows, Object registry, String fallbackName) {
        if (registry == null) {
            return false;
        }
        Object keys;
        try {
            keys = call(registry, "keySet", "method_10235");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
        if (!(keys instanceof Set<?>)) {
            return false;
        }
        String name = registryName(registry.toString(), fallbackName);
        for (Object id : (Set<?>) keys) {
            rows.add(name + "\t" + id);
        }
        return true;
    }

    /** Reads the registry id out of a toString like "Registry[ResourceKey[minecraft:root / minecraft:block] (Stable)]". */
    private static String registryName(String text, String fallback) {
        Matcher m = REGISTRY_KEY.matcher(text);
        return m.find() ? m.group(1) : fallback;
    }

    private static Class<?> firstClass(String... names) throws ClassNotFoundException {
        for (String name : names) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException ignored) {
                // Try the next naming scheme.
            }
        }
        throw new ClassNotFoundException(String.join(" or ", List.of(names)));
    }

    /** Calls a public no-argument method by its Mojang name, or by its intermediary name on older Fabric servers. */
    private static Object call(Object target, String... names) throws ReflectiveOperationException {
        for (String name : names) {
            try {
                Method method = target.getClass().getMethod(name);
                method.setAccessible(true);
                return method.invoke(target);
            } catch (NoSuchMethodException ignored) {
                // Try the next naming scheme.
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "." + names[0]);
    }
}
