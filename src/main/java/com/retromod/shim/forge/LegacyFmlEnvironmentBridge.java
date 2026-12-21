/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** Answers Forge's {@code FMLEnvironment} fields and {@code VersionInfo} members on NeoForge, which renamed or never had some. */
public final class LegacyFmlEnvironmentBridge {

    // The Forge to NeoForge class redirect names NeoForge's class before these apply.
    static final String NEO = "net/neoforged/fml/loading/FMLEnvironment";
    static final String FORGE = "net/minecraftforge/fml/loading/FMLEnvironment";
    static final String LOADER = "net/neoforged/fml/loading/FMLLoader";
    static final String HELPER = "com/retromod/generated/LegacyFmlEnvironment";
    static final String VERSION_INFO = "net/neoforged/fml/loading/VersionInfo";
    static final String VERSION_HELPER = "com/retromod/generated/LegacyForgeVersionInfo";
    static final String DIST = "Lnet/neoforged/api/distmarker/Dist;";
    static final String STRING = "Ljava/lang/String;";
    /** The NeoForge release whose FMLEnvironment has only {@code getDist()} and {@code isProduction()}. */
    static final String GETTERS_FROM = "1.21.9";
    // Forge's version record members and NeoForge's names for the same values, the same in FML 4.0, 10.0, 11.0, 12.0 and 13.0.
    private static final String[][] VERSION_RENAMES = {
        {"forgeVersion", "neoForgeVersion"},
        {"mcpVersion", "neoFormVersion"},
        {"mcAndMCPVersion", "mcAndNeoFormVersion"},
    };

    private LegacyFmlEnvironmentBridge() {}

    static void register(RetromodTransformer transformer) {
        register(transformer, ClassResourceInspector.read(NEO));
        registerVersionInfo(transformer, ClassResourceInspector.read(VERSION_INFO));
        // NeoForge 1.21.9 made FMLLoader an instance. A Forge mod's FMLLoader becomes NeoForge's through
        // the rename table, and a multi-loader jar also names NeoForge's directly, so both need its statics.
        if (loaderIsInstance(ClassResourceInspector.read(LOADER))) {
            com.retromod.shim.neoforge.NeoForge_1_21_8_to_1_21_9.registerLoaderStatics(transformer);
        }
    }

    /** For a Forge mod of any version on NeoForge, from the API shim every such mod takes offline and in game. */
    public static void registerForForgeMods(RetromodTransformer transformer) {
        // The 1.20 to NeoForge shim moves the class only for mods it chains, so a 1.21.1 mod kept Forge's name offline.
        transformer.registerClassRedirect(FORGE, NEO);
        register(transformer);
    }

