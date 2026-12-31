/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.multiplayer;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** Turns the one advancement update call 26.3 makes into the per-node callbacks 26.1 made to an old listener. */
public final class LegacyAdvancementUpdates {

    // What each old listener has been told so far, dropped with the listener.
    private static final Map<Object, Heard> HEARD = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyAdvancementUpdates() {}

    /** {@code advancements.setListener(listener)}: 26.1 sent a new listener the whole tree, so it starts from nothing heard. */
    public static void setListener(ClientAdvancements advancements, ClientAdvancements.Listener listener) {
        if (listener != null) HEARD.put(listener, new Heard(advancements));
        advancements.setListener(listener);
    }

    /** An old listener's {@code onAdvancementsUpdated()}: what changed since it last heard, as 26.1's callbacks. */
    public static void onAdvancementsUpdated(LegacyAdvancementTreeListener listener) {
        Heard heard = HEARD.get(listener);
        ClientAdvancements advancements = heard == null ? null : heard.source.get();
        if (advancements == null) {
            advancements = connectionAdvancements();
            if (advancements == null) return;
            heard = new Heard(advancements);
            HEARD.put(listener, heard);
        }
        heard.catchUp(listener, advancements);
    }

    // A listener set without the old call above belongs to the connection's advancements, the only ones the game makes.
    private static ClientAdvancements connectionAdvancements() {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        return connection == null ? null : connection.getAdvancements();
    }

    /** The nodes and progress one listener was told about. */
    private static final class Heard {

        private final WeakReference<ClientAdvancements> source;
        // Nodes by identity: a reset builds new nodes that equal the old ones.
        private final Set<AdvancementNode> nodes = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Map<AdvancementHolder, AdvancementProgress> progress = new HashMap<>();

        Heard(ClientAdvancements source) {
            this.source = new WeakReference<>(source);
        }

        synchronized void catchUp(LegacyAdvancementTreeListener listener, ClientAdvancements advancements) {
            AdvancementTree tree = advancements.tree();
            Set<AdvancementNode> current = Collections.newSetFromMap(new IdentityHashMap<>());
            current.addAll(tree.nodes());
            Map<AdvancementHolder, AdvancementProgress> latest = advancements.progress();
            removeGone(listener, current, latest);
            addNew(listener, tree, current);
            updateProgress(listener, tree, latest);
        }

        // 26.1 removed a node's children before the node. After a reset no old node is left, and the host already
        // called onAdvancementsCleared, which 26.1 called instead of removing each node.
        private void removeGone(LegacyAdvancementTreeListener listener, Set<AdvancementNode> current,
                Map<AdvancementHolder, AdvancementProgress> latest) {
            List<AdvancementNode> gone = new ArrayList<>();
            for (AdvancementNode node : nodes) {
                if (!current.contains(node)) gone.add(node);
            }
            // A reset also empties the host's progress, so progress it still holds shows this update only removed nodes.
            boolean reset = gone.size() == nodes.size() && !keptProgress(latest);
            for (AdvancementNode node : gone) nodes.remove(node);
            if (reset) return;
            gone.sort(Comparator.comparingInt(LegacyAdvancementUpdates::depth).reversed());
            for (AdvancementNode node : gone) {
                if (node.parent() == null) listener.onRemoveAdvancementRoot(node);
                else listener.onRemoveAdvancementTask(node);
            }
        }

        /** Whether the host still holds a progress object this listener heard; the host keeps a removed node's progress. */
        private boolean keptProgress(Map<AdvancementHolder, AdvancementProgress> latest) {
            for (Map.Entry<AdvancementHolder, AdvancementProgress> entry : progress.entrySet()) {
                if (latest.get(entry.getKey()) == entry.getValue()) return true;
            }
            return false;
        }

        // 26.1 told a listener of every root, then of each task after its parent. Only nodes still in the tree count,
        // whatever a removed node's parent still lists.
        private void addNew(LegacyAdvancementTreeListener listener, AdvancementTree tree, Set<AdvancementNode> current) {
            ArrayDeque<AdvancementNode> tasks = new ArrayDeque<>();
            for (AdvancementNode root : tree.roots()) {
                if (nodes.add(root)) listener.onAddAdvancementRoot(root);
                root.children().forEach(tasks::add);
            }
            while (!tasks.isEmpty()) {
                AdvancementNode task = tasks.poll();
                if (!current.contains(task)) continue;
                if (nodes.add(task)) listener.onAddAdvancementTask(task);
                task.children().forEach(tasks::add);
            }
        }

        // The host keeps each progress object an update brings, so a new object is new progress, which 26.1 sent.
        private void updateProgress(LegacyAdvancementTreeListener listener, AdvancementTree tree,
                Map<AdvancementHolder, AdvancementProgress> latest) {
            progress.keySet().retainAll(latest.keySet());
            for (Map.Entry<AdvancementHolder, AdvancementProgress> entry : latest.entrySet()) {
                if (progress.get(entry.getKey()) == entry.getValue()) continue;
                progress.put(entry.getKey(), entry.getValue());
                AdvancementNode node = tree.get(entry.getKey());
                if (node != null) listener.onUpdateAdvancementProgress(node, entry.getValue());
            }
        }
    }

    private static int depth(AdvancementNode node) {
        int depth = 0;
        for (AdvancementNode parent = node.parent(); parent != null; parent = parent.parent()) depth++;
        return depth;
    }
}
