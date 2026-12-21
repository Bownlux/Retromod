/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.client.MinecraftClient;

import java.lang.reflect.Field;
import java.util.Map;

/** Client half of {@link Test100DecocraftShapes}: the host built the seat renderer the old entity renderer registry was given. */
public final class Test112ClientEntityRenderer implements Test {

    @Override
    public String description() {
        return "an entity renderer registered through the old renderer registry is built by the host";
    }

    @Override
    public TestResult run() {
        if (Test100DecocraftShapes.seat == null) return TestResult.fail("the common case did not register its seat");
        Object dispatcher = MinecraftClient.getInstance().getEntityRenderDispatcher();
        // The renderer map is read by reflection, because its field name differs between 26.x hosts.
        try {
            for (Class<?> type = dispatcher.getClass(); type != null; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (!Map.class.isAssignableFrom(field.getType())) continue;
                    field.setAccessible(true);
                    Object renderer = ((Map<?, ?>) field.get(dispatcher)).get(Test100DecocraftShapes.seat);
                    if (renderer == null) continue;
                    return renderer.getClass().getName().endsWith("SeatRenderer") ? TestResult.success()
                            : TestResult.fail("the seat has another renderer: " + renderer.getClass().getName());
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            return TestResult.fail("the host renderer map could not be read: " + e);
        }
        return TestResult.fail("the host built no renderer for the seat");
    }
}
