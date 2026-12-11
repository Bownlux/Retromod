package com.mojang.serialization;

import com.google.gson.JsonElement;

public class JsonOps implements DynamicOps<JsonElement> {
    public static final JsonOps INSTANCE = new JsonOps();
}
