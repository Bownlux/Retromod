/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.LegacyBaseSynthesizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/**
 * Amethyst Equipment, a 1.20.1 mod, on 26.3: its armor material enum implemented what is now a
 * final record, and its armor and tools, rebased onto a plain item, lost their protection and
 * damage. The old interfaces are renamed per jar, and the generated bases rebuild the components.
 */
class LegacyEquipmentBridgeTest {

    @Test
    @DisplayName("a material enum implementing the old interface marks the jar as old; a record user does not")
    void detectsOldInterfaceUse() {
        byte[] material = classImplementing("mod/ModArmorMaterials", "net/minecraft/class_1741");
        byte[] tier = classImplementing("mod/ModToolMaterials", "net/minecraft/world/item/Tier");
        assertEquals(new LegacyEquipmentBridge.Usage(true, false), LegacyEquipmentBridge.usage(material));
        assertEquals(new LegacyEquipmentBridge.Usage(false, true), LegacyEquipmentBridge.usage(tier));
        assertEquals(new LegacyEquipmentBridge.Usage(false, false),
                LegacyEquipmentBridge.usage(classImplementing("mod/Plain", "java/lang/Runnable")));
    }

    @Test
    @DisplayName("the old interface is renamed to the generated one in every class of the jar")
    void renamesTheOldInterface() {
        byte[] material = classImplementing("mod/ModArmorMaterials", "net/minecraft/class_1741");
        ClassNode out = read(LegacyEquipmentBridge.rename(material,
                Map.of("net/minecraft/class_1741", LegacyEquipmentBridge.ARMOR_MATERIAL)));
        assertEquals(List.of(LegacyEquipmentBridge.ARMOR_MATERIAL), out.interfaces);
    }

    @Test
    @DisplayName("Farmer's Delight's SkilletItem: a field and calls typed as the old Tiers enum move onto the old interface and its view")
    void oldEnumTypeFollowsTheInterface() {
        var transformer = com.retromod.core.RetromodTransformer.getInstance();
        String savedTarget = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        try {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = "26.2";
            transformer.clearRedirectsForTesting();
            LegacyEquipmentBridge.register(transformer);
            byte[] skillet = skilletShape("net/minecraft/world/item/Tiers", "IRON", "getUses");

            Map<String, String> renames = LegacyEquipmentBridge.legacyRenames(transformer, List.of(skillet));
            assertEquals(LegacyEquipmentBridge.TIER, renames.get("net/minecraft/world/item/Tiers"));
            assertEquals(LegacyEquipmentBridge.TIER, renames.get("net/minecraft/class_1834"));
            ClassNode out = read(LegacyEquipmentBridge.apply(LegacyEquipmentBridge.rename(skillet, renames)));

            assertEquals("L" + LegacyEquipmentBridge.TIER + ";", out.fields.get(0).desc);
            MethodInsnNode constant = (MethodInsnNode) Arrays.stream(method(out, "<clinit>").instructions.toArray())
                    .filter(MethodInsnNode.class::isInstance).findFirst().orElseThrow();
            assertEquals(LegacyEquipmentBridge.TIER_VIEW + ".IRON()L" + LegacyEquipmentBridge.TIER + ";",
                    constant.owner + "." + constant.name + constant.desc);
            MethodInsnNode uses = (MethodInsnNode) Arrays.stream(method(out, "uses").instructions.toArray())
                    .filter(MethodInsnNode.class::isInstance).findFirst().orElseThrow();
            assertEquals(LegacyEquipmentBridge.TIER + ".getUses", uses.owner + "." + uses.name,
                    "the transformer's own pass then makes this an interface call");
        } finally {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = savedTarget;
            transformer.clearRedirectsForTesting();
        }
    }

