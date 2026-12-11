/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.render.fluid;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import net.fabricmc.fabric.api.transfer.v1.client.fluid.FluidVariantRenderHandler;
import net.fabricmc.fabric.api.transfer.v1.client.fluid.FluidVariantRendering;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.material.Fluid;

/** The old sprite, name and fill members of Fabric API's {@code FluidVariantRendering} and its handlers, which 26.x dropped. */
public final class LegacyFluidVariantRendering {

    // The old members of each variant handler class, found once.
    private static final ClassValue<Own> OWN = new ClassValue<>() {
        @Override
        protected Own computeValue(Class<?> type) {
            return new Own(type);
        }
    };

    private LegacyFluidVariantRendering() {}

    /** {@code FluidVariantRendering.getSprites(variant)}: still, flowing and maybe overlay sprites, or null. */
    public static TextureAtlasSprite[] getSprites(FluidVariant variant) {
        if (variant == null) return null;
        return getSprites(FluidVariantRendering.getHandlerOrDefault(variant.getFluid()), variant);
    }

    /** {@code FluidVariantRendering.getSprite(variant)}: the still sprite, or null. */
    public static TextureAtlasSprite getSprite(FluidVariant variant) {
        TextureAtlasSprite[] sprites = getSprites(variant);
        return sprites == null || sprites.length == 0 ? null : sprites[0];
    }

    /** {@code FluidVariantRendering.getName(variant)}, which old Fabric API took from the variant's attributes. */
    public static Component getName(FluidVariant variant) {
        return FluidVariantAttributes.getName(variant);
    }

    /** {@code FluidVariantRendering.fillsFromTop(variant)}. */
    public static boolean fillsFromTop(FluidVariant variant) {
        if (variant == null) return false;
        return fillsFromTop(FluidVariantRendering.getHandlerOrDefault(variant.getFluid()), variant);
    }

    /** {@code handler.getSprites(variant)}: the handler's own old sprites, else the fluid's from its render handler or model. */
    public static TextureAtlasSprite[] getSprites(FluidVariantRenderHandler handler, FluidVariant variant) {
        Own own = own(handler);
        if (own != null && own.sprites != null && !own.failed) {
            try {
                return (TextureAtlasSprite[]) own.sprites.invoke(handler, variant);
            } catch (RuntimeException | LinkageError failure) {
                own.fail("gave its fluid sprites", failure);
            } catch (Throwable other) {
                throw rethrow(other);
            }
        }
        return fluidSprites(variant);
    }

    /** {@code handler.getSprite(variant)}: the first of the handler's sprites. */
    public static TextureAtlasSprite getSprite(FluidVariantRenderHandler handler, FluidVariant variant) {
        TextureAtlasSprite[] sprites = getSprites(handler, variant);
        return sprites == null || sprites.length == 0 ? null : sprites[0];
    }

    /** {@code handler.getName(variant)}: the handler's own old name, else the variant's. */
    public static Component getName(FluidVariantRenderHandler handler, FluidVariant variant) {
        Own own = own(handler);
        if (own != null && own.name != null && !own.failed) {
            try {
                return (Component) own.name.invoke(handler, variant);
            } catch (RuntimeException | LinkageError failure) {
                own.fail("gave its fluid name", failure);
            } catch (Throwable other) {
                throw rethrow(other);
            }
        }
        return getName(variant);
    }

    /** {@code handler.fillsFromTop(variant)}: the handler's own answer, else whether the fluid is lighter than air. */
    public static boolean fillsFromTop(FluidVariantRenderHandler handler, FluidVariant variant) {
        Own own = own(handler);
        if (own != null && own.fillsFromTop != null && !own.failed) {
            try {
                return (boolean) own.fillsFromTop.invoke(handler, variant);
            } catch (RuntimeException | LinkageError failure) {
                own.fail("said how its fluid fills", failure);
            } catch (Throwable other) {
                throw rethrow(other);
            }
        }
        return variant != null && FluidVariantAttributes.isLighterThanAir(variant);
    }

    /** {@code handler.getColor(variant)}, the 1.18 form without a level; 26.x's handler takes a level and position that may be null. */
    public static int getColor(FluidVariantRenderHandler handler, FluidVariant variant) {
        return handler.getColor(variant, null, null);
    }

    // The fluid's sprites as old Fabric API found them: from its fluid render handler, which Retromod keeps for old ones and
    // reads from the fluid's 26.x model for the rest.
    private static TextureAtlasSprite[] fluidSprites(FluidVariant variant) {
        Fluid fluid = variant == null ? null : variant.getFluid();
        if (fluid == null) return null;
        var handler = LegacyFluidHandlerRegistry.INSTANCE.get(fluid);
        return handler == null ? null : LegacyFluidRenders.getFluidSprites(handler, null, null, fluid.defaultFluidState());
    }

    private static Own own(Object handler) {
        return handler == null ? null : OWN.get(handler.getClass());
    }

    private static RuntimeException rethrow(Throwable other) {
        if (other instanceof Error error) throw error;
        return new IllegalStateException(other);
    }

    /** The old members one variant handler class declares, as handles that take the handler as an Object. */
    private static final class Own {
        final MethodHandle sprites;
        final MethodHandle name;
        final MethodHandle fillsFromTop;
        private final String type;
        private volatile boolean failed;

        Own(Class<?> type) {
            this.type = type.getName();
            sprites = find(type, "getSprites", TextureAtlasSprite[].class);
            name = find(type, "getName", Component.class);
            fillsFromTop = find(type, "fillsFromTop", boolean.class);
        }

        // A method of the handler's own class, opened because old handlers are often anonymous or package-private.
        private static MethodHandle find(Class<?> type, String name, Class<?> result) {
            try {
                Method method = type.getMethod(name, FluidVariant.class);
                if (method.getDeclaringClass().isInterface() || method.getReturnType() != result) return null;
                method.setAccessible(true);
                return MethodHandles.lookup().unreflect(method)
                        .asType(MethodType.methodType(result, Object.class, FluidVariant.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError none) {
                return null;
            }
        }

        // One line per handler class; its old members are not called again.
        void fail(String what, Throwable failure) {
            if (failed) return;
            failed = true;
            LegacyLog.warn("The old fluid variant handler " + type + " failed when it " + what + " (" + failure + "), so Retromod"
                    + " answers for it from the fluid's model from now on.");
        }
    }
}
