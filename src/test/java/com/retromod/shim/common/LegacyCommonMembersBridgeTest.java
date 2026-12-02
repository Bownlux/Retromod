/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Old boats, rule tests and the other reshaped members keep working where the host shows each change. */
class LegacyCommonMembersBridgeTest {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void clear() {
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("Every helper verifies when every change is on")
    void helpersVerify() throws Exception {
        LegacyCommonMembersBridge.Shape all = new LegacyCommonMembersBridge.Shape(true, true, true, true, true, true, true, true, true, true, true, true);
        ClassNode helper = read(LegacyCommonMembersBridge.generate(all));
        for (MethodNode m : helper.methods) new Analyzer<>(new BasicVerifier()).analyze(helper.name, m);
        assertEquals(16, helper.methods.size(), "one helper per old member, and the remainders' super call default");
    }

    @Test
    @DisplayName("Kiwi's shapeless recipe: an override's super.getRemainingItems takes the game's default and does not loop")
    void remaindersSuperCallTakesTheDefault(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), recipeWorld(false));
        Map<String, byte[]> mod = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), recipeWorld(true)), "mod/");
        Map<String, byte[]> out = BridgeHarness.transform("26.3", t -> LegacyCommonMembersBridge.register(t, name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new org.objectweb.asm.ClassReader(bytes).accept(node, org.objectweb.asm.ClassReader.SKIP_CODE);
            return node;
        }), mod, host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, out);

        assertEquals("[bucket, ]", run.call("mod/ToolRecipe", "craft"), "the super call answers with the game's remainders");
        assertEquals("[keep, keep]", run.call("mod/ToolRecipe", "asked"), "a call through the game type still reaches the override");
    }

    // 1.21.1 (old) and 26.3 (new) crafting recipes, and a mod recipe built on ShapelessRecipe the way Kiwi's is.
    private static Map<String, String> recipeWorld(boolean old) {
        Map<String, String> s = new java.util.HashMap<>();
        s.put("net/minecraft/world/item/ItemStack.java", """
                package net.minecraft.world.item;
                public final class ItemStack {
                    public static final ItemStack EMPTY = new ItemStack("");
                    public final String name;
                    public ItemStack(String name) { this.name = name; }
                    public String toString() { return name; }
                }""");
        s.put("net/minecraft/core/NonNullList.java", """
                package net.minecraft.core;
                public class NonNullList<E> extends java.util.ArrayList<E> {
                    public static <E> NonNullList<E> withSize(int size, E fill) {
                        NonNullList<E> list = new NonNullList<>();
                        for (int i = 0; i < size; i++) list.add(fill);
                        return list;
                    }
                }""");
        s.put("net/minecraft/world/item/crafting/RecipeInput.java", """
                package net.minecraft.world.item.crafting;
                public interface RecipeInput { net.minecraft.world.item.ItemStack getItem(int slot); int size(); }""");
        s.put("net/minecraft/world/item/crafting/CraftingInput.java", """
                package net.minecraft.world.item.crafting;
                import net.minecraft.world.item.ItemStack;
                public class CraftingInput implements RecipeInput {
                    final java.util.List<ItemStack> items;
                    public CraftingInput(java.util.List<ItemStack> items) { this.items = items; }
                    public ItemStack getItem(int slot) { return items.get(slot); }
                    public int size() { return items.size(); }
                }""");
        s.put("net/minecraft/world/item/crafting/ShapelessRecipe.java", """
                package net.minecraft.world.item.crafting;
                public class ShapelessRecipe implements CraftingRecipe {}""");
        if (old) {
            s.put("net/minecraft/world/item/crafting/Recipe.java", """
                    package net.minecraft.world.item.crafting;
                    public interface Recipe<T extends RecipeInput> {
                        default net.minecraft.core.NonNullList<net.minecraft.world.item.ItemStack> getRemainingItems(T input) { return null; }
                    }""");
            s.put("net/minecraft/world/item/crafting/CraftingRecipe.java", """
                    package net.minecraft.world.item.crafting;
                    public interface CraftingRecipe extends Recipe<CraftingInput> {}""");
            s.put("mod/ToolRecipe.java", """
                    package mod;
                    import net.minecraft.core.NonNullList;
                    import net.minecraft.world.item.ItemStack;
                    import net.minecraft.world.item.crafting.*;
                    public class ToolRecipe extends ShapelessRecipe {
                        boolean noContainers;
                        @Override public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
                            return noContainers ? NonNullList.withSize(input.size(), new ItemStack("keep")) : super.getRemainingItems(input);
                        }
                        static CraftingInput input() { return new CraftingInput(java.util.List.of(new ItemStack("milk_bucket"), new ItemStack("wheat"))); }
                        public static String craft() { return String.valueOf(new ToolRecipe().getRemainingItems(input())); }
                        public static String asked() {
                            ToolRecipe recipe = new ToolRecipe();
                            recipe.noContainers = true;
                            CraftingRecipe crafting = recipe;
                            return String.valueOf(crafting.getRemainingItems(input()));
                        }
                    }""");
        } else {
            s.put("net/minecraft/world/item/crafting/Recipe.java", """
                    package net.minecraft.world.item.crafting;
                    public interface Recipe<T extends RecipeInput> {}""");
            s.put("net/minecraft/world/item/crafting/CraftingRecipe.java", """
                    package net.minecraft.world.item.crafting;
                    import net.minecraft.core.NonNullList;
                    import net.minecraft.world.item.ItemStack;
                    public interface CraftingRecipe extends Recipe<CraftingInput> {
                        default NonNullList<ItemStack> getRemainingItems(CraftingInput input) { return defaultCraftingReminder(input); }
                        static NonNullList<ItemStack> defaultCraftingReminder(CraftingInput input) {
                            NonNullList<ItemStack> left = NonNullList.withSize(input.size(), ItemStack.EMPTY);
                            for (int i = 0; i < input.size(); i++) if (input.getItem(i).name.endsWith("_bucket")) left.set(i, new ItemStack("bucket"));
                            return left;
                        }
                    }""");
        }
        return s;
    }

    @Test
    @DisplayName("A rule only registers where the host shows its change, and an unreadable host leaves all off")
    void followsTheHost() {
        assertFalse(LegacyCommonMembersBridge.shape(name -> null).any());
        ClassNode boat = new ClassNode();
        boat.name = LegacyCommonMembersBridge.BOAT;
        boat.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "<init>", LegacyCommonMembersBridge.NEW_BOAT, null, null));
        LegacyCommonMembersBridge.Shape shape = LegacyCommonMembersBridge.shape(Map.of(boat.name, boat)::get);
        assertTrue(shape.boats());
        assertFalse(shape.ruleTests());
    }

    @Test
    @DisplayName("An old boat's super call asks the boat's own drop item, and an old rule test override is reached through the current test")
    void boatsAndRuleTests() throws Exception {
        ClassNode boat = new ClassNode();
        boat.name = LegacyCommonMembersBridge.BOAT;
        boat.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "<init>", LegacyCommonMembersBridge.NEW_BOAT, null, null));
        ClassNode rule = new ClassNode();
        rule.name = LegacyCommonMembersBridge.RULE_TEST;
        rule.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "test", LegacyCommonMembersBridge.NEW_RULE, null, null));
        LegacyCommonMembersBridge.register(transformer, Map.of(boat.name, boat, rule.name, rule)::get);

        ClassNode myBoat = read(LegacyCommonMembersBridge.apply(subclass("mod/MyBoat", LegacyCommonMembersBridge.BOAT, true)));
        List<String> boatCalls = calls(myBoat, "<init>").stream().map(c -> c.owner + "." + c.name).toList();
        assertEquals(List.of("java/util/concurrent/atomic/AtomicReference.<init>", LegacyCommonMembersBridge.BOAT_DROPS + ".of",
                LegacyCommonMembersBridge.BOAT + ".<init>", "java/util/concurrent/atomic/AtomicReference.set"), boatCalls,
                "the supplier holds the boat once its super call returns");
        assertEquals(LegacyCommonMembersBridge.NEW_BOAT, calls(myBoat, "<init>").get(2).desc);
        for (MethodNode method : myBoat.methods) new Analyzer<>(new BasicVerifier()).analyze(myBoat.name, method);

        ClassNode myRule = read(LegacyCommonMembersBridge.apply(subclass("mod/MyRule", LegacyCommonMembersBridge.RULE_TEST, false)));
        MethodNode bridge = myRule.methods.stream().filter(m -> m.desc.equals(LegacyCommonMembersBridge.NEW_RULE)).findFirst().orElseThrow();
        new Analyzer<>(new BasicVerifier()).analyze(myRule.name, bridge);
        assertEquals(LegacyCommonMembersBridge.OLD_RULE, calls(myRule, "test").stream()
                .filter(c -> c.owner.equals("mod/MyRule")).findFirst().orElseThrow().desc);
    }

    @Test
    @DisplayName("A mod's rule test that extends another mod's rule test gets the current test too")
    void ruleTestSubclassOfAModRuleTest() {
        ClassNode rule = new ClassNode();
        rule.name = LegacyCommonMembersBridge.RULE_TEST;
        rule.methods.add(new MethodNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "test", LegacyCommonMembersBridge.NEW_RULE, null, null));
        LegacyCommonMembersBridge.register(transformer, Map.of(rule.name, rule)::get);
        byte[] parent = subclass("mod/BaseRule", LegacyCommonMembersBridge.RULE_TEST, false);
        byte[] child = subclass("mod/ChildRule", "mod/BaseRule", false);
        transformer.setJarClassBytesProvider(Map.of("mod/BaseRule", parent, "mod/ChildRule", child)::get);
        try {
            ClassNode fixed = read(LegacyCommonMembersBridge.apply(child));
            assertTrue(fixed.methods.stream().anyMatch(m -> m.desc.equals(LegacyCommonMembersBridge.NEW_RULE)));
        } finally {
            transformer.setJarClassBytesProvider(null);
        }
    }

    @Test
    @DisplayName("An old armor call moved onto Retromod's generated armor base reads the slot from the item's component")
    void armorSlotCallsReachTheHelper() {
        ClassNode item = new ClassNode();
        item.name = "net/minecraft/world/item/Item";
        LegacyCommonMembersBridge.register(transformer, Map.of(item.name, item)::get);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "mod/ArmorUser", null, "java/lang/Object", null);
        MethodVisitor m = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "slot",
                "(Lcom/retromod/generated/LegacyArmorItem;)" + LegacyCommonMembersBridge.SLOT_DESC.substring(2), null, null);
        m.visitCode();
        m.visitVarInsn(Opcodes.ALOAD, 0);
        m.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "com/retromod/generated/LegacyArmorItem", "getEquipmentSlot", LegacyCommonMembersBridge.SLOT_DESC, false);
        m.visitInsn(Opcodes.ARETURN);
        m.visitMaxs(0, 0);
        m.visitEnd();
        cw.visitEnd();

        MethodInsnNode call = calls(read(LegacyCommonMembersBridge.apply(cw.toByteArray())), "slot").get(0);
        assertEquals(LegacyCommonMembersBridge.HELPER + ".equipmentSlot", call.owner + "." + call.name);
    }

    @Test
    @DisplayName("The boat's drop supplier answers the boat's own renamed getDropItem")
    void boatDropAsksTheBoat() {
        java.util.concurrent.atomic.AtomicReference<Object> holder = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.function.Supplier<Object> drop = com.retromod.shim.common.embedded.LegacyBoatDrops.of(holder, "OAK_BOAT");
        holder.set(new RenamedBoat());
        assertEquals("birch boat", drop.get());
    }

    /** What HostFinalOverrideAdapter leaves of an old boat's getDropItem override. */
    public static final class RenamedBoat {
        @SuppressWarnings("unused")
        private Object retromod$final$getDropItem() {
            return "birch boat";
        }
    }

    /** A boat whose constructor calls the old two-argument super, or a rule test with only the old test. */
    private static byte[] subclass(String name, String superName, boolean boat) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, superName, null);
        if (boat) {
            MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", LegacyCommonMembersBridge.OLD_BOAT, null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitVarInsn(Opcodes.ALOAD, 2);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", LegacyCommonMembersBridge.OLD_BOAT, false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
        } else {
            MethodVisitor test = cw.visitMethod(Opcodes.ACC_PUBLIC, "test", LegacyCommonMembersBridge.OLD_RULE, null, null);
            test.visitCode();
            test.visitInsn(Opcodes.ICONST_1);
            test.visitInsn(Opcodes.IRETURN);
            test.visitMaxs(0, 0);
            test.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static List<MethodInsnNode> calls(ClassNode node, String method) {
        List<MethodInsnNode> calls = new java.util.ArrayList<>();
        node.methods.stream().filter(m -> m.name.equals(method)).forEach(m -> m.instructions.forEach(i -> {
            if (i instanceof MethodInsnNode c) calls.add(c);
        }));
        return calls;
    }
}
