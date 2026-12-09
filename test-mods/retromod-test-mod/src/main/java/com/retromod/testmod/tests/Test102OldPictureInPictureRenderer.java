/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.class_11239;
import net.minecraft.class_11256;
import net.minecraft.class_11661;
import net.minecraft.class_11684;
import net.minecraft.client.util.math.MatrixStack;

import java.lang.reflect.Method;

/**
 * #451: Item Interactions draws its carried item through a picture-in-picture renderer of the 1.21.9 to 26.1 shape.
 * 26.2 builds renderers without a buffer source and hands the draw the storage it renders, so the old draw has to
 * run once and submit into that storage.
 */
public final class Test102OldPictureInPictureRenderer implements Test {

    @Override
    public String description() {
        return "#451 an old picture-in-picture renderer builds and draws into the storage the host hands it";
    }

    @Override
    public TestResult run() {
        // The repair is for 26.2's renderer; older hosts draw the old shape themselves.
        if (Test101IconButtonBuilder.hostBefore("26.2")) return TestResult.success();
        try {
            String failure = Draw.once();
            return failure == null ? TestResult.success() : TestResult.fail(failure);
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            return TestResult.fail(cause.getClass().getSimpleName() + ": " + cause.getMessage());
        }
    }

    /** Holds the renderer, so a host without these classes fails this case instead of loading the suite. */
    private static final class Draw {
        static String once() throws ReflectiveOperationException {
            OldRenderer renderer = new OldRenderer();
            Object storage = Class.forName("net.minecraft.client.renderer.SubmitNodeStorage").getConstructor().newInstance();
            Method draw = hostDraw(renderer.getClass());
            if (draw == null) return "the renderer has no 26.x renderToTexture(state, pose, collector)";
            draw.setAccessible(true);
            draw.invoke(renderer, new OldState(), new MatrixStack(), storage);
            renderer.close();
            if (renderer.draws != 1) return "the old draw ran " + renderer.draws + " times";
            return renderer.storage == storage ? null : "the old draw submitted into its own storage, which nothing renders";
        }
    }

    /** The draw the 26.x host calls, declared by Retromod's rebuilt base above the mod's class. */
    private static Method hostDraw(Class<?> type) {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            for (Method method : at.getDeclaredMethods()) {
                if (method.getName().equals("renderToTexture") && method.getParameterCount() == 3) return method;
            }
        }
        return null;
    }

    /** The state the renderer draws. */
    static final class OldState implements class_11256 {
    }

    /** A renderer as a 1.21.9 to 26.1 mod writes it: its own storage and dispatcher, rendered and closed by itself. */
    static final class OldRenderer extends class_11239<OldState> {
        int draws;
        Object storage;

        OldRenderer() {
            super(null);
        }

        @Override
        public Class<OldState> method_70903() {
            return OldState.class;
        }

        @Override
        protected void method_70905(OldState state, MatrixStack poseStack) {
            draws++;
            class_11661 own = new class_11661();
            storage = own;
            class_11684 dispatcher = new class_11684(own, null, field_59933, null, null, null, null);
            dispatcher.method_73002();
            dispatcher.close();
        }

        @Override
        protected String method_70906() {
            return "retromod_test_mod_pip";
        }
    }
}
