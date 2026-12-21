/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot;

import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rebuilt pre-1.20.5 resource condition helpers answer through the host's condition codec on the fake host. */
class LegacyResourceConditionsTest {

    private static final String CONDITIONS = "com.retromod.legacyapi.fabric.resource.LegacyResourceConditions";
    private static final String DEFAULTS = "com.retromod.legacyapi.fabric.resource.LegacyDefaultResourceConditions";
    private static final String PROVIDER = "com.retromod.legacyapi.fabric.resource.LegacyConditionJsonProvider";

    @Test
    @DisplayName("An object's load conditions pass only when all of them do, and an object without any passes")
    void objectMatchesConditions() throws Throwable {
        try (FakeHost fake = FakeHost.start()) {
            assertEquals(true, call(fake, "objectMatchesConditions", json(fake, "{}")));
            assertEquals(true, call(fake, "objectMatchesConditions",
                    json(fake, "{\"fabric:load_conditions\":[{\"condition\":\"test:pass\"}]}")));
            assertEquals(false, call(fake, "objectMatchesConditions", json(fake,
                    "{\"fabric:load_conditions\":[{\"condition\":\"test:pass\"},{\"condition\":\"test:fail\"}]}")));
        }
    }

    @Test
    @DisplayName("A list of conditions passes as all of them or as any of them")
    void conditionsMatchAndOr() throws Throwable {
        try (FakeHost fake = FakeHost.start()) {
            Object both = array(fake, "[{\"condition\":\"test:pass\"},{\"condition\":\"test:fail\"}]");
            assertEquals(false, call(fake, "conditionsMatch", both, true));
            assertEquals(true, call(fake, "conditionsMatch", both, false));
        }
    }

    @Test
    @DisplayName("get answers a predicate for a known id, which adds the id when the object lacks it, and null for an unknown one")
    @SuppressWarnings("unchecked")
    void getReturnsAPredicate() throws Throwable {
        try (FakeHost fake = FakeHost.start()) {
            Predicate<Object> pass = (Predicate<Object>) call(fake, "get", id(fake, "test:pass"));
            assertEquals(true, pass.test(json(fake, "{}")));
            assertNull(call(fake, "get", id(fake, "test:unknown")));
        }
    }

    @Test
    @DisplayName("An unknown condition fails as a JSON error, as it did before")
    void unknownConditionFails() throws Throwable {
        try (FakeHost fake = FakeHost.start()) {
            Throwable thrown = assertThrows(Throwable.class,
                    () -> call(fake, "conditionMatches", json(fake, "{\"condition\":\"test:unknown\"}")));
            assertEquals("com.google.gson.JsonParseException", thrown.getClass().getName());
        }
    }

    @Test
    @DisplayName("Default providers write the condition objects 26.x reads, and write refuses a second list")
    void defaultProvidersWriteTheHostShape() throws Throwable {
        try (FakeHost fake = FakeHost.start()) {
            Class<?> defaults = fake.type(DEFAULTS);
            Class<?> provider = fake.type(PROVIDER);
            // Each method is looked up alone, because the fake host lacks types other methods of the class name.
            MethodType byIds = MethodType.methodType(provider, String[].class);
            Object all = MethodHandles.publicLookup().findStatic(defaults, "allModsLoaded", byIds).asFixedArity()
                    .invoke((Object) new String[]{"a", "b"});
            Object any = MethodHandles.publicLookup().findStatic(defaults, "anyModLoaded", byIds).asFixedArity()
                    .invoke((Object) new String[]{"c"});
            Object not = MethodHandles.publicLookup().findStatic(defaults, "not", MethodType.methodType(provider, provider))
                    .invoke(any);
            assertEquals("{\"condition\":\"fabric:all_mods_loaded\",\"values\":[\"a\",\"b\"]}",
                    provider.getMethod("toJson").invoke(all).toString());
            assertEquals("{\"condition\":\"fabric:not\",\"value\":{\"condition\":\"fabric:any_mods_loaded\",\"values\":[\"c\"]}}",
                    provider.getMethod("toJson").invoke(not).toString());

            Object target = json(fake, "{}");
            Object list = java.lang.reflect.Array.newInstance(provider, 1);
            java.lang.reflect.Array.set(list, 0, all);
            Method write = provider.getMethod("write", target.getClass(), list.getClass());
            write.invoke(null, target, list);
            assertTrue(target.toString().startsWith("{\"fabric:load_conditions\":[{\"condition\":\"fabric:all_mods_loaded\""));
            InvocationTargetException twice = assertThrows(InvocationTargetException.class, () -> write.invoke(null, target, list));
            assertEquals(IllegalArgumentException.class, twice.getCause().getClass());
        }
    }

    private static Object call(FakeHost fake, String name, Object... args) throws Throwable {
        for (Method method : fake.type(CONDITIONS).getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                try {
                    return method.invoke(null, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Object json(FakeHost fake, String text) throws Exception {
        Object element = fake.type("com.google.gson.JsonParser").getMethod("parseString", String.class).invoke(null, text);
        return element.getClass().getMethod("getAsJsonObject").invoke(element);
    }

    private static Object array(FakeHost fake, String text) throws Exception {
        Object element = fake.type("com.google.gson.JsonParser").getMethod("parseString", String.class).invoke(null, text);
        return element.getClass().getMethod("getAsJsonArray").invoke(element);
    }

    private static Object id(FakeHost fake, String text) throws Exception {
        String[] parts = text.split(":", 2);
        return fake.type("net.minecraft.resources.Identifier").getMethod("fromNamespaceAndPath", String.class,
                String.class).invoke(null, parts[0], parts[1]);
    }
}
