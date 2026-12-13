/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Function;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.network.chat.Component;

/** 26.3's option value set buttons on 26.4, where a value set hands out a button factory instead of building buttons itself. */
public final class LegacyOptionValueSets {

    private static final Class<?>[] OLD_BUTTON = {OptionInstance.TooltipSupplier.class, Options.class, int.class, int.class,
            int.class, OptionInstance.ValueUpdateListener.class};
    // 26.3 and 26.4 both build option cycle buttons 20 pixels high.
    private static final int BUTTON_HEIGHT = 20;

    private LegacyOptionValueSets() {}

    /** {@code set.valueSetter()}: the set's own setter when it declares one, else 26.3's default, which stores the value. */
    @SuppressWarnings("unchecked")
    public static <T> LegacyOptionValueSetter<T> valueSetter(Object set) {
        Method own = ownMethod(set, "valueSetter");
        if (own != null) return (LegacyOptionValueSetter<T>) invoke(own, set);
        return OptionInstance::set;
    }

    /** {@code set.createButton(...)}: the set's own builder when it declares one, else 26.4's button for its kind. */
    public static <T> Function<OptionInstance<T>, AbstractWidget> createButton(Object set, OptionInstance.TooltipSupplier<T> tooltip,
            Options options, int x, int y, int width, OptionInstance.ValueUpdateListener<? super T> listener) {
        Method own = ownMethod(set, "createButton", OLD_BUTTON);
        if (own != null) return castFunction(invoke(own, set, tooltip, options, x, y, width, listener));
        return superCreateButton(set, tooltip, options, x, y, width, listener);
    }

    /** {@code super.createButton(...)} in an old set's own builder: 26.3's default, the button 26.4 builds for that kind of set. */
    public static <T> Function<OptionInstance<T>, AbstractWidget> superCreateButton(Object set, OptionInstance.TooltipSupplier<T> tooltip,
            Options options, int x, int y, int width, OptionInstance.ValueUpdateListener<? super T> listener) {
        OptionInstance.ButtonFactory<T> factory = defaultFactory(set);
        return option -> factory.createButton(option, tooltip, options, x, y, width, listener);
    }

    /** The {@code buttonFactory()} Retromod gives an old set: its own 26.3 builder when it declares one. */
    public static <T> OptionInstance.ButtonFactory<T> buttonFactory(Object set) {
        Method own = ownMethod(set, "createButton", OLD_BUTTON);
        if (own == null) return defaultFactory(set);
        return (option, tooltip, options, x, y, width, listener) -> {
            Function<OptionInstance<T>, AbstractWidget> button = castFunction(invoke(own, set, tooltip, options, x, y, width, listener));
            return button.apply(option);
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> OptionInstance.ButtonFactory<T> defaultFactory(Object set) {
        if (set instanceof OptionInstance.SliderableValueSet<?> slider) {
            OptionInstance.SliderableValueSet<T> values = (OptionInstance.SliderableValueSet<T>) slider;
            return OptionInstance.ButtonFactory.slider(values, values.applyValueImmediately());
        }
        if (set instanceof OptionInstance.CycleableValueSet<?> cycle) {
            OptionInstance.CycleableValueSet<T> values = (OptionInstance.CycleableValueSet<T>) cycle;
            // 26.4's cycle button stores a value with option.set, so a set with its own 26.3 setter gets a button that calls it.
            if (ownMethod(set, "valueSetter") == null) return OptionInstance.ButtonFactory.textCycleButton(values);
            return (option, tooltip, options, x, y, width, listener) ->
                    cycleButton(set, values, option, tooltip, options, x, y, width, listener);
        }
        throw new IllegalStateException("An old option value set " + set.getClass().getName()
                + " builds no button of its own and is neither a slider nor a cycle, so Retromod cannot give it one");
    }

    /** 26.4's text cycle button, with 26.3's change handling: the set's setter, then a save, then the listener. */
    private static <T> AbstractWidget cycleButton(Object set, OptionInstance.CycleableValueSet<T> values, OptionInstance<T> option,
            OptionInstance.TooltipSupplier<T> tooltip, Options options, int x, int y, int width,
            OptionInstance.ValueUpdateListener<? super T> listener) {
        Function<T, Component> label = optionField(option, "toString");
        Component caption = optionField(option, "caption");
        if (label == null || caption == null) {
            return OptionInstance.ButtonFactory.textCycleButton(values).createButton(option, tooltip, options, x, y, width, listener);
        }
        return CycleButton.builder(label, option::get)
                .withValues(values.valueListSupplier())
                .withTooltip(tooltip)
                .create(x, y, width, BUTTON_HEIGHT, caption, (button, value) -> {
                    // 26.3 asked the set for its setter on every change.
                    LegacyOptionValueSets.<T>valueSetter(set).set(option, value);
                    options.save();
                    listener.valueChanged(value);
                });
    }

    // The option's label function and caption are private on 26.4, where only its own button factories read them.
    // When they cannot be read, the set gets 26.4's own button, which stores values without the set's setter.
    @SuppressWarnings("unchecked")
    private static <V> V optionField(OptionInstance<?> option, String name) {
        try {
            Field field = OptionInstance.class.getDeclaredField(name);
            field.setAccessible(true);
            return (V) field.get(option);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            LegacyLog.warnOnce("option " + name, "Retromod could not read an option's " + name
                    + ", so an old option value set's own setter is skipped: " + closed);
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Function<OptionInstance<T>, AbstractWidget> castFunction(Object function) {
        return (Function<OptionInstance<T>, AbstractWidget>) function;
    }

    // A method the set's own class, or a superclass of it, declares; interface defaults are 26.3's and gone on 26.4.
    private static Method ownMethod(Object set, String name, Class<?>... types) {
        for (Class<?> type = set.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod(name, types);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException notHere) {
                // Look one class up.
            } catch (RuntimeException closed) {
                return null;
            }
        }
        return null;
    }

    private static Object invoke(Method method, Object target, Object... args) {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException closed) {
            throw new IllegalStateException("Retromod could not reach " + method + " on an old option value set", closed);
        }
    }
}
