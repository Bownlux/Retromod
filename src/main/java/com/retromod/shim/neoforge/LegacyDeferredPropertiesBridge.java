/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

import java.util.ArrayList;
import java.util.List;

import static org.objectweb.asm.Opcodes.*;

/** Keeps NeoForge 1.21.x item and block registrations that pass their properties directly working on 26.1 and newer. */
public final class LegacyDeferredPropertiesBridge {

    static final String CALLS = "com/retromod/generated/LegacyDeferredProperties";
    static final String ITEMS = "net/neoforged/neoforge/registries/DeferredRegister$Items";
    static final String BLOCKS = "net/neoforged/neoforge/registries/DeferredRegister$Blocks";
    private static final String ITEM_PROPERTIES = "Lnet/minecraft/world/item/Item$Properties;";
    private static final String BLOCK_PROPERTIES = "Lnet/minecraft/world/level/block/state/BlockBehaviour$Properties;";
    private static final String SUPPLIER = "Ljava/util/function/Supplier;";
    private static final String ITEM = ")Lnet/neoforged/neoforge/registries/DeferredItem;";
    private static final String BLOCK = ")Lnet/neoforged/neoforge/registries/DeferredBlock;";

    /** Owner, name, and the 1.21.11 descriptor whose last argument is the properties 26.1 takes through a supplier. */
    static final String[][] FORMS = {
            {ITEMS, "registerSimpleItem", "(Ljava/lang/String;" + ITEM_PROPERTIES + ITEM},
            {ITEMS, "registerItem", "(Ljava/lang/String;Ljava/util/function/Function;" + ITEM_PROPERTIES + ITEM},
            {ITEMS, "registerSimpleBlockItem", "(Ljava/lang/String;" + SUPPLIER + ITEM_PROPERTIES + ITEM},
            {ITEMS, "registerSimpleBlockItem", "(Lnet/minecraft/core/Holder;" + ITEM_PROPERTIES + ITEM},
            {BLOCKS, "registerSimpleBlock", "(Ljava/lang/String;" + BLOCK_PROPERTIES + BLOCK},
            {BLOCKS, "registerBlock", "(Ljava/lang/String;Ljava/util/function/Function;" + BLOCK_PROPERTIES + BLOCK},
    };

    private LegacyDeferredPropertiesBridge() {}

    /** Registers each form the host dropped while it keeps the supplier one. */
    public static void register(RetromodTransformer t) {
        ClassNode items = ClassResourceInspector.read(ITEMS);
        ClassNode blocks = ClassResourceInspector.read(BLOCKS);
        List<String[]> dropped = new ArrayList<>();
        for (String[] form : FORMS) {
            ClassNode host = form[0].equals(ITEMS) ? items : blocks;
            // NeoForge 26.1 removed these; offline the target decides.
            boolean gone = host == null ? OfflineHostVersion.neoForgeFrom("26.1")
                    : !has(host, form[1], form[2]) && has(host, form[1], supplierForm(form[2]));
            if (gone) dropped.add(form);
        }
        if (dropped.isEmpty()) return;
        t.registerSyntheticClass(CALLS, generate(dropped));
        for (String[] form : dropped) {
            t.registerMethodRedirect(form[0], form[1], form[2], CALLS, form[1], staticForm(form[0], form[2]), true);
        }
    }

    /** The same call with the properties passed through a supplier, which sets the registry id on them as before. */
    static String supplierForm(String desc) {
        Type[] arguments = Type.getArgumentTypes(desc);
        arguments[arguments.length - 1] = Type.getType(SUPPLIER);
        return Type.getMethodDescriptor(Type.getReturnType(desc), arguments);
    }

    private static String staticForm(String owner, String desc) {
        return "(L" + owner + ";" + desc.substring(1);
    }

    /** A supplier of one properties object, and a static form of each dropped call that hands the host one. */
    static byte[] generate(List<String[]> forms) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, CALLS, null, "java/lang/Object",
                new String[]{"java/util/function/Supplier"});
        cw.visitField(ACC_PRIVATE | ACC_FINAL, "properties", "Ljava/lang/Object;", null, null).visitEnd();
        MethodVisitor init = cw.visitMethod(ACC_PRIVATE, "<init>", "(Ljava/lang/Object;)V", null, null);
        init.visitCode();
        init.visitVarInsn(ALOAD, 0);
        init.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitVarInsn(ALOAD, 0);
        init.visitVarInsn(ALOAD, 1);
        init.visitFieldInsn(PUTFIELD, CALLS, "properties", "Ljava/lang/Object;");
        init.visitInsn(RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor get = cw.visitMethod(ACC_PUBLIC, "get", "()Ljava/lang/Object;", null, null);
        get.visitCode();
        get.visitVarInsn(ALOAD, 0);
        get.visitFieldInsn(GETFIELD, CALLS, "properties", "Ljava/lang/Object;");
        get.visitInsn(ARETURN);
        get.visitMaxs(0, 0);
        get.visitEnd();
        for (String[] form : forms) {
            String desc = staticForm(form[0], form[2]);
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, form[1], desc, null, null);
            mv.visitCode();
            Type[] arguments = Type.getArgumentTypes(desc);
            // The receiver and every argument before the properties pass through unchanged.
            for (int slot = 0; slot < arguments.length - 1; slot++) mv.visitVarInsn(ALOAD, slot);
            mv.visitTypeInsn(NEW, CALLS);
            mv.visitInsn(DUP);
            mv.visitVarInsn(ALOAD, arguments.length - 1);
            mv.visitMethodInsn(INVOKESPECIAL, CALLS, "<init>", "(Ljava/lang/Object;)V", false);
            mv.visitMethodInsn(INVOKEVIRTUAL, form[0], form[1], supplierForm(form[2]), false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static boolean has(ClassNode node, String name, String desc) {
        return node.methods.stream().anyMatch(method -> method.name.equals(name) && method.desc.equals(desc));
    }
}
