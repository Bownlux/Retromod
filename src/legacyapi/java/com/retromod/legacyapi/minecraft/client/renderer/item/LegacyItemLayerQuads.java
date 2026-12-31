/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.item;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;

/** {@code LayerRenderState.prepareQuadList()} on 26.3 and newer, where a layer holds its quads split into solid and translucent. */
public final class LegacyItemLayerQuads {

    private static volatile Field quads;

    private LegacyItemLayerQuads() {}

    /** The layer's quads as a list that reads and writes the layer itself, as 26.2's own list was the layer's. */
    public static List<BakedQuad> prepareQuadList(ItemStackRenderState.LayerRenderState layer) {
        return new LayerQuads(layer);
    }

    // The layer keeps its quads private and only sets them whole.
    private static List<BakedQuad> current(ItemStackRenderState.LayerRenderState layer) {
        try {
            Field field = quads;
            if (field == null) {
                field = ItemStackRenderState.LayerRenderState.class.getDeclaredField("quads");
                field.setAccessible(true);
                quads = field;
            }
            ItemQuads held = (ItemQuads) field.get(layer);
            return held == null ? new ArrayList<>() : new ArrayList<>(held.all());
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            LegacyLog.warnOnce("item layer quads", "Retromod could not read an item layer's quads, so an old mod's added quads "
                    + "replace the ones the model set: " + unreachable);
            return new ArrayList<>();
        }
    }

    /** The layer's quads; each read takes them from the layer, and each change sets them again, split as the host splits them. */
    private static final class LayerQuads extends AbstractList<BakedQuad> {
        private final ItemStackRenderState.LayerRenderState layer;

        LayerQuads(ItemStackRenderState.LayerRenderState layer) {
            this.layer = layer;
        }

        @Override
        public BakedQuad get(int index) {
            return current(layer).get(index);
        }

        @Override
        public int size() {
            return current(layer).size();
        }

        @Override
        public BakedQuad set(int index, BakedQuad quad) {
            List<BakedQuad> quads = current(layer);
            BakedQuad old = quads.set(index, quad);
            publish(quads);
            return old;
        }

        @Override
        public void add(int index, BakedQuad quad) {
            List<BakedQuad> quads = current(layer);
            quads.add(index, quad);
            changed(quads);
        }

        @Override
        public BakedQuad remove(int index) {
            List<BakedQuad> quads = current(layer);
            BakedQuad old = quads.remove(index);
            changed(quads);
            return old;
        }

        // A model adds all its quads at once, so they are split once.
        @Override
        public boolean addAll(Collection<? extends BakedQuad> added) {
            List<BakedQuad> quads = current(layer);
            if (!quads.addAll(added)) return false;
            changed(quads);
            return true;
        }

        @Override
        public boolean addAll(int index, Collection<? extends BakedQuad> added) {
            List<BakedQuad> quads = current(layer);
            if (!quads.addAll(index, added)) return false;
            changed(quads);
            return true;
        }

        @Override
        public void clear() {
            changed(new ArrayList<>());
        }

        // An iteration reads the layer once, where reading it per element would copy every quad each step.
        @Override
        public Iterator<BakedQuad> iterator() {
            return listIterator(0);
        }

        @Override
        public ListIterator<BakedQuad> listIterator(int index) {
            return new LayerIterator(current(layer), index);
        }

        private void changed(List<BakedQuad> quads) {
            modCount++;
            publish(quads);
        }

        private void publish(List<BakedQuad> quads) {
            layer.setQuads(ItemQuads.split(quads));
        }

        /** Walks the quads the layer held when the iteration began; a change made through it sets them on the layer. */
        private final class LayerIterator implements ListIterator<BakedQuad> {
            private final List<BakedQuad> quads;
            private final ListIterator<BakedQuad> walk;

            LayerIterator(List<BakedQuad> quads, int index) {
                this.quads = quads;
                this.walk = quads.listIterator(index);
            }

            @Override
            public boolean hasNext() {
                return walk.hasNext();
            }

            @Override
            public BakedQuad next() {
                return walk.next();
            }

            @Override
            public boolean hasPrevious() {
                return walk.hasPrevious();
            }

            @Override
            public BakedQuad previous() {
                return walk.previous();
            }

            @Override
            public int nextIndex() {
                return walk.nextIndex();
            }

            @Override
            public int previousIndex() {
                return walk.previousIndex();
            }

            @Override
            public void remove() {
                walk.remove();
                changed(quads);
            }

            @Override
            public void set(BakedQuad quad) {
                walk.set(quad);
                publish(quads);
            }

            @Override
            public void add(BakedQuad quad) {
                walk.add(quad);
                changed(quads);
            }
        }
    }
}
