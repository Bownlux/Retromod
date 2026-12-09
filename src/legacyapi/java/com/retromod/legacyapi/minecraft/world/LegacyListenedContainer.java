/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world;

import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** A {@code SimpleContainer} that tells its listeners when it changes, as every one did before 26.1. */
public class LegacyListenedContainer extends SimpleContainer {

    private List<LegacyContainerListener> listeners;

    public LegacyListenedContainer(int size) {
        super(size);
    }

    public LegacyListenedContainer(ItemStack... items) {
        super(items);
    }

    /** Old {@code new SimpleContainer(size)} in a mod that may listen to it. */
    public static SimpleContainer create(int size) {
        return new LegacyListenedContainer(size);
    }

    /** Old {@code new SimpleContainer(items)}. */
    public static SimpleContainer create(ItemStack[] items) {
        return new LegacyListenedContainer(items);
    }

    /** Old {@code container.addListener(listener)}; a container the old mod did not make cannot report changes, so it is left alone. */
    public static void addListener(SimpleContainer container, LegacyContainerListener listener) {
        if (container instanceof LegacyListenedContainer listened) listened.addListener(listener);
    }

    /** Old {@code container.removeListener(listener)}. */
    public static void removeListener(SimpleContainer container, LegacyContainerListener listener) {
        if (container instanceof LegacyListenedContainer listened) listened.removeListener(listener);
    }

    /** A subclass's {@code super.addListener(listener)}: adds without calling the subclass's override again. */
    public static void superAddListener(SimpleContainer container, LegacyContainerListener listener) {
        if (container instanceof LegacyListenedContainer listened) listened.listen(listener);
    }

    /** A subclass's {@code super.removeListener(listener)}. */
    public static void superRemoveListener(SimpleContainer container, LegacyContainerListener listener) {
        if (container instanceof LegacyListenedContainer listened) listened.unlisten(listener);
    }

    public void addListener(LegacyContainerListener listener) {
        listen(listener);
    }

    public void removeListener(LegacyContainerListener listener) {
        unlisten(listener);
    }

    private void listen(LegacyContainerListener listener) {
        if (listeners == null) listeners = new ArrayList<>();
        listeners.add(listener);
    }

    private void unlisten(LegacyContainerListener listener) {
        if (listeners != null) listeners.remove(listener);
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (listeners == null) return;
        // A listener may add or remove listeners while it runs, so the list is copied first.
        for (LegacyContainerListener listener : List.copyOf(listeners)) {
            // The game's own slots call this, so a listener that uses something the host lacks must not break them.
            try {
                listener.containerChanged(this);
            } catch (LinkageError broken) {
                LegacyLog.warnOnce("container-listener:" + listener.getClass().getName(), "An old container listener in "
                        + listener.getClass().getName() + " uses something this Minecraft version does not have (" + broken
                        + "), so it is skipped.");
            }
        }
    }
}
