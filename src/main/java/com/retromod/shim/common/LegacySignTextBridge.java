/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;

import static org.objectweb.asm.Opcodes.*;

/** Answers {@code SignBlockEntity.createDefaultSignText()}, which 26.3 removed, with the empty text it built. */
public final class LegacySignTextBridge {

    static final String SIGN = "net/minecraft/world/level/block/entity/SignBlockEntity";
    static final String TEXT = "net/minecraft/world/level/block/entity/SignText";
    static final String HELPER = "com/retromod/generated/LegacySignTexts";
    static final String OLD_DESC = "()L" + TEXT + ";";
    static final String HELPER_DESC = "(L" + SIGN + ";)L" + TEXT + ";";

    private LegacySignTextBridge() {}

    /** Registers where the host's sign block entity lacks the method; offline, from 26.3. */
    public static void register(RetromodTransformer t) {
        if (!hostLacksDefault(ClassResourceInspector.read(SIGN), RetromodVersion.TARGET_MC_VERSION)) return;
        t.registerSyntheticClass(HELPER, generate());
        // A sign subclass calls it on itself, so the call names the mod's class.
        t.registerInheritedMethodRedirect(SIGN, "createDefaultSignText", OLD_DESC, HELPER, "createDefaultSignText", HELPER_DESC);
    }

    static boolean hostLacksDefault(ClassNode sign, String hostVersion) {
        if (sign != null) {
            return sign.methods.stream().noneMatch(m -> m.name.equals("createDefaultSignText") && m.desc.equals(OLD_DESC));
        }
        return RetromodVersion.compareMcVersions(hostVersion, "26.3") >= 0;
    }

    /** {@code static SignText createDefaultSignText(SignBlockEntity sign) { return SignText.EMPTY; }}; the text is immutable. */
    static byte[] generate() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "createDefaultSignText", HELPER_DESC, null, null);
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, TEXT, "EMPTY", "L" + TEXT + ";");
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
