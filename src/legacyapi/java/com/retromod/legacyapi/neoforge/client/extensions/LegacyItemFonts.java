/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.extensions;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import net.minecraft.client.gui.Font;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions.FontContext;

/** An item's own font from its old {@code getFont} override, which NeoForge 26.4.0.34 and later no longer ask for. */
public final class LegacyItemFonts {

    // Each extension class's own getFont, or null when it kept NeoForge's default of no font.
    private static final ClassValue<MethodHandle> OWN_FONT = new ClassValue<>() {
        @Override
        protected MethodHandle computeValue(Class<?> type) {
            try {
                Method method = type.getMethod("getFont", ItemStack.class, FontContext.class);
                // Mods often write the extension as an anonymous class, whose public methods still need opening.
                if (!Modifier.isPublic(method.getDeclaringClass().getModifiers())) method.setAccessible(true);
                return MethodHandles.publicLookup().unreflect(method);
            } catch (ReflectiveOperationException | RuntimeException absent) {
                return null;
            }
        }
    };

    private LegacyItemFonts() {}

    /** {@code extensions.getFont(stack, context)}: the extension's own font, or null as NeoForge's default gave. */
    public static Font getFont(IClientItemExtensions extensions, ItemStack stack, FontContext context) {
        if (extensions == null) return null;
        MethodHandle own = OWN_FONT.get(extensions.getClass());
        if (own == null) return null;
        try {
            return (Font) own.invoke(extensions, stack, context);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable checked) {
            throw new IllegalStateException(checked);
        }
    }

    /** An override's {@code super.getFont(stack, context)}: NeoForge's default, no font of its own. */
    public static Font defaultFont(IClientItemExtensions extensions, ItemStack stack, FontContext context) {
        return null;
    }

    /** {@code ClientHooks.getTooltipFont(stack, fallback)}. */
    public static Font getTooltipFont(ItemStack stack, Font fallback) {
        return fontOr(stack, FontContext.TOOLTIP, fallback);
    }

    /** {@code ClientHooks.getItemCountFont(stack, fallback)}. */
    public static Font getItemCountFont(ItemStack stack, Font fallback) {
        return fontOr(stack, FontContext.ITEM_COUNT, fallback);
    }

    /** {@code ClientHooks.getSelectedNameFont(stack, fallback)}. */
    public static Font getSelectedNameFont(ItemStack stack, Font fallback) {
        return fontOr(stack, FontContext.SELECTED_ITEM_NAME, fallback);
    }

    private static Font fontOr(ItemStack stack, FontContext context, Font fallback) {
        Font own = getFont(IClientItemExtensions.of(stack), stack, context);
        return own != null ? own : fallback;
    }
}
