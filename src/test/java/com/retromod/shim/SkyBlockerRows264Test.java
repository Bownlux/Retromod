/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SkyBlocker's last 26.3 names on 26.4: two transparency sets 26.4 builds per stage, and the recipe book tab's sprites. */
class SkyBlockerRows264Test {

    private static final String PIPELINES = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyRenderPipelines";
    private static final String OIT_SET = RebuiltApiClasses.ROOT + "minecraft/client/renderer/oit/LegacyOitPipelineSet";
    private static final String RECIPE_TABS = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/recipebook/LegacyRecipeBookTabs";
    private static final String OLD_PIPELINES = "net/minecraft/client/renderer/RenderPipelines";
    private static final String OLD_OIT_SET = "Lnet/minecraft/client/renderer/oit/OitPipelineSet;";
    private static final String SPRITES = "Lnet/minecraft/client/gui/components/WidgetSprites;";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private RetromodTransformer transformer;

    @BeforeEach
    void registerFor264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(transformer);
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void theTranslucentBlockAndFilledBoxSetsReadTheRebuiltGetters() {
        MethodNode read = transformed(reader("probe/Primitives", new String[][] {
                {OLD_PIPELINES, "OIT_TRANSLUCENT_BLOCK", OLD_OIT_SET}, {OLD_PIPELINES, "OIT_DEBUG_FILLED_BOX", OLD_OIT_SET}}));
        assertTrue(calls(read, PIPELINES, "oitTranslucentBlock", "()L" + OIT_SET + ";"), "BlockHologramFeatureRenderer's set");
        assertTrue(calls(read, PIPELINES, "oitDebugQuads", "()L" + OIT_SET + ";"),
                "the filled box set is the debug quads set, as the plain filled box pipeline is");
        assertFalse(reads(read, OLD_PIPELINES));
    }

    @Test
    void theOldRecipeBookTabSpritesAreRebuiltWhicheverOwnerTheReadNames() {
        MethodNode read = transformed(reader("probe/Tabs", new String[][] {
                {"net/minecraft/client/gui/screens/recipebook/RecipeBookTabButton", "SPRITES", SPRITES},
                {"net/minecraft/client/gui/components/TabButton", "SPRITES", SPRITES}}));
        assertTrue(calls(read, RECIPE_TABS, "tabSprites", "()" + SPRITES));
        assertFalse(reads(read, "net/minecraft/client/gui/components/TabButton"), "26.4's TabButton has no sprites field");
        assertFalse(reads(read, "net/minecraft/client/gui/screens/recipebook/RecipeBookTabButton"));
    }

    // A 26.3 class whose read() loads each static field and drops it.
    private static byte[] reader(String name, String[][] fields) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, name, null, "java/lang/Object", null);
        MethodVisitor read = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()V", null, null);
        read.visitCode();
        for (String[] field : fields) {
            read.visitFieldInsn(Opcodes.GETSTATIC, field[0], field[1], field[2]);
            read.visitInsn(Opcodes.POP);
        }
        read.visitInsn(Opcodes.RETURN);
        read.visitMaxs(0, 0);
        read.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private MethodNode transformed(byte[] bytes) {
        String name = new ClassReader(bytes).getClassName();
        ClassNode node = new ClassNode();
        new ClassReader(transformer.transformClass(bytes, name)).accept(node, 0);
        return node.methods.stream().filter(m -> m.name.equals("read")).findFirst().orElseThrow();
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && call.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean reads(MethodNode method, String owner) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(owner)) return true;
        }
        return false;
    }
}
