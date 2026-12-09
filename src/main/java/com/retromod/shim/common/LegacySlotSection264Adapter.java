/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Gives the slot constructors Retromod's own rebuilt slots call the screen section every 26.4 slot takes. */
public final class LegacySlotSection264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-slot-section");

    public static final String FLAG = "slot-section-264";
    static final String SLOT = "net/minecraft/world/inventory/Slot";
    static final String SECTION = SLOT + "$Section";
    static final String STACK_COPY_SLOT = "net/neoforged/neoforge/world/inventory/StackCopySlot";
    private static final String L_SECTION = "L" + SECTION + ";";

    // Each 26.3 constructor; its 26.4 form takes the section after the same arguments.
    private static final Map<String, String> OLD_CONSTRUCTORS = Map.of(
            SLOT, "(Lnet/minecraft/world/Container;III)V",
            STACK_COPY_SLOT, "(III)V");

    private LegacySlotSection264Adapter() {}

    /** Registers the section for old mods and for Retromod's own classes; the 26.4 shim calls it. */
    public static void register(RetromodTransformer t) {
        // A mod's NeoForge copy slot is a container slot, as LegacyMembers264 already makes a mod's plain slot.
        String copySlot = OLD_CONSTRUCTORS.get(STACK_COPY_SLOT);
        t.registerSuperConstructorRedirect(STACK_COPY_SLOT, copySlot, withSection(copySlot), SECTION, "CONTAINER", L_SECTION);
        // Retromod's own classes never pass through the mod transform, so they take the same change here.
        t.registerHostCodeAdapter(FLAG, LegacySlotSection264Adapter::apply);
    }

    /** Returns the original bytes when the class makes no old slot constructor call, or when rewriting fails. */
    public static byte[] apply(byte[] classBytes) {
        String constants = classBytes == null ? "" : new String(classBytes, StandardCharsets.ISO_8859_1);
        if (!constants.contains(SLOT) && !constants.contains(STACK_COPY_SLOT)) return classBytes;
        try {
            ClassReader reader = new ClassReader(classBytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            int changes = 0;
            for (MethodNode method : node.methods) {
                if (method.instructions == null) continue;
                for (AbstractInsnNode insn : method.instructions.toArray()) {
                    if (insn instanceof MethodInsnNode call && isOldConstructor(call)) {
                        // The section goes on top of the old arguments, which leaves every stack map frame as it was.
                        method.instructions.insertBefore(call, new FieldInsnNode(Opcodes.GETSTATIC, SECTION, "CONTAINER", L_SECTION));
                        call.desc = withSection(call.desc);
                        changes++;
                    }
                }
            }
            if (changes == 0) return classBytes;
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Gave {} old slot constructor call(s) in {} the container section", changes, node.name);
            return writer.toByteArray();
        } catch (RuntimeException failure) {
            LOGGER.debug("Slot section adaptation skipped ({}); left unchanged", failure.toString());
            return classBytes;
        }
    }

    // A super call or a plain new of either class, as compiled against 26.3.
    private static boolean isOldConstructor(MethodInsnNode call) {
        return call.getOpcode() == Opcodes.INVOKESPECIAL && "<init>".equals(call.name)
                && call.desc.equals(OLD_CONSTRUCTORS.get(call.owner));
    }

    private static String withSection(String oldDesc) {
        return oldDesc.replace(")V", L_SECTION + ")V");
    }
}
