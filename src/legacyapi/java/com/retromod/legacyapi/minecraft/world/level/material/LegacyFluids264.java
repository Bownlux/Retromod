/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.material;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;

/** The fluid calls 26.4 reshaped when a fluid's source and flowing forms became one fluid; it links only on 26.4 and newer. */
public final class LegacyFluids264 {

    // A mod fluid class's own 26.3 getSource() or getFlowing() that returns a Fluid, looked up once per class.
    private static final ClassValue<MethodHandle> OWN_SOURCE = ownGetter("getSource");
    private static final ClassValue<MethodHandle> OWN_FLOWING = ownGetter("getFlowing");

    private LegacyFluids264() {}

    /** {@code fluid.getSource(falling)}: the source state; 26.4 keeps no falling source, so the flag has nothing to set. */
    public static FluidState getSource(FlowingFluid fluid, boolean falling) {
        Fluid source = getSource(fluid);
        return source instanceof FlowingFluid flowing ? flowing.getSource() : source.defaultFluidState();
    }

    /** {@code fluid.getSource()} as a Fluid: a mod fluid's own answer, else the fluid, which is its own source now. */
    public static Fluid getSource(FlowingFluid fluid) {
        return own(OWN_SOURCE, fluid);
    }

    /** {@code fluid.getFlowing()} as a Fluid: a mod fluid's own answer, else the fluid, which is its own flowing form now. */
    public static Fluid getFlowing(FlowingFluid fluid) {
        return own(OWN_FLOWING, fluid);
    }

    /** {@code fluid.is(tag)}: the fluid's registry entry is in the tag, as 26.3 answered. */
    public static boolean is(Fluid fluid, TagKey<Fluid> tag) {
        return fluid.builtInRegistryHolder().is(tag);
    }

    private static Fluid own(ClassValue<MethodHandle> getter, Fluid fluid) {
        MethodHandle own = getter.get(fluid.getClass());
        if (own == null) return fluid;
        try {
            Fluid answer = (Fluid) own.invoke(fluid);
            return answer != null ? answer : fluid;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("A mod fluid's own " + fluid.getClass().getName() + " getter failed", failure);
        }
    }

    // 26.4's vanilla fluids declare only the FluidState form, so only a class compiled before 26.4 has one.
    private static ClassValue<MethodHandle> ownGetter(String name) {
        return new ClassValue<>() {
            @Override
            protected MethodHandle computeValue(Class<?> type) {
                try {
                    return MethodHandles.publicLookup().findVirtual(type, name, MethodType.methodType(Fluid.class));
                } catch (NoSuchMethodException | IllegalAccessException none) {
                    return null;
                }
            }
        };
    }
}