    /** {@code host} is NeoForge's FMLLoader, or null when it cannot be read, as offline. */
    static boolean loaderIsInstance(ClassNode host) {
        if (host == null) {
            return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, GETTERS_FROM) >= 0;
        }
        return host.methods.stream().anyMatch(method -> method.name.equals("getCurrent")
                && (method.access & Opcodes.ACC_STATIC) != 0);
    }

    /** {@code host} is NeoForge's FMLEnvironment, or null when it cannot be read, as offline. */
    static void register(RetromodTransformer transformer, ClassNode host) {
        // NeoForge 1.21.9 replaced the dist and production fields with static getters. The NeoForge
        // chain registers the same for NeoForge mods; a Forge mod's offline chain does not include it.
        if (onlyGetter(host, "dist", "getDist", "()" + DIST)) {
            transformer.registerFieldRedirect(NEO, "dist", DIST, NEO, "getDist", "()" + DIST);
        }
        if (onlyGetter(host, "production", "isProduction", "()Z")) {
            transformer.registerFieldRedirect(NEO, "production", "Z", NEO, "isProduction", "()Z");
        }
        // Forge's naming told a mod which member names the game ran. NeoForge runs Mojang's names,
        // which Forge called mcp, and has no such field.
        if (host == null || !hasField(host, "naming")) {
            transformer.registerSyntheticClass(HELPER, generateHelper());
            transformer.registerFieldRedirect(NEO, "naming", STRING, HELPER, "naming", "()" + STRING);
        }
    }

    /** {@code host} is NeoForge's VersionInfo, or null when it cannot be read, as offline. */
    static void registerVersionInfo(RetromodTransformer transformer, ClassNode host) {
        // The Forge to NeoForge class redirect names NeoForge's record first; a host that lacks a member keeps the call.
        for (String[] rename : VERSION_RENAMES) {
            if (host == null || hasMethod(host, rename[1])) {
                transformer.registerMethodRedirect(VERSION_INFO, rename[0], "()" + STRING, VERSION_INFO, rename[1], "()" + STRING);
            }
        }
        // NeoForge has no group or combined Forge version, so a helper answers them from the record's own values.
        if (host != null && !(hasMethod(host, "mcVersion") && hasMethod(host, "neoForgeVersion"))) return;
        transformer.registerSyntheticClass(VERSION_HELPER, generateVersionHelper());
        for (String member : new String[] {"forgeGroup", "mcAndForgeVersion"}) {
            transformer.registerMethodRedirect(VERSION_INFO, member, "()" + STRING, VERSION_HELPER, member,
                    "(L" + VERSION_INFO + ";)" + STRING, true);
        }
    }

    private static boolean hasMethod(ClassNode host, String name) {
        for (MethodNode method : host.methods) {
            if (method.name.equals(name) && method.desc.equals("()" + STRING)) return true;
        }
        return false;
    }

    private static boolean onlyGetter(ClassNode host, String field, String getter, String getterDesc) {
        if (host == null) {
            return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, GETTERS_FROM) >= 0;
        }
        if (hasField(host, field)) return false;
        for (MethodNode method : host.methods) {
            if (method.name.equals(getter) && method.desc.equals(getterDesc)
                    && (method.access & Opcodes.ACC_STATIC) != 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasField(ClassNode host, String name) {
        for (FieldNode field : host.fields) {
            if (field.name.equals(name)) return true;
        }
        return false;
    }

    /** {@code forgeGroup(info)}, NeoForge's Maven group, and {@code mcAndForgeVersion(info)}, as Forge joined them. */
    static byte[] generateVersionHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, VERSION_HELPER, null,
                "java/lang/Object", null);
        String fromInfo = "(L" + VERSION_INFO + ";)" + STRING;
        MethodVisitor group = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "forgeGroup", fromInfo, null, null);
        group.visitCode();
        group.visitLdcInsn("net.neoforged");
        group.visitInsn(Opcodes.ARETURN);
        group.visitMaxs(0, 0);
        group.visitEnd();

        // Forge's mcAndForgeVersion() is the game version, a dash, then the loader version.
        MethodVisitor joined = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "mcAndForgeVersion", fromInfo, null, null);
        joined.visitCode();
        joined.visitVarInsn(Opcodes.ALOAD, 0);
        joined.visitMethodInsn(Opcodes.INVOKEVIRTUAL, VERSION_INFO, "mcVersion", "()" + STRING, false);
        joined.visitLdcInsn("-");
        joined.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(" + STRING + ")" + STRING, false);
        joined.visitVarInsn(Opcodes.ALOAD, 0);
        joined.visitMethodInsn(Opcodes.INVOKEVIRTUAL, VERSION_INFO, "neoForgeVersion", "()" + STRING, false);
        joined.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(" + STRING + ")" + STRING, false);
        joined.visitInsn(Opcodes.ARETURN);
        joined.visitMaxs(0, 0);
        joined.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code naming()}, which answers {@code "mcp"}. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, HELPER, null,
                "java/lang/Object", null);
        MethodVisitor naming = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "naming", "()" + STRING,
                null, null);
        naming.visitCode();
        naming.visitLdcInsn("mcp");
        naming.visitInsn(Opcodes.ARETURN);
        naming.visitMaxs(0, 0);
        naming.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
