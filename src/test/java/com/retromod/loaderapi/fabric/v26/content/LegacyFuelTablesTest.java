/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content;

import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** The old fuel events and fuel table on a fake 26.3 host, which keeps fuel in the cooking_fuel item component. */
class LegacyFuelTablesTest {

    private static final String TABLES = "com.retromod.loaderapi.fabric.v26.content.LegacyFuelTables";
    private static final String SHARED = "com.retromod.loaderapi.fabric.v26.content.shared.";

    @Test
    @DisplayName("What the build event adds and the exclusions event leaves becomes a cooking_fuel component at each build")
    void eventFuelsBecomeComponents() throws Throwable {
        try (FakeHost host = FakeHost.start()) {
            Object planks = item(host, "mod_planks");
            Object charcoal = item(host, "mod_charcoal");
            Object plain = item(host, "mod_plain");
            List<Integer> smeltTimes = new ArrayList<>();
            // Architectury's shape: one callback adds every item with its time, another removes those registered with -1.
            register(host, "buildEvent", SHARED + "LegacyFuelBuildCallback", (builder, context) -> {
                smeltTimes.add((Integer) invoke(context, "baseSmeltTime"));
                call(host, TABLES, "add", builder, planks, 300);
                call(host, TABLES, "add", builder, charcoal, 1600);
                call(host, TABLES, "add", builder, plain, 100);
            });
            register(host, "exclusionsEvent", SHARED + "LegacyFuelExclusionsCallback",
                    (builder, context) -> table(builder).keySet().remove(plain));

            Map<String, Map<String, String>> components = build(host, planks, charcoal, plain);

            assertEquals("fuel constant 300 at reference minecraft:context_float_provider / minecraft:cooking/speed_default",
                    components.get("mod_planks").get("cooking_fuel"));
            assertEquals("fuel constant 1600 at reference minecraft:context_float_provider / minecraft:cooking/speed_default",
                    components.get("mod_charcoal").get("cooking_fuel"));
            assertTrue(components.get("mod_plain").isEmpty(), "an item the exclusions removed burns no longer");
            assertEquals(List.of(200), smeltTimes, "26.1's table was built for a 200 tick smelt time");

            // Each build starts from an empty builder and runs the events again, as each old table build did.
            build(host, planks);
            assertEquals(List.of(200, 200), smeltTimes);
        }
    }

    @Test
    @DisplayName("The builder's table is the fastutil map old mods read as its values field, and the last time added wins")
    void builderTableIsTheValuesMap() throws Throwable {
        try (FakeHost host = FakeHost.start()) {
            Object item = item(host, "mod_log");
            List<Object> seen = new ArrayList<>();
            register(host, "buildEvent", SHARED + "LegacyFuelBuildCallback", (builder, context) -> {
                call(host, TABLES, "add", builder, item, 300);
                call(host, TABLES, "add", builder, item, 250);
                seen.add(table(builder));
            });
            build(host, item);
            assertEquals("it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap", seen.get(0).getClass().getName());
            assertEquals(Map.of(item, 250), seen.get(0));
        }
    }

    @Test
    @DisplayName("A level's table remembers its level; a connection's and the vanilla table are bound to none")
    void tablesKeepTheirWorld() throws Throwable {
        try (FakeHost host = FakeHost.start()) {
            Object level = host.type("net.minecraft.world.level.Level").getConstructor().newInstance();
            assertSame(level, ((Supplier<?>) call(host, TABLES, "fuelValues", level)).get());
            assertNull(((Supplier<?>) call(host, TABLES, "fuelValues", new Object())).get());
            assertNull(((Supplier<?>) call(host, TABLES, "vanillaBurnTimes", null, null)).get());
        }
    }

    @Test
    @DisplayName("A furnace's own table is bound to the furnace in the level it was asked for, else to that level alone")
    void furnaceTableKeepsTheFurnace() throws Throwable {
        try (FakeHost host = FakeHost.start()) {
            Class<?> levelType = host.type("net.minecraft.world.level.Level");
            Object level = levelType.getConstructor().newInstance();
            Object furnace = host.type("net.minecraft.world.level.block.entity.BlockEntity").getConstructor(levelType).newInstance(level);
            assertSame(furnace, ((Supplier<?>) call(host, TABLES, "furnaceFuelValues", furnace, level)).get(),
                    "the read then uses the furnace's own block, as the host's does");

            Object otherLevel = levelType.getConstructor().newInstance();
            assertSame(otherLevel, ((Supplier<?>) call(host, TABLES, "furnaceFuelValues", furnace, otherLevel)).get(),
                    "a furnace in another level is not the one the host asked about");
        }
    }

    /** One old fuel callback, as an old mod's lambda arrives: the builder and the context. */
    private interface Callback {
        void accept(Object builder, Object context) throws Throwable;
    }

    private static void register(FakeHost host, String event, String callbackType, Callback body) throws Throwable {
        Class<?> type = host.type(callbackType);
        Object callback = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) return method.getName().equals("hashCode") ? 0 : method.invoke(body, args);
            body.accept(args[0], args[1]);
            return null;
        });
        Object handlers = call(host, TABLES, event);
        handlers.getClass().getMethod("register", Object.class).invoke(handlers, callback);
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Integer> table(Object builder) {
        return (Map<Object, Integer>) ((Supplier<?>) builder).get();
    }

    private static Object item(FakeHost host, String name) throws Exception {
        return host.type("net.minecraft.world.item.Item").getConstructor(String.class).newInstance(name);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, String>> build(FakeHost host, Object... items) throws Throwable {
        return (Map<String, Map<String, String>>) call(host, "fixture.FakeComponents", "build", List.of(items));
    }

    private static Object invoke(Object target, String method) throws Exception {
        Method found = target.getClass().getMethod(method);
        found.setAccessible(true);
        return found.invoke(target);
    }

    /** Calls a public static method by name and argument count, in the fake host's loader. */
    private static Object call(FakeHost host, String className, String method, Object... args) throws Throwable {
        for (Method candidate : host.type(className).getMethods()) {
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
}
