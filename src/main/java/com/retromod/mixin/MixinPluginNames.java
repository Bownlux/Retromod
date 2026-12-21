/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Tells whether a mixin config's plugin would judge a hook's new mixin as it judged the old one, whose name it may key on. */
final class MixinPluginNames {

    // Plugins that decide from the mixin class's own annotations, which the new mixin carries as the old one did.
    private static final Set<String> ANNOTATION_PLUGINS = Set.of(
            "me/fallenbreath/conditionalmixin/api/mixin/RestrictiveMixinConfigPlugin",
            "com/moulberry/mixinconstraints/ConstraintsMixinPlugin");
    private static final String DECIDE = "shouldApplyMixin";
    private static final String DECIDE_DESC = "(Ljava/lang/String;Ljava/lang/String;)Z";
    private static final int TARGET_NAME = 1;
    private static final int MIXIN_NAME = 2;
    private static final int MAX_DEPTH = 16;

    private MixinPluginNames() {}

    /** Why {@code plugin} may judge {@code newMixin} unlike {@code oldMixin}, both binary names as Mixin passes them, or null. */
    static String whyNotAlike(Function<String, byte[]> classes, String plugin, String oldMixin, String newMixin) {
        String name = plugin.replace('.', '/');
        for (int depth = 0; depth < MAX_DEPTH && name != null; depth++) {
            if (ANNOTATION_PLUGINS.contains(name)) return null;
            byte[] bytes = classes.apply(name);
            ClassNode node = bytes == null ? null : read(bytes);
            if (node == null) return "its config's plugin " + plugin + " decides in code this jar does not hold, perhaps by the mixin's name";
            // The nearest declaration is the one Mixin calls.
            MethodNode decide = declared(node);
            if (decide != null) {
                return judgesAlike(decide, oldMixin, newMixin) ? null
                        : "its config's plugin " + plugin + " may decide by the mixin's name, which the new mixin does not share";
            }
            name = node.superName;
        }
        return "its config's plugin " + plugin + " declares no decision Retromod can read";
    }

    /** Whether the decision is the same for both names, whatever else it reads. */
    private static boolean judgesAlike(MethodNode decide, String oldMixin, String newMixin) {
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn : decide.instructions) if (insn.getOpcode() >= 0) code.add(insn);
        // The new mixin targets another class, so the target's name may not be read at all, and the mixin's name only to
        // compare it for equality with a constant that names neither mixin.
        for (int i = 0; i < code.size(); i++) {
            if (!(code.get(i) instanceof VarInsnNode slot) || (slot.var != TARGET_NAME && slot.var != MIXIN_NAME)) continue;
            if (slot.getOpcode() != Opcodes.ALOAD || slot.var == TARGET_NAME) return false;
            String constant = equalsConstant(code, i);
            if (constant == null || constant.equals(oldMixin) || constant.equals(newMixin)) return false;
        }
        return true;
    }

    /** The constant the name loaded at {@code at} is compared with by {@code String.equals}, in either order, or null. */
    private static String equalsConstant(List<AbstractInsnNode> code, int at) {
        if (at + 2 < code.size() && code.get(at + 1) instanceof LdcInsnNode ldc && ldc.cst instanceof String text
                && isEquals(code.get(at + 2))) {
            return text;
        }
        if (at >= 1 && at + 1 < code.size() && code.get(at - 1) instanceof LdcInsnNode ldc && ldc.cst instanceof String text
                && isEquals(code.get(at + 1))) {
            return text;
        }
        return null;
    }

    private static boolean isEquals(AbstractInsnNode insn) {
        return insn instanceof MethodInsnNode call && call.getOpcode() == Opcodes.INVOKEVIRTUAL && call.owner.equals("java/lang/String")
                && call.name.equals("equals") && call.desc.equals("(Ljava/lang/Object;)Z");
    }

    private static MethodNode declared(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(DECIDE) && method.desc.equals(DECIDE_DESC) && (method.access & Opcodes.ACC_ABSTRACT) == 0
                    && (method.access & Opcodes.ACC_STATIC) == 0) {
                return method;
            }
        }
        return null;
    }

    private static ClassNode read(byte[] bytes) {
        try {
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
