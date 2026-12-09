/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.forge.RegistryIdBridgeSynthetic;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;

import static org.objectweb.asm.Opcodes.*;

/** Builds a smithing template from its 1.21.1 constructor, which 1.21.2 replaced with one that takes item properties. */
public final class LegacySmithingTemplateBridge {

    static final String TEMPLATE = "net/minecraft/world/item/SmithingTemplateItem";
    static final String FACTORY = "com/retromod/generated/LegacySmithingTemplates";
    private static final String COMPONENT = "Lnet/minecraft/network/chat/Component;";
    private static final String LIST = "Ljava/util/List;";
    private static final String PROPS = "net/minecraft/world/item/Item$Properties";
    private static final String FLAGS = "[Lnet/minecraft/world/flag/FeatureFlag;";
    static final String OLD_DESC = "(" + COMPONENT.repeat(5) + LIST + LIST + FLAGS + ")V";
    static final String NEW_DESC = "(" + COMPONENT.repeat(4) + LIST + LIST + "L" + PROPS + ";)V";
    private static final String KEY = "net/minecraft/resources/ResourceKey";

    private LegacySmithingTemplateBridge() {}

    /** Registers where the host has only the properties constructor; offline, from 1.21.2. */
    public static void register(RetromodTransformer t) {
        if (!hostTakesProperties(ClassResourceInspector.read(TEMPLATE), RetromodVersion.TARGET_MC_VERSION)) return;
        if (t.getSyntheticClasses().containsKey(FACTORY)) return;
        String id = ClassResourceInspector.read("net/minecraft/resources/Identifier") != null
                || RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.21.11") >= 0
                ? "net/minecraft/resources/Identifier" : "net/minecraft/resources/ResourceLocation";
        t.registerSyntheticClass(FACTORY, generate(id));
        t.registerConstructorRedirect(TEMPLATE, OLD_DESC, FACTORY, "template", OLD_DESC.replace(")V", ")L" + TEMPLATE + ";"));
    }

