/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.event;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class Event<T> {
    private final List<T> listeners = new ArrayList<>();
    private final Class<? super T> type;
    private final Function<T[], T> invokerFactory;

    Event(Class<? super T> type, Function<T[], T> invokerFactory) {
        this.type = type;
        this.invokerFactory = invokerFactory;
    }

    public void register(T listener) {
        listeners.add(listener);
    }

    @SuppressWarnings("unchecked")
    public T invoker() {
        T[] array = (T[]) Array.newInstance(type, listeners.size());
        for (int i = 0; i < array.length; i++) array[i] = listeners.get(i);
        return invokerFactory.apply(array);
    }
}
