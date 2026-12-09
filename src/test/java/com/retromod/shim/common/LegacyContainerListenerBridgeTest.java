/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** A 1.21.x mod listens to a SimpleContainer, which 26.1 took listeners off. */
class LegacyContainerListenerBridgeTest {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Envelope's payback tag menu hears its container change, and a mod's own container subclass does too")
    void listenersHearChanges(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), newWorld());
        Map<String, byte[]> mod = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldWorld()), "mod/");
        Map<String, byte[]> out = BridgeHarness.transform("26.3", t -> LegacyContainerListenerBridge.register(t, reader(host)), mod, host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, out);

        assertEquals(2, run.call("mod/PaybackMenu", "changesAfterTwoEdits"), "a lambda listener hears each change");
        assertEquals(1, run.call("mod/PaybackMenu", "changesAfterRemoval"), "a removed listener hears nothing more");
        assertEquals(1, run.call("mod/Box", "selfChanges"), "a subclass that listens to itself hears its change");
        assertEquals("added:1 heard:1", run.call("mod/Logged", "run"), "an override's super call adds once and does not loop");
        assertEquals(0, run.call("mod/PaybackMenu", "enderChestChanges"),
                "a game container named by its own class links, though only containers the mod made can report changes");
    }

    @Test
    @DisplayName("A host whose SimpleContainer still has listeners is left alone")
    void hostWithListenersIsLeftAlone() {
        ClassNode simple = new ClassNode();
        simple.methods.add(new MethodNode(0, "addListener", "(Lnet/minecraft/world/ContainerListener;)V", null, null));
        assertFalse(LegacyContainerListenerBridge.hostDropsListeners(name -> simple));
        RetromodVersion.TARGET_MC_VERSION = "1.21.11";
        assertFalse(LegacyContainerListenerBridge.hostDropsListeners(name -> null), "offline below 26.1");
    }

    private static Function<String, ClassNode> reader(Map<String, byte[]> host) {
        return name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
            return node;
        };
    }

    private static Map<String, String> common() {
        Map<String, String> s = new HashMap<>();
        s.put("net/minecraft/world/inventory/PlayerEnderChestContainer.java", """
                package net.minecraft.world.inventory;
                public class PlayerEnderChestContainer extends net.minecraft.world.SimpleContainer { public PlayerEnderChestContainer() { super(27); } }""");
        s.put("net/minecraft/world/item/ItemStack.java", """
                package net.minecraft.world.item;
                public final class ItemStack { public static final ItemStack EMPTY = new ItemStack(); }""");
        s.put("net/minecraft/world/Container.java", """
                package net.minecraft.world;
                public interface Container { void setChanged(); }""");
        return s;
    }

    // 1.21.11: every SimpleContainer keeps listeners and tells them in setChanged.
    private static Map<String, String> oldWorld() {
        Map<String, String> s = common();
        s.put("net/minecraft/world/ContainerListener.java", """
                package net.minecraft.world;
                public interface ContainerListener { void containerChanged(Container container); }""");
        s.put("net/minecraft/world/SimpleContainer.java", """
                package net.minecraft.world;
                import net.minecraft.world.item.ItemStack;
                public class SimpleContainer implements Container {
                    public SimpleContainer(int size) {}
                    public SimpleContainer(ItemStack... items) {}
                    public void addListener(ContainerListener listener) {}
                    public void removeListener(ContainerListener listener) {}
                    public void setItem(int slot, ItemStack stack) {}
                    public void setChanged() {}
                }""");
        s.put("mod/PaybackMenu.java", """
                package mod;
                import net.minecraft.world.*;
                import net.minecraft.world.item.ItemStack;
                public class PaybackMenu {
                    static int changes;
                    public static int changesAfterTwoEdits() {
                        changes = 0;
                        SimpleContainer container = new SimpleContainer(1);
                        container.addListener(changed -> changes++);
                        container.setItem(0, ItemStack.EMPTY);
                        container.setItem(0, ItemStack.EMPTY);
                        return changes;
                    }
                    public static int enderChestChanges() {
                        changes = 0;
                        net.minecraft.world.inventory.PlayerEnderChestContainer chest = new net.minecraft.world.inventory.PlayerEnderChestContainer();
                        chest.addListener(changed -> changes++);
                        chest.setItem(0, ItemStack.EMPTY);
                        return changes;
                    }
                    public static int changesAfterRemoval() {
                        changes = 0;
                        SimpleContainer container = new SimpleContainer(ItemStack.EMPTY);
                        ContainerListener listener = changed -> changes++;
                        container.addListener(listener);
                        container.setItem(0, ItemStack.EMPTY);
                        container.removeListener(listener);
                        container.setItem(0, ItemStack.EMPTY);
                        return changes;
                    }
                }""");
        s.put("mod/Logged.java", """
                package mod;
                import net.minecraft.world.*;
                import net.minecraft.world.item.ItemStack;
                public class Logged extends SimpleContainer {
                    int added;
                    int heard;
                    Logged() { super(1); }
                    @Override public void addListener(ContainerListener listener) { added++; super.addListener(listener); }
                    public static String run() {
                        Logged logged = new Logged();
                        SimpleContainer container = logged;
                        container.addListener(changed -> logged.heard++);
                        logged.setItem(0, ItemStack.EMPTY);
                        return "added:" + logged.added + " heard:" + logged.heard;
                    }
                }""");
        s.put("mod/Box.java", """
                package mod;
                import net.minecraft.world.*;
                import net.minecraft.world.item.ItemStack;
                public class Box extends SimpleContainer {
                    int changes;
                    Box() { super(2); addListener(changed -> changes++); }
                    public static int selfChanges() {
                        Box box = new Box();
                        box.setItem(1, ItemStack.EMPTY);
                        return box.changes;
                    }
                }""");
        return s;
    }

    // 26.1 to 26.3: no listeners, and setChanged does nothing.
    private static Map<String, String> newWorld() {
        Map<String, String> s = common();
        s.put("net/minecraft/world/SimpleContainer.java", """
                package net.minecraft.world;
                import net.minecraft.world.item.ItemStack;
                public class SimpleContainer implements Container {
                    public SimpleContainer(int size) {}
                    public SimpleContainer(ItemStack... items) {}
                    public void setItem(int slot, ItemStack stack) { setChanged(); }
                    public void setChanged() {}
                }""");
        return s;
    }
}
