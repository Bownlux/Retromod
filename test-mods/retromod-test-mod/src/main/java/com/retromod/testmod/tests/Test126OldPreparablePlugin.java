/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.fabricmc.loader.api.FabricLoader;

/** A 1.20.1 preparable model loading plugin: its loader reads the resource manager and its plugin gets the loaded data. */
public final class Test126OldPreparablePlugin implements Test {

    /** What the plugin received, which only a client loading its models hands over. */
    static volatile Object received;

    @Override
    public String description() {
        return "a 1.20.1 preparable model loading plugin and data loader, both lambdas";
    }

    @Override
    public TestResult run() {
        // The model loading API is client-only on 26.x.
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return TestResult.success();
        register();
        return TestResult.success();
    }

    private static void register() {
        PreparableModelLoadingPlugin.DataLoader<String> loader = (manager, executor) ->
                CompletableFuture.supplyAsync(() -> manager != null ? "read the resource manager" : "no resource manager", executor);
        PreparableModelLoadingPlugin<String> plugin = (data, pluginContext) -> received = data;
        PreparableModelLoadingPlugin.register(loader, plugin);
    }

    /** At world join, after the client loaded its models: the plugin got what the loader read. */
    public static Test checkOnWorldJoin() {
        return new Test() {
            @Override
            public String description() {
                return "the old preparable plugin got the data its old loader read";
            }

            @Override
            public TestResult run() {
                if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) return TestResult.success();
                return "read the resource manager".equals(received) ? TestResult.success()
                        : TestResult.fail("the plugin received " + received);
            }
        };
    }
}