    static boolean hostTakesProperties(ClassNode template, String hostVersion) {
        if (template == null) return RetromodVersion.compareMcVersions(hostVersion, "1.21.2") >= 0;
        boolean hasNew = template.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(NEW_DESC));
        boolean hasOld = template.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(OLD_DESC));
        return hasNew && !hasOld;
    }

    /** The factory; {@code idClass} is the host's resource location class. */
    static byte[] generate(String idClass) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                // Minecraft is not on Retromod's classpath when this class is generated.
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, FACTORY, null, "java/lang/Object", null);

        // static SmithingTemplateItem template(appliesTo, ingredients, upgrade, base, additions, baseIcons, additionIcons, flags):
        // the upgrade description went, since the item's own name titles it now, and the flags move into the properties.
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "template", OLD_DESC.replace(")V", ")L" + TEMPLATE + ";"), null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, TEMPLATE);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 3);
        mv.visitVarInsn(ALOAD, 4);
        mv.visitVarInsn(ALOAD, 5);
        mv.visitVarInsn(ALOAD, 6);
        mv.visitMethodInsn(INVOKESTATIC, FACTORY, "properties", "()L" + PROPS + ";", false);
        mv.visitVarInsn(ALOAD, 7);
        mv.visitMethodInsn(INVOKEVIRTUAL, PROPS, "requiredFeatures", "(" + FLAGS + ")L" + PROPS + ";", false);
        mv.visitMethodInsn(INVOKESPECIAL, TEMPLATE, "<init>", NEW_DESC, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        // static Item.Properties properties(): new properties with the id of the entry being registered, when Retromod's
        // registration bridge has one: the NeoForge and Forge slot first, then Fabric's, both shared through system properties.
        MethodVisitor props = cw.visitMethod(ACC_PRIVATE | ACC_STATIC, "properties", "()L" + PROPS + ";", null, null);
        props.visitCode();
        props.visitTypeInsn(NEW, PROPS);
        props.visitInsn(DUP);
        props.visitMethodInsn(INVOKESPECIAL, PROPS, "<init>", "()V", false);
        props.visitVarInsn(ASTORE, 0);
        props.visitLdcInsn(RegistryIdBridgeSynthetic.SHARED_CURRENT_KEY);
        props.visitMethodInsn(INVOKESTATIC, FACTORY, "currentId", "(Ljava/lang/String;)Ljava/lang/Object;", false);
        props.visitVarInsn(ASTORE, 1);
        Label found = new Label();
        props.visitVarInsn(ALOAD, 1);
        props.visitJumpInsn(IFNONNULL, found);
        props.visitLdcInsn(com.retromod.shim.fabric.FabricRegistryIdSynthetic.SHARED_ID_PROPERTY_PREFIX + "slot");
        props.visitMethodInsn(INVOKESTATIC, FACTORY, "currentId", "(Ljava/lang/String;)Ljava/lang/Object;", false);
        props.visitVarInsn(ASTORE, 1);
        props.visitLabel(found);
        Label plain = new Label();
        props.visitVarInsn(ALOAD, 1);
        props.visitJumpInsn(IFNULL, plain);
        // A bare id names an item; a full key is used as it is.
        Label keyed = new Label();
        props.visitVarInsn(ALOAD, 1);
        props.visitTypeInsn(INSTANCEOF, idClass);
        props.visitJumpInsn(IFEQ, keyed);
        props.visitFieldInsn(GETSTATIC, "net/minecraft/core/registries/Registries", "ITEM", "L" + KEY + ";");
        props.visitVarInsn(ALOAD, 1);
        props.visitTypeInsn(CHECKCAST, idClass);
        props.visitMethodInsn(INVOKESTATIC, KEY, "create", "(L" + KEY + ";L" + idClass + ";)L" + KEY + ";", false);
        props.visitVarInsn(ASTORE, 1);
        props.visitLabel(keyed);
        props.visitVarInsn(ALOAD, 0);
        props.visitVarInsn(ALOAD, 1);
        props.visitTypeInsn(CHECKCAST, KEY);
        props.visitMethodInsn(INVOKEVIRTUAL, PROPS, "setId", "(L" + KEY + ";)L" + PROPS + ";", false);
        props.visitInsn(ARETURN);
        props.visitLabel(plain);
        props.visitVarInsn(ALOAD, 0);
        props.visitInsn(ARETURN);
        props.visitMaxs(0, 0);
        props.visitEnd();

        // static Object currentId(String key): the value in the shared per-thread slot under that key, or null.
        MethodVisitor current = cw.visitMethod(ACC_PRIVATE | ACC_STATIC, "currentId", "(Ljava/lang/String;)Ljava/lang/Object;", null, null);
        current.visitCode();
        current.visitMethodInsn(INVOKESTATIC, "java/lang/System", "getProperties", "()Ljava/util/Properties;", false);
        current.visitVarInsn(ALOAD, 0);
        current.visitMethodInsn(INVOKEVIRTUAL, "java/util/Properties", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        current.visitVarInsn(ASTORE, 1);
        Label slot = new Label();
        current.visitVarInsn(ALOAD, 1);
        current.visitTypeInsn(INSTANCEOF, "java/lang/ThreadLocal");
        current.visitJumpInsn(IFNE, slot);
        current.visitInsn(ACONST_NULL);
        current.visitInsn(ARETURN);
        current.visitLabel(slot);
        current.visitVarInsn(ALOAD, 1);
        current.visitTypeInsn(CHECKCAST, "java/lang/ThreadLocal");
        current.visitMethodInsn(INVOKEVIRTUAL, "java/lang/ThreadLocal", "get", "()Ljava/lang/Object;", false);
        current.visitInsn(ARETURN);
        current.visitMaxs(0, 0);
        current.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
