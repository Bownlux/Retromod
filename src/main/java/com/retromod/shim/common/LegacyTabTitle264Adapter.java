/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.SafeClassWriter;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;

/** Keeps the title an old tab passes to {@code GridLayoutTab}, which 26.4 builds without one. */
public final class LegacyTabTitle264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-tab-title");

    public static final String FLAG = "tab-title-264";
    static final String GRID_TAB = "net/minecraft/client/gui/components/tabs/GridLayoutTab";
    static final String TAB = "net/minecraft/client/gui/components/tabs/Tab";
    static final String TABS = RebuiltApiClasses.ROOT + "minecraft/client/gui/components/tabs/LegacyTabs";
    private static final String COMPONENT = "Lnet/minecraft/network/chat/Component;";
    static final String OLD_SUPER = "(" + COMPONENT + ")V";

    private LegacyTabTitle264Adapter() {}

    /** Turns the adapter on and sends old title reads and tab bar calls to {@code LegacyTabs}. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, TABS);
        t.enablePostProcess(FLAG);
        String getTitle = "(L" + TAB + ";)" + COMPONENT;
        t.registerMethodRedirect(TAB, "getTabTitle", "()" + COMPONENT, TABS, "title", getTitle, true);
        t.registerMethodRedirect(GRID_TAB, "getTabTitle", "()" + COMPONENT, TABS, "title", getTitle, true);
        String builder = "net/minecraft/client/gui/components/tabs/MenuTabBar$Builder";
        t.registerMethodRedirect(builder, "addTab", "(L" + TAB + ";)L" + builder + ";", TABS, "addTab",
                "(L" + builder + ";L" + TAB + ";)L" + builder + ";", true);
        t.registerMethodRedirect(builder, "addTabs", "([L" + TAB + ";)L" + builder + ";", TABS, "addTabs",
                "(L" + builder + ";[L" + TAB + ";)L" + builder + ";", true);
    }

    /** Returns the original bytes unless the class extends {@code GridLayoutTab} with an old {@code super(title)}. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains(GRID_TAB)) {
            return classBytes;
        }
        try {
            ClassReader reader = new ClassReader(classBytes);
            if (!GRID_TAB.equals(reader.getSuperName())) return classBytes;
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            if (StaticFieldIdStamper.isMixin(node)) return classBytes;
            int changes = rewriteSuperCalls(node);
            if (changes == 0) return classBytes;
            addTitleGetter(node);
            SafeClassWriter writer = new SafeClassWriter(reader, ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Kept the title of old tab {}", node.name);
            return writer.toByteArray();
        } catch (Throwable t) {
            LOGGER.debug("Old tab title adaptation skipped ({}); left unchanged", t.toString());
            return classBytes;
        }
    }

    // super(title) becomes: hand the title over, super(), then claim it for this tab.
    private static int rewriteSuperCalls(ClassNode node) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (!method.name.equals("<init>") || method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() != Opcodes.INVOKESPECIAL
                        || !call.owner.equals(GRID_TAB) || !call.name.equals("<init>") || !call.desc.equals(OLD_SUPER)) {
                    continue;
                }
                method.instructions.insertBefore(call, new MethodInsnNode(Opcodes.INVOKESTATIC, TABS, "stashTitle",
                        "(" + COMPONENT + ")V", false));
                call.desc = "()V";
                InsnList claim = new InsnList();
                claim.add(new VarInsnNode(Opcodes.ALOAD, 0));
                claim.add(new MethodInsnNode(Opcodes.INVOKESTATIC, TABS, "claimTitle", "(L" + TAB + ";)V", false));
                method.instructions.insert(call, claim);
                changes++;
            }
        }
        return changes;
    }

    // Calls that name the tab's own class still find getTabTitle(), now answered from the kept title.
    private static void addTitleGetter(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (method.name.equals("getTabTitle") && method.desc.equals("()" + COMPONENT)) return;
        }
        MethodNode getter = new MethodNode(Opcodes.ACC_PUBLIC, "getTabTitle", "()" + COMPONENT, null, null);
        getter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        getter.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, TABS, "claimedTitle",
                "(L" + TAB + ";)" + COMPONENT, false));
        getter.instructions.add(new InsnNode(Opcodes.ARETURN));
        node.methods.add(getter);
    }
}
