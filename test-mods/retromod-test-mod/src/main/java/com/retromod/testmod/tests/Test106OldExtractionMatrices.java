/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestPhases;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.List;

/**
 * Fabric API 1.21.9 to 1.21.11's extraction context matrices, which 26.1 dropped. The callback keeps what the first
 * frame read, then runs a first-frame check that passes only for a real view matrix and a perspective cull projection.
 */
public final class Test106OldExtractionMatrices implements Test {

    private static volatile boolean read;
    private static volatile Matrix4fc view;
    private static volatile Matrix4fc cull;
    private static volatile Throwable failure;

    @Override
    public String description() {
        return "an old END_EXTRACTION callback is registered; the first-frame phase checks what it read";
    }

    @Override
    public TestResult run() {
        // The world package came with Fabric API for 1.21.9; older hosts have no such event.
        if (!hostHas("net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext")
                && !hostHas("net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext")) {
            return TestResult.success();
        }
        try {
            WorldRenderEvents.END_EXTRACTION.register(Test106OldExtractionMatrices::read);
            return TestResult.success();
        } catch (Throwable t) {
            return TestResult.fail(t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void read(WorldExtractionContext context) {
        if (read) return;
        read = true;
        try {
            view = new Matrix4f(context.viewMatrix());
            cull = new Matrix4f(context.cullProjectionMatrix());
        } catch (Throwable t) {
            failure = t;
        }
        TestPhases.run("first-frame", List.of(new Check()));
    }

    /** Passes when the first frame read a rotation for the view and a perspective projection for culling. */
    static final class Check implements Test {
        @Override
        public String description() {
            return "an old END_EXTRACTION callback read the view and cull projection matrices";
        }

        @Override
        public TestResult run() {
            if (failure != null) return TestResult.fail(failure.getClass().getSimpleName() + ": " + failure.getMessage());
            if (view == null || cull == null) return TestResult.fail("the first frame read no matrices");
            String values = "view det=" + view.determinant() + ", cull m23=" + cull.m23() + " m33=" + cull.m33();
            System.out.println("[Retromod-Test] Test106 extraction matrices: " + values);
            // The view is the camera's rotation, so its determinant is 1; the identity fallback has no perspective.
            if (Math.abs(view.determinant() - 1f) > 1e-3f) return TestResult.fail("the view is no rotation: " + values);
            if (cull.m23() != -1f || cull.m33() != 0f) return TestResult.fail("the cull projection is no perspective: " + values);
            return TestResult.success();
        }
    }

    private static boolean hostHas(String name) {
        try {
            Class.forName(name, false, Test106OldExtractionMatrices.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
