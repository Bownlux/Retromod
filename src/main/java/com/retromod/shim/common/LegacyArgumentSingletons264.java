/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Answers {@code new X()} with the one instance 26.4 keeps for each command argument type it made a singleton. */
final class LegacyArgumentSingletons264 {

    static final String HELPER = "com/retromod/generated/LegacyArgumentSingletons264";
    static final String ARGS = "net/minecraft/commands/arguments/";

    // Read from the 26.3, 26.4 and 26.4.1 client jars: in 26.3 each had a public no-argument constructor that only called
    // Object's and no instance field; in 26.4 that constructor is private and a public static final INSTANCE holds the
    // one object. Such an object has no state, so the shared one answers every old call; only its identity is shared.
    static final String[] SINGLETONS = {
        "AngleArgument", "DimensionArgument", "EntityAnchorArgument", "GameModeArgument", "GameProfileArgument",
        "IdentifierArgument", "MessageArgument", "NbtPathArgument", "ObjectiveArgument", "OperationArgument",
        "RangeArgument$Floats", "RangeArgument$Ints", "SlotArgument", "SlotsArgument", "SwingAnimationArgument",
        "TeamArgument", "UuidArgument", "coordinates/BlockPosArgument", "coordinates/ColumnPosArgument",
        "coordinates/RotationArgument", "coordinates/SwizzleArgument", "item/FunctionArgument",
    };

    private LegacyArgumentSingletons264() {}

    static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        // The object stays the argument class, so LegacyRetypedValues264 wraps it where the mod hands it on as a brigadier type.
        for (String name : SINGLETONS) {
            String owner = ARGS + name;
            t.registerConstructorRedirect(owner, "()V", HELPER, factoryName(name), "()L" + owner + ";");
        }
    }

    /** The helper method that answers {@code new <name>()}, such as {@code dimensionArgument} or {@code rangeArgumentInts}. */
    static String factoryName(String name) {
        String simple = name.substring(name.lastIndexOf('/') + 1).replace("$", "");
        return Character.toLowerCase(simple.charAt(0)) + simple.substring(1);
    }

    /** One static method per argument type, each reading the type's INSTANCE. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (String name : SINGLETONS) {
            String owner = ARGS + name;
            MethodVisitor instance = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, factoryName(name), "()L" + owner + ";",
                    null, null);
            instance.visitCode();
            instance.visitFieldInsn(Opcodes.GETSTATIC, owner, "INSTANCE", "L" + owner + ";");
            instance.visitInsn(Opcodes.ARETURN);
            instance.visitMaxs(0, 0);
            instance.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
