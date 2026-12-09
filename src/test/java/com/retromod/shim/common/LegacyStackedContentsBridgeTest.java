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

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** A 1.21.1 mod counts items with StackedContents, which 1.21.2 turned into StackedItemContents with an item output. */
class LegacyStackedContentsBridgeTest {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().setModSourceVersion(null);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Envelope's mail recipe is checked against the item counter through its own ingredient list")
    void oldRecipeIsCountedThroughItsIngredients(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, "1.21.1");
        assertEquals(true, run.call("mod/Mailbox", "fits"), "the empty slot is left out, as the old counter did");
        assertEquals("[5]", run.call("mod/Mailbox", "picked"), "the picked items' ids reach the old id list");
        assertEquals(7, run.call("mod/Mailbox", "biggest"));
    }

    @Test
    @DisplayName("A mod built for 1.21.2 or newer keeps StackedContents, the generic counter it was written for")
    void newerModKeepsTheGenericCounter(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), newWorld());
        Map<String, byte[]> mod = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldWorld()), "mod/");
        Map<String, byte[]> out = BridgeHarness.transform("26.3", t -> {
            t.setModSourceVersion("1.21.4");
            LegacyStackedContentsBridge.register(t, reader(host));
        }, mod, host);
        assertTrue(BridgeHarness.calls(out.get("mod/Mailbox"), "fits").stream().anyMatch(c -> c.startsWith(LegacyStackedContentsBridge.OLD + ".")),
                "the newer mod's call still names StackedContents");
    }

    @Test
    @DisplayName("A host with the old counter, or one that cannot be read below 1.21.4, registers nothing")
    void olderHostsAreLeftAlone() {
        ClassNode old = new ClassNode();
        old.name = LegacyStackedContentsBridge.ITEMS;
        assertFalse(LegacyStackedContentsBridge.hostCountsItems(name -> name.equals(LegacyStackedContentsBridge.ITEMS) ? old : null),
                "a class without the output form is not the 1.21.2 counter");
        RetromodVersion.TARGET_MC_VERSION = "1.21.2";
        assertFalse(LegacyStackedContentsBridge.hostCountsItems(name -> null), "1.21.2 has no Ingredient.isEmpty()");
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        assertTrue(LegacyStackedContentsBridge.hostCountsItems(name -> null));
    }

    private static BridgeHarness.Run run(Path dir, String modVersion) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), newWorld());
        Map<String, byte[]> mod = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), oldWorld()), "mod/");
        Map<String, byte[]> out = BridgeHarness.transform("26.3", t -> {
            t.setModSourceVersion(modVersion);
            LegacyStackedContentsBridge.register(t, reader(host));
        }, mod, host);
        return new BridgeHarness.Run(host, out);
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

    private static Map<String, String> ints() {
        Map<String, String> s = new HashMap<>();
        s.put("it/unimi/dsi/fastutil/ints/IntList.java", """
                package it.unimi.dsi.fastutil.ints;
                public interface IntList extends java.util.List<Integer> { boolean add(int value); }""");
        s.put("it/unimi/dsi/fastutil/ints/IntArrayList.java", """
                package it.unimi.dsi.fastutil.ints;
                public class IntArrayList extends java.util.ArrayList<Integer> implements IntList {
                    public boolean add(int value) { return super.add(Integer.valueOf(value)); }
                }""");
        return s;
    }

    // 1.21.1: the item counter is StackedContents, and its outputs are lists of item ids.
    private static Map<String, String> oldWorld() {
        Map<String, String> s = ints();
        s.put("net/minecraft/world/item/crafting/Recipe.java", """
                package net.minecraft.world.item.crafting;
                public interface Recipe<T> {}""");
        s.put("net/minecraft/world/item/crafting/RecipeHolder.java", """
                package net.minecraft.world.item.crafting;
                public record RecipeHolder<T extends Recipe<?>>(T value) {}""");
        s.put("net/minecraft/world/item/crafting/Ingredient.java", """
                package net.minecraft.world.item.crafting;
                public class Ingredient { public static Ingredient of(String item) { return null; } }""");
        s.put("net/minecraft/world/entity/player/StackedContents.java", """
                package net.minecraft.world.entity.player;
                import it.unimi.dsi.fastutil.ints.IntList;
                import net.minecraft.world.item.crafting.*;
                public class StackedContents {
                    public boolean canCraft(Recipe<?> recipe, IntList output) { return false; }
                    public boolean canCraft(Recipe<?> recipe, IntList output, int amount) { return false; }
                    public int getBiggestCraftableStack(RecipeHolder<?> recipe, IntList output) { return 0; }
                }""");
        s.put("mod/MailRecipe.java", """
                package mod;
                import net.minecraft.world.item.crafting.*;
                public class MailRecipe implements Recipe<Object> {
                    public java.util.List<Ingredient> getIngredients() { return java.util.List.of(Ingredient.of("paper"), Ingredient.of("")); }
                }""");
        s.put("mod/Mailbox.java", """
                package mod;
                import it.unimi.dsi.fastutil.ints.IntArrayList;
                import net.minecraft.world.entity.player.StackedContents;
                import net.minecraft.world.item.crafting.RecipeHolder;
                public class Mailbox {
                    public static boolean fits() { return new StackedContents().canCraft(new MailRecipe(), null); }
                    public static String picked() {
                        IntArrayList ids = new IntArrayList();
                        new StackedContents().canCraft(new MailRecipe(), ids, 2);
                        return ids.toString();
                    }
                    public static int biggest() { return new StackedContents().getBiggestCraftableStack(new RecipeHolder<>(new MailRecipe()), null); }
                }""");
        return s;
    }

    // 1.21.2 to 26.3: the item counter reads where a recipe's ingredients go, and hands each picked item to an output.
    private static Map<String, String> newWorld() {
        Map<String, String> s = ints();
        s.put("net/minecraft/world/level/ItemLike.java", """
                package net.minecraft.world.level;
                public interface ItemLike {}""");
        s.put("net/minecraft/world/item/Item.java", """
                package net.minecraft.world.item;
                public class Item implements net.minecraft.world.level.ItemLike {
                    final String name;
                    public Item(String name) { this.name = name; }
                    public static int getId(Item item) { return item.name.length(); }
                    public static Item byId(int id) { return new Item("x".repeat(id)); }
                }""");
        s.put("net/minecraft/world/item/ItemStack.java", """
                package net.minecraft.world.item;
                public final class ItemStack {
                    public static final ItemStack EMPTY = new ItemStack((net.minecraft.world.level.ItemLike) null);
                    private final net.minecraft.world.level.ItemLike item;
                    public ItemStack(net.minecraft.world.level.ItemLike item) { this.item = item; }
                    public Item getItem() { return (Item) item; }
                }""");
        s.put("net/minecraft/core/Holder.java", """
                package net.minecraft.core;
                public interface Holder<T> { T value(); }""");
        s.put("net/minecraft/world/item/crafting/Ingredient.java", """
                package net.minecraft.world.item.crafting;
                public class Ingredient {
                    public final String item;
                    Ingredient(String item) { this.item = item; }
                    public static Ingredient of(String item) { return new Ingredient(item); }
                    public boolean isEmpty() { return item.isEmpty(); }
                }""");
        s.put("net/minecraft/world/item/crafting/PlacementInfo.java", """
                package net.minecraft.world.item.crafting;
                public class PlacementInfo {
                    final java.util.List<Ingredient> ingredients;
                    PlacementInfo(java.util.List<Ingredient> ingredients) { this.ingredients = ingredients; }
                    public static PlacementInfo create(java.util.List<Ingredient> ingredients) { return new PlacementInfo(ingredients); }
                    public java.util.List<Ingredient> ingredients() { return ingredients; }
                }""");
        s.put("net/minecraft/world/item/crafting/Recipe.java", """
                package net.minecraft.world.item.crafting;
                public interface Recipe<T> { PlacementInfo placementInfo(); }""");
        s.put("net/minecraft/world/item/crafting/RecipeHolder.java", """
                package net.minecraft.world.item.crafting;
                public record RecipeHolder<T extends Recipe<?>>(T value) {}""");
        s.put("net/minecraft/world/entity/player/StackedContents.java", """
                package net.minecraft.world.entity.player;
                public class StackedContents<T> { public interface Output<T> { void accept(T item); } }""");
        s.put("net/minecraft/world/entity/player/StackedItemContents.java", """
                package net.minecraft.world.entity.player;
                import net.minecraft.core.Holder;
                import net.minecraft.world.item.Item;
                import net.minecraft.world.item.crafting.*;
                public class StackedItemContents {
                    public boolean canCraft(Recipe<?> recipe, int amount, StackedContents.Output<Holder<Item>> output) {
                        java.util.List<Ingredient> ingredients = recipe.placementInfo().ingredients();
                        if (output != null) for (Ingredient ingredient : ingredients) output.accept(() -> new Item(ingredient.item));
                        return ingredients.size() == 1 && amount <= 2;
                    }
                    public int getBiggestCraftableStack(Recipe<?> recipe, int max, StackedContents.Output<Holder<Item>> output) {
                        return Math.min(max, 7 * recipe.placementInfo().ingredients().size());
                    }
                }""");
        return s;
    }
}