    @Test
    @DisplayName("Deeper and Darker's getDefense(type) and getMaterial() go to the support class, which reads the record's defense map")
    void oldArmorMaterialCallsAnswer() {
        var transformer = com.retromod.core.RetromodTransformer.getInstance();
        String savedTarget = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        try {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = "26.2";
            transformer.clearRedirectsForTesting();
            RemovedItemBaseBridge.register(transformer);
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            cw.visit(V17, ACC_PUBLIC, "mod/WardenArmor", null, "java/lang/Object", null);
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "read", "(Ljava/lang/Object;Ljava/lang/Object;)V", null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitTypeInsn(CHECKCAST, "net/minecraft/world/item/equipment/ArmorMaterial");
            mv.visitVarInsn(ALOAD, 1);
            mv.visitTypeInsn(CHECKCAST, "net/minecraft/world/item/equipment/ArmorType");
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/world/item/equipment/ArmorMaterial", "getDefense",
                    "(Lnet/minecraft/world/item/equipment/ArmorType;)I", false);
            mv.visitInsn(POP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitTypeInsn(CHECKCAST, "net/minecraft/world/item/ArmorItem");
            mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/world/item/ArmorItem", "getMaterial", "()Lnet/minecraft/core/Holder;", false);
            mv.visitInsn(POP);
            mv.visitInsn(RETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
            cw.visitEnd();

            ClassNode out = read(transformer.transformClass(cw.toByteArray(), "mod/WardenArmor"));
            List<String> calls = Arrays.stream(method(out, "read").instructions.toArray())
                    .filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast)
                    .map(call -> call.owner + "." + call.name).toList();
            assertEquals(List.of(LegacyEquipmentBridge.SUPPORT + ".armorDefense", LegacyEquipmentBridge.SUPPORT + ".armorMaterial"), calls);
        } finally {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = savedTarget;
            transformer.clearRedirectsForTesting();
        }
        assertEquals(6, com.retromod.shim.common.embedded.LegacyEquipmentSupport.armorDefense(
                new DefenseRecord(Map.of("CHESTPLATE", 6)), "CHESTPLATE"));
        assertEquals(0, com.retromod.shim.common.embedded.LegacyEquipmentSupport.armorDefense(
                new DefenseRecord(Map.of("CHESTPLATE", 6)), "HELMET"), "a type the material leaves out has no defense");
    }

    /** A material with the record's defense map. */
    public static final class DefenseRecord {
        private final Map<String, Integer> defense;

        DefenseRecord(Map<String, Integer> defense) {
            this.defense = defense;
        }

        public Map<String, Integer> defense() {
            return defense;
        }
    }

