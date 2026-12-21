/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;

/** The pre-1.20.5 Fabric API {@code ConditionJsonProvider}: a load condition that writes itself as JSON. */
public interface LegacyConditionJsonProvider {

    /** The condition's type id, such as {@code fabric:all_mods_loaded}. */
    Identifier getConditionId();

    /** Adds the condition's own fields to {@code object}. */
    void writeParameters(JsonObject object);

    /** The whole condition object: its type id, then its fields. */
    default JsonObject toJson() {
        JsonObject object = new JsonObject();
        object.addProperty(LegacyResourceConditions.CONDITION_ID_KEY, getConditionId().toString());
        writeParameters(object);
        return object;
    }

    /** Adds {@code conditions} to a data file's object; nothing is added for none. */
    static void write(JsonObject object, LegacyConditionJsonProvider... conditions) {
        if (conditions == null || conditions.length == 0) return;
        // A second list would silently replace the first, so it is refused as it was before.
        if (object.has(LegacyResourceConditions.CONDITIONS_KEY)) {
            throw new IllegalArgumentException("The object already has load conditions: " + object);
        }
        JsonArray array = new JsonArray();
        for (LegacyConditionJsonProvider condition : conditions) array.add(condition.toJson());
        object.add(LegacyResourceConditions.CONDITIONS_KEY, array);
    }
}
