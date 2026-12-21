/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.ResourceReloadListenerKeys;
import net.fabricmc.fabric.api.resource.SimpleResourceReloadListener;
import net.fabricmc.fabric.api.resource.conditions.v1.DefaultResourceConditions;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.util.profiler.Profiler;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/** Pre-1.20.5 resource conditions, removed reload listener ids and a reload listener with a profiler; Test121 checks the reload. */
public final class Test120OldResourceConditionsAndKeys implements Test {

    static final Identifier ALWAYS = new Identifier("retromod_test", "always");

    /** How often the old listener's load and apply ran. */
    static final AtomicInteger LOADS = new AtomicInteger();
    static final AtomicInteger APPLIES = new AtomicInteger();

    @Override
    public String description() {
        return "old resource conditions, reload listener ids and a profiler reload listener";
    }

    @Override
    public TestResult run() {
        // A condition registered as a predicate on the JSON object, as before 1.20.5.
        ResourceConditions.register(ALWAYS, json -> true);
        if (ResourceConditions.get(ALWAYS) == null) return TestResult.fail("the registered condition is unknown");
        JsonObject guarded = JsonParser.parseString("{\"fabric:load_conditions\":[{\"condition\":\"retromod_test:always\"},"
                + "{\"condition\":\"fabric:all_mods_loaded\",\"values\":[\"minecraft\"]}]}").getAsJsonObject();
        if (!ResourceConditions.objectMatchesConditions(guarded)) return TestResult.fail("the load conditions failed");
        JsonObject provider = DefaultResourceConditions.allModsLoaded("minecraft").toJson();
        if (!"fabric:all_mods_loaded".equals(provider.get("condition").getAsString())) {
            return TestResult.fail("the provider wrote " + provider);
        }

        // 26.x has no tags reload listener; the old id still reads as one.
        if (!new Identifier("minecraft", "tags").equals(ResourceReloadListenerKeys.TAGS)) {
            return TestResult.fail("TAGS read " + ResourceReloadListenerKeys.TAGS);
        }
        ResourceManagerHelper.get(ResourceType.SERVER_DATA).registerReloadListener(new OldReloadListener());
        return TestResult.success();
    }

    /** A 1.20.1 reload listener: load and apply take a profiler, which 26.x no longer passes. */
    static final class OldReloadListener implements SimpleResourceReloadListener<String> {
        @Override
        public Identifier getFabricId() {
            return new Identifier("retromod_test", "old_reload_listener");
        }

        @Override
        public Collection<Identifier> getFabricDependencies() {
            return List.of(ResourceReloadListenerKeys.TAGS);
        }

        @Override
        public CompletableFuture<String> load(ResourceManager manager, Profiler profiler, Executor executor) {
            profiler.push("retromod_test");
            profiler.pop();
            LOADS.incrementAndGet();
            return CompletableFuture.completedFuture("loaded");
        }

        @Override
        public CompletableFuture<Void> apply(String data, ResourceManager manager, Profiler profiler, Executor executor) {
            if ("loaded".equals(data)) APPLIES.incrementAndGet();
            return CompletableFuture.completedFuture(null);
        }
    }
}