    /** A class with a static field typed as {@code tiers}, set from one constant and read through one method. */
    private static byte[] skilletShape(String tiers, String constant, String method) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Skillet", null, "java/lang/Object", null);
        cw.visitField(ACC_PUBLIC | ACC_STATIC | ACC_FINAL, "TIER", "L" + tiers + ";", null, null).visitEnd();
        MethodVisitor clinit = cw.visitMethod(ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitFieldInsn(GETSTATIC, tiers, constant, "L" + tiers + ";");
        clinit.visitFieldInsn(PUTSTATIC, "mod/Skillet", "TIER", "L" + tiers + ";");
        clinit.visitInsn(RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        MethodVisitor uses = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "uses", "()I", null, null);
        uses.visitCode();
        uses.visitFieldInsn(GETSTATIC, "mod/Skillet", "TIER", "L" + tiers + ";");
        uses.visitMethodInsn(INVOKEVIRTUAL, tiers, method, "()I", false);
        uses.visitInsn(IRETURN);
        uses.visitMaxs(0, 0);
        uses.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("the old Tiers.values() and valueOf(name) answer with the views, in the enum's order")
    void oldEnumStaticsAnswerWithViews() throws Exception {
        ClassNode tier = read(LegacyEquipmentBridge.generateInterface(LegacyEquipmentBridge.TIER,
                LegacyEquipmentBridge.TIER_METHODS, LegacyEquipmentBridge.TIER_VIEW, LegacyEquipmentBridge.TIER_ENUM_ORDER));
        MethodNode values = method(tier, "values");
        assertEquals("()[L" + LegacyEquipmentBridge.TIER + ";", values.desc);
        List<String> order = Arrays.stream(values.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(i -> ((MethodInsnNode) i).owner + "." + ((MethodInsnNode) i).name).toList();
        assertEquals(LegacyEquipmentBridge.TIER_ENUM_ORDER.stream().map(c -> LegacyEquipmentBridge.TIER_VIEW + "." + c).toList(),
                order);
        assertEquals("(Ljava/lang/String;)L" + LegacyEquipmentBridge.TIER + ";", method(tier, "valueOf").desc);
        for (MethodNode method : tier.methods) {
            if ((method.access & ACC_ABSTRACT) == 0) new Analyzer<>(new BasicVerifier()).analyze(tier.name, method);
        }
    }

    @Test
    @DisplayName("a view names itself with the old enum constant, CHAIN for chainmail, as KubeJS keys tiers by toString()")
    void viewsNameThemselvesLikeTheOldEnum() throws Exception {
        ClassNode view = read(LegacyEquipmentBridge.generateView(LegacyEquipmentBridge.ARMOR_VIEW,
                LegacyEquipmentBridge.ARMOR_MATERIAL, LegacyEquipmentBridge.ARMOR_METHODS,
                "net/minecraft/world/item/equipment/ArmorMaterials", "net/minecraft/world/item/equipment/ArmorMaterial",
                LegacyEquipmentBridge.ARMOR_CONSTANTS));
        List<Object> names = Arrays.stream(method(view, "<clinit>").instructions.toArray())
                .filter(org.objectweb.asm.tree.LdcInsnNode.class::isInstance)
                .map(insn -> ((org.objectweb.asm.tree.LdcInsnNode) insn).cst).toList();
        assertEquals(List.of("LEATHER", "CHAIN", "IRON", "GOLD", "DIAMOND", "TURTLE", "NETHERITE"), names);
        for (String accessor : List.of("toString", "name")) {
            MethodNode method = method(view, accessor);
            assertEquals("()Ljava/lang/String;", method.desc);
            new Analyzer<>(new BasicVerifier()).analyze(view.name, method);
        }
        ClassNode tier = read(LegacyEquipmentBridge.generateInterface(LegacyEquipmentBridge.TIER,
                LegacyEquipmentBridge.TIER_METHODS, LegacyEquipmentBridge.TIER_VIEW, LegacyEquipmentBridge.TIER_ENUM_ORDER));
        assertEquals(0, method(tier, "name").access & ACC_ABSTRACT, "an old Tiers.name() call resolves on the interface");
    }

    @Test
    @DisplayName("a view of a vanilla material answers every old method through the support class")
    void viewsVerify() throws Exception {
        ClassNode view = read(LegacyEquipmentBridge.generateView(LegacyEquipmentBridge.TIER_VIEW,
                LegacyEquipmentBridge.TIER, LegacyEquipmentBridge.TIER_METHODS, "net/minecraft/world/item/ToolMaterial",
                "net/minecraft/world/item/ToolMaterial", LegacyEquipmentBridge.TIER_CONSTANTS));
        for (String method : LegacyEquipmentBridge.TIER_METHODS.keySet()) {
            assertTrue(view.methods.stream().anyMatch(m -> m.name.equals(method)), method);
        }
        assertTrue(view.methods.stream().anyMatch(m -> m.name.equals("IRON")), "Tiers.IRON needs a view");
        for (MethodNode method : view.methods) {
            new Analyzer<>(new BasicVerifier()).analyze(view.name, method);
        }
    }

    @Test
    @DisplayName("on 26.1 and 26.2 an old axe, shovel, or hoe is built on the surviving class from a converted tier")
    void survivingToolFactoriesBuildTheRealClass() throws Exception {
        ClassNode tools = read(LegacyEquipmentBridge.generateTools());
        for (String tool : List.of("axe", "shovel", "hoe")) {
            MethodNode factory = tools.methods.stream().filter(m -> m.name.equals(tool)).findFirst().orElseThrow();
            List<String> calls = Arrays.stream(factory.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                    .map(i -> ((MethodInsnNode) i).name + ((MethodInsnNode) i).desc).toList();
            assertTrue(calls.get(1).startsWith("<init>(Lnet/minecraft/world/item/ToolMaterial;FF"), calls.toString());
        }
        assertTrue(tools.methods.stream().anyMatch(m -> m.name.equals("hoe") && m.desc.startsWith(
                "(L" + LegacyEquipmentBridge.TIER + ";IF")), "the old hoe took an int damage");
        for (MethodNode method : tools.methods) {
            new Analyzer<>(new BasicVerifier()).analyze(tools.name, method);
        }
    }

    @Test
    @DisplayName("old armor and horse armor textures become one equipment asset with three layers")
    void migratesArmorTextures() {
        Map<String, byte[]> jar = new java.util.LinkedHashMap<>();
        jar.put("assets/minecraft/textures/models/armor/amethyst_layer_1.png", new byte[]{1});
        jar.put("assets/minecraft/textures/models/armor/amethyst_layer_2.png", new byte[]{2});
        jar.put("assets/minecraft/textures/entity/horse/armor/horse_armor_amethyst.png", new byte[]{3});

        Map<String, byte[]> added = LegacyEquipmentBridge.armorAssetEntries(jar.keySet(), jar::get);

        String asset = new String(added.get("assets/minecraft/equipment/amethyst.json"));
        for (String layer : List.of("humanoid", "humanoid_leggings", "horse_body")) {
            assertTrue(asset.contains("\"" + layer + "\": [{\"texture\": \"minecraft:amethyst\"}]"), asset);
        }
        String equipment = "assets/minecraft/textures/entity/equipment/";
        assertArrayEquals(new byte[]{2}, added.get(equipment + "humanoid_leggings/amethyst.png"));
        assertArrayEquals(new byte[]{3}, added.get(equipment + "horse_body/amethyst.png"));
    }

    @Test
    @DisplayName("a retextured vanilla armor never replaces vanilla's equipment asset")
    void keepsVanillaEquipmentAssets() {
        Map<String, byte[]> jar = new java.util.LinkedHashMap<>();
        jar.put("assets/minecraft/textures/models/armor/iron_layer_1.png", new byte[]{1});
        jar.put("assets/minecraft/textures/models/armor/iron_layer_2.png", new byte[]{2});

        Map<String, byte[]> added = LegacyEquipmentBridge.armorAssetEntries(jar.keySet(), jar::get, "26.3");

        assertFalse(added.containsKey("assets/minecraft/equipment/iron.json"),
                "vanilla's iron asset carries horse, baby and trim layers a copy would drop");
        assertArrayEquals(new byte[]{1},
                added.get("assets/minecraft/textures/entity/equipment/humanoid/iron.png"),
                "the retextured layer still applies through vanilla's own asset");
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} on {1} and {2}")
    @org.junit.jupiter.params.provider.CsvSource({
            "copper, 1.21.8, 1.21.9",
            "saddle, 1.21.4, 1.21.5",
            "red_harness, 1.21.5, 1.21.6",
            "trader_llama_baby, 1.21.11, 26.1"
    })
    @DisplayName("an unnamespaced armor gets its own asset on hosts that predate vanilla's of that name")
    void vanillaEquipmentAssetsAreSkippedOnlyWhereTheHostShipsThem(String name, String before,
                                                                  String from) {
        Map<String, byte[]> jar = new java.util.LinkedHashMap<>();
        jar.put("assets/minecraft/textures/models/armor/" + name + "_layer_1.png", new byte[]{1});
        String asset = "assets/minecraft/equipment/" + name + ".json";

        assertTrue(LegacyEquipmentBridge.armorAssetEntries(jar.keySet(), jar::get, before).containsKey(asset),
                "Minecraft " + before + " has no " + name + " asset, so the armor needs its own");
        assertFalse(LegacyEquipmentBridge.armorAssetEntries(jar.keySet(), jar::get, from).containsKey(asset),
                "Minecraft " + from + " ships its own " + name + " asset");
    }

    @Test
    @DisplayName("dyeable armor keeps a dyed base layer under its overlay, and its item joins #minecraft:dyeable")
    void dyeableArmorAssetsAndTag() {
        Map<String, byte[]> jar = new java.util.LinkedHashMap<>();
        jar.put("assets/mod/textures/models/armor/cloth_layer_1.png", new byte[]{1});
        jar.put("assets/mod/textures/models/armor/cloth_layer_1_overlay.png", new byte[]{2});
        jar.put("assets/mod/models/item/cloth_helmet.json",
                "{\"parent\": \"item/generated\", \"textures\": {\"layer0\": \"mod:item/cloth_helmet\", \"layer1\": \"mod:item/cloth_helmet_overlay\"}}".getBytes());
        jar.put("assets/mod/models/item/plain.json", "{\"textures\": {\"layer0\": \"mod:item/plain\"}}".getBytes());

        Map<String, byte[]> added = LegacyEquipmentBridge.armorAssetEntries(jar.keySet(), jar::get);

        String asset = new String(added.get("assets/mod/equipment/cloth.json"));
        assertTrue(asset.contains("{\"texture\": \"mod:cloth\", \"dyeable\": {\"color_when_undyed\": -6265536}}, "
                + "{\"texture\": \"mod:cloth_overlay\"}"), asset);
        assertArrayEquals(new byte[]{2}, added.get("assets/mod/textures/entity/equipment/humanoid/cloth_overlay.png"));
        String tag = new String(added.get("data/minecraft/tags/item/dyeable.json"));
        assertTrue(tag.contains("\"id\": \"mod:cloth_helmet\", \"required\": false"), tag);
        assertFalse(tag.contains("mod:plain"), tag);
    }

    @Test
    @DisplayName("the old dyeable interface answers its color methods through the support class")
    void dyeableInterfaceVerifies() throws Exception {
        ClassNode dyeable = read(LegacyEquipmentBridge.generateDyeableInterface());
        assertEquals(List.of("getColor", "hasCustomColor", "clearColor", "setColor"),
                dyeable.methods.stream().map(m -> m.name).toList());
        for (MethodNode method : dyeable.methods) {
            assertEquals(0, method.access & ACC_ABSTRACT, method.name + " must be a default method");
            new Analyzer<>(new BasicVerifier()).analyze(dyeable.name, method);
        }
    }

    @Test
    @DisplayName("a legacy base constructor hands every old argument to the adapter with the properties")
    void baseConstructorCallsTheAdapter() {
        String properties = "Lnet/minecraft/world/item/Item$Properties;";
        var adapter = new LegacyBaseSynthesizer.ArgumentAdapter("support/Equipment", "adapt", "sword", properties);
        ClassNode base = read(LegacyBaseSynthesizer.generate("gen/LegacySwordItem", "net/minecraft/world/item/Item",
                "(" + properties + ")V", List.of("(Lgen/Tier;IF" + properties + ")V"), adapter));
        MethodNode ctor = base.methods.stream()
                .filter(m -> m.name.equals("<init>") && m.desc.startsWith("(Lgen/Tier;")).findFirst().orElseThrow();
        List<String> calls = Arrays.stream(ctor.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(i -> ((MethodInsnNode) i).owner + "." + ((MethodInsnNode) i).name).toList();
        assertEquals(List.of("java/lang/Integer.valueOf", "java/lang/Float.valueOf", "support/Equipment.adapt",
                "net/minecraft/world/item/Item.<init>"), calls);
    }

    private static byte[] classImplementing(String name, String iface) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, name, null, "java/lang/Object", new String[]{iface});
        MethodVisitor init = cw.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    @Test
    @DisplayName("#366: a tool's createAttributes on its own class goes to the helper")
    void toolAttributesGoToTheHelper() {
        String modifiers = "Lnet/minecraft/world/item/component/ItemAttributeModifiers;";
        org.objectweb.asm.ClassWriter cw = new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        cw.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, "mod/Pick", null, "java/lang/Object", null);
        org.objectweb.asm.MethodVisitor mv = cw.visitMethod(org.objectweb.asm.Opcodes.ACC_STATIC, "attributes",
                "(L" + LegacyEquipmentBridge.TIER + ";)" + modifiers, null, null);
        mv.visitCode();
        mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD, 0);
        mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_1);
        mv.visitInsn(org.objectweb.asm.Opcodes.FCONST_0);
        mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC, "mod/Pick", "createAttributes",
                "(L" + LegacyEquipmentBridge.TIER + ";FF)" + modifiers, false);
        mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(LegacyEquipmentBridge.retargetToolAttributes(cw.toByteArray())).accept(node, 0);

        java.util.List<String> calls = new java.util.ArrayList<>();
        for (org.objectweb.asm.tree.AbstractInsnNode insn : node.methods.get(0).instructions) {
            if (insn instanceof org.objectweb.asm.tree.MethodInsnNode call) calls.add(call.owner + "." + call.name);
        }
        assertEquals(java.util.List.of(LegacyEquipmentBridge.SUPPORT + ".diggerAttributes"), calls);
    }
}
