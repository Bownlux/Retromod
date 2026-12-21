/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2fStack;

/** 26.3's extractor constructor that shared a caller's pose stack, on 26.4, which builds every extractor with its own. */
public final class LegacyGuiExtractors {

    // The pose an old subclass passed to super(...), held until that constructor returns.
    private static final ThreadLocal<Matrix3x2fStack> PENDING = new ThreadLocal<>();
    private static volatile Field pose;

    private LegacyGuiExtractors() {}

    /** {@code new GuiGraphicsExtractor(minecraft, pose, state, mouseX, mouseY)}: 26.4's extractor drawing through that pose. */
    public static GuiGraphicsExtractor create(Minecraft minecraft, Matrix3x2fStack stack, GuiRenderState state, int mouseX, int mouseY) {
        GuiGraphicsExtractor graphics = new GuiGraphicsExtractor(minecraft, state, mouseX, mouseY);
        usePose(graphics, stack);
        return graphics;
    }

    /** Called where an old subclass's constructor called the removed super constructor, just before the 26.4 one. */
    public static void stashPose(Matrix3x2fStack stack) {
        PENDING.set(stack);
    }

    /** Called right after that super constructor returns, with the new extractor. */
    public static void claimPose(GuiGraphicsExtractor graphics) {
        Matrix3x2fStack stack = PENDING.get();
        PENDING.remove();
        if (stack != null) usePose(graphics, stack);
    }

    // The pose is a private final field; 26.3's constructor stored the caller's stack there, so draws moved with it.
    private static void usePose(GuiGraphicsExtractor graphics, Matrix3x2fStack stack) {
        try {
            Field field = pose;
            if (field == null) {
                field = GuiGraphicsExtractor.class.getDeclaredField("pose");
                field.setAccessible(true);
                pose = field;
            }
            field.set(graphics, stack);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            LegacyLog.warnOnce("extractor pose", "Retromod could not give an old mod's GUI extractor its own pose stack, so "
                    + "it draws without the mod's transforms: " + closed);
        }
    }
}
