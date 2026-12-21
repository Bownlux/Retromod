/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
import net.minecraft.resources.Identifier;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Predicate;

/** The pre-1.20.5 Fabric API {@code ResourceConditions} JSON helpers, answered by the host's typed conditions. */
public final class LegacyResourceConditions {

    /** Where a data file lists its load conditions, unchanged since 1.19. */
    public static final String CONDITIONS_KEY = "fabric:load_conditions";

    /** The key of a condition's type id inside one condition object. */
    public static final String CONDITION_ID_KEY = "condition";

    // The host's test takes a registry lookup whose type differs between 26.x hosts, so it is found by name.
    private static volatile Method hostTest;

    private LegacyResourceConditions() {}

    /** Old {@code CONDITION_ID_KEY}, for a mod that read the field instead of inlining it. */
    public static String conditionIdKey() {
        return CONDITION_ID_KEY;
    }

    /** Old {@code get(id)}: a predicate for a registered condition type, or null for an unknown id. */
    public static Predicate<JsonObject> get(Identifier id) {
        if (ResourceConditions.getConditionType(id) == null) return null;
        return condition -> conditionMatches(withId(condition, id));
    }

    /** Old {@code objectMatchesConditions(object)}: true when the object has no conditions or all of them pass. */
    public static boolean objectMatchesConditions(JsonObject object) {
        JsonElement conditions = object.get(CONDITIONS_KEY);
        if (conditions == null) return true;
        if (!conditions.isJsonArray()) {
            throw new JsonParseException(CONDITIONS_KEY + " must be an array of conditions, found " + conditions);
        }
        return conditionsMatch(conditions.getAsJsonArray(), true);
    }

    /** Old {@code conditionsMatch(conditions, and)}: all of them with {@code and}, else any of them. */
    public static boolean conditionsMatch(JsonArray conditions, boolean and) {
        for (JsonElement element : conditions) {
            if (!element.isJsonObject()) {
                throw new JsonParseException("A resource condition must be a JSON object, found " + element);
            }
            if (conditionMatches(element.getAsJsonObject()) != and) return !and;
        }
        return and;
    }

    /** Old {@code conditionMatches(condition)}: decodes the object with the host's codec and tests it. */
    public static boolean conditionMatches(JsonObject condition) {
        ResourceCondition parsed = ResourceCondition.CODEC.parse(JsonOps.INSTANCE, condition)
                .getOrThrow(message -> new JsonParseException("Could not read the resource condition " + condition
                        + ": " + message));
        return test(parsed);
    }

    /** Tests a host condition without a registry lookup, as old JSON conditions were tested. */
    static boolean test(ResourceCondition condition) {
        try {
            return (Boolean) hostTest().invoke(condition, (Object) null);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) throw runtime;
            if (e.getCause() instanceof Error error) throw error;
            throw new IllegalStateException("Retromod could not test the resource condition " + condition, e.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Retromod could not test the resource condition " + condition, e);
        }
    }

    private static Method hostTest() {
        Method found = hostTest;
        if (found != null) return found;
        for (Method method : ResourceCondition.class.getMethods()) {
            if (method.getName().equals("test") && method.getParameterCount() == 1
                    && method.getReturnType() == boolean.class) {
                hostTest = method;
                return method;
            }
        }
        throw new IllegalStateException("Fabric API's ResourceCondition has no test method Retromod recognizes");
    }

    // A predicate from get(id) was handed a condition object; one written without its id gets it added.
    private static JsonObject withId(JsonObject condition, Identifier id) {
        if (condition.has(CONDITION_ID_KEY)) return condition;
        JsonObject copy = condition.deepCopy();
        copy.addProperty(CONDITION_ID_KEY, id.toString());
        return copy;
    }
}
