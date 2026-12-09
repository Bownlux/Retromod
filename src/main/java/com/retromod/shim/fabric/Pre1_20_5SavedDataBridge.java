/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.fabric;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.LegacySavedDataFactoryShim;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.objectweb.asm.Opcodes.*;

/** Keeps 1.20.2 to 1.20.4 world saved data of intermediary-named Fabric mods working on 1.20.5 and newer hosts before 26.1. */
public final class Pre1_20_5SavedDataBridge {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    public static final String FLAG = "pre1205SavedData";
    static final String FACTORY = "com/retromod/generated/LegacySavedDataTypes";
    static final String LOADER = FACTORY + "$Loader";

    static final String SAVED_DATA = "net/minecraft/class_18";
    static final String TYPE = "net/minecraft/class_18$class_8645";
    static final String FIX_TYPES = "net/minecraft/class_4284";
    static final String COMPOUND = "net/minecraft/class_2487";
    static final String LOOKUP = "net/minecraft/class_7225$class_7874";

    static final String OLD_TYPE_INIT = "(Ljava/util/function/Supplier;Ljava/util/function/Function;L" + FIX_TYPES + ";)V";
    static final String TYPE_INIT = "(Ljava/util/function/Supplier;Ljava/util/function/BiFunction;L" + FIX_TYPES + ";)V";
    static final String TYPE_FACTORY = "(Ljava/util/function/Supplier;Ljava/util/function/Function;L" + FIX_TYPES + ";)L"
            + TYPE + ";";
    static final String SAVE = "method_75";
    static final String OLD_SAVE = "(L" + COMPOUND + ";)L" + COMPOUND + ";";
    static final String NEW_SAVE = "(L" + COMPOUND + ";L" + LOOKUP + ";)L" + COMPOUND + ";";

    private Pre1_20_5SavedDataBridge() {}

    /** Registers the bridge where the host has 1.20.5's saved data shapes and not the old type constructor. */
    public static void register(RetromodTransformer transformer) {
        // 1.20.5 made the type's loader a BiFunction of the tag and a registry lookup, and writeNbt took the lookup too.
        ClassNode type = ClassResourceInspector.read(TYPE);
        ClassNode data = ClassResourceInspector.read(SAVED_DATA);
        if (type == null || data == null || !declares(type, "<init>", TYPE_INIT) || declares(type, "<init>", OLD_TYPE_INIT)
                || !declares(data, SAVE, NEW_SAVE)) {
            LOGGER.debug("The host keeps the pre-1.20.5 world saved data shapes");
            return;
        }
        registerRedirects(transformer);
        LOGGER.debug("Added support for pre-1.20.5 world saved data types and saves");
    }

    /** Unconditional registration for offline transforms and transform-shape tests. */
    public static void registerRedirects(RetromodTransformer transformer) {
        transformer.registerSyntheticClass(FACTORY, generateFactory());
        transformer.registerSyntheticClass(LOADER, generateLoader());
        transformer.registerConstructorRedirect(TYPE, OLD_TYPE_INIT, FACTORY, "type", TYPE_FACTORY);
        transformer.enablePostProcess(FLAG);
    }

    /** Gives saved data with only the old {@code writeNbt(NbtCompound)} the override the host calls, which runs the old one. */
    public static byte[] apply(byte[] classBytes) {
        if (classBytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        if ((node.access & ACC_INTERFACE) != 0 || !declares(node, SAVE, OLD_SAVE) || declares(node, SAVE, NEW_SAVE)
                || !RetromodTransformer.currentJarClassInheritsFrom(node.name, SAVED_DATA)) {
            return classBytes;
        }
        // Without this override the first save throws AbstractMethodError.
        MethodNode bridge = new MethodNode(ACC_PUBLIC, SAVE, NEW_SAVE, null, null);
        bridge.instructions.add(new VarInsnNode(ALOAD, 0));
        bridge.instructions.add(new VarInsnNode(ALOAD, 1));
        bridge.instructions.add(new MethodInsnNode(INVOKEVIRTUAL, node.name, SAVE, OLD_SAVE, false));
        bridge.instructions.add(new InsnNode(ARETURN));
        bridge.maxStack = 2;
        bridge.maxLocals = 3;
        node.methods.add(bridge);
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static boolean declares(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    /** {@code static Type type(Supplier constructor, Function loader, DataFixTypes fixType)}. */
    static byte[] generateFactory() {
        return LegacySavedDataFactoryShim.generateTagOnlyTypeFactory(FACTORY, LOADER, TYPE, FIX_TYPES);
    }

    /** A {@code BiFunction} of the tag and the lookup that applies the old one-argument loader to the tag. */
    static byte[] generateLoader() {
        return LegacySavedDataFactoryShim.generateTagOnlyLoader(LOADER);
    }
}
