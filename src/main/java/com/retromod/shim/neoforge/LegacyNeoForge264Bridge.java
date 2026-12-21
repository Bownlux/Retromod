/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** NeoForge 26.4's registry and loader changes, for mods built for 26.3. */
public final class LegacyNeoForge264Bridge {

    static final String DEFERRED_HOLDER = "net/neoforged/neoforge/registries/DeferredHolder";
    static final String DEFERRED_REGISTER = "net/neoforged/neoforge/registries/DeferredRegister";
    static final String HELPER = "com/retromod/generated/LegacyDeferredRegistries264";
    static final String DEFERRED_SOUND_TYPE = RebuiltApiClasses.ROOT + "neoforge/common/util/LegacyDeferredSoundType";
    static final String MADE_REGISTRIES = RebuiltApiClasses.ROOT + "neoforge/registries/LegacyMadeRegistries";
    public static final String COMMAND_RESULTS = RebuiltApiClasses.ROOT + "neoforge/event/LegacyCommandEventResults";
    private static final String KEY = "net/minecraft/resources/ResourceKey";
    private static final String ID = "net/minecraft/resources/Identifier";
    private static final String L_KEY = "L" + KEY + ";";
    private static final String L_ID = "L" + ID + ";";
    private static final String L_HOLDER = "L" + DEFERRED_HOLDER + ";";
    private static final String L_REGISTER = "L" + DEFERRED_REGISTER + ";";

    private LegacyNeoForge264Bridge() {}

    public static void register(RetromodTransformer t) {
        // A holder takes its registry's key as well as its own; an old call derives the first from the second.
        t.registerSuperConstructorAdapter(DEFERRED_HOLDER, "(" + L_KEY + ")V", "(" + L_KEY + L_KEY + ")V", mv -> {
            mv.visitInsn(DUP);
            mv.visitMethodInsn(INVOKEVIRTUAL, KEY, "registryKey", "()" + L_KEY, false);
            mv.visitInsn(SWAP);
        });
        t.registerSyntheticClass(HELPER, generateHelper());
        t.registerMethodRedirect(DEFERRED_HOLDER, "create", "(" + L_KEY + ")" + L_HOLDER,
                HELPER, "create", "(" + L_KEY + ")" + L_HOLDER);
        t.registerMethodRedirect(DEFERRED_HOLDER, "create", "(" + L_ID + L_ID + ")" + L_HOLDER,
                HELPER, "create", "(" + L_ID + L_ID + ")" + L_HOLDER);
        t.registerMethodRedirect(DEFERRED_REGISTER, "create", "(" + L_ID + "Ljava/lang/String;)" + L_REGISTER,
                HELPER, "register", "(" + L_ID + "Ljava/lang/String;)" + L_REGISTER);
        // The holder is a Holder.Reference now, whose key() answers what getKey() did.
        t.registerMethodRedirect(DEFERRED_HOLDER, "getKey", "()" + L_KEY, DEFERRED_HOLDER, "key", "()" + L_KEY);
        // The version checker moved from FML into NeoForge with the same nested types.
        for (String suffix : new String[] {"", "$CheckResult", "$Status"}) {
            t.registerClassRedirect("net/neoforged/fml/VersionChecker" + suffix,
                    "net/neoforged/neoforge/common/VersionChecker" + suffix);
        }
        registerGameData(t);
        // A register's own registry is built by the rebuilt makeRegistry and added when NeoForge collects new ones.
        RebuiltApiClasses.registerTree(t, MADE_REGISTRIES);
        t.registerMethodRedirect(DEFERRED_REGISTER, "makeRegistry", "(Ljava/util/function/Consumer;)Lnet/minecraft/core/Registry;",
                MADE_REGISTRIES, "makeRegistry", "(" + L_REGISTER + "Ljava/util/function/Consumer;)Lnet/minecraft/core/Registry;", true);
        // getRegistry() went with it; the rebuilt supplier finds the made registry, else the root registry's entry.
        t.registerMethodRedirect(DEFERRED_REGISTER, "getRegistry", "()Ljava/util/function/Supplier;",
                MADE_REGISTRIES, "getRegistry", "(" + L_REGISTER + ")Ljava/util/function/Supplier;", true);
        // 26.4 removed the deferred sound type with SoundType; it is rebuilt on Retromod's SoundType.
        RebuiltApiClasses.registerTree(t, DEFERRED_SOUND_TYPE);
        t.registerClassRedirect("net/neoforged/neoforge/common/util/DeferredSoundType", DEFERRED_SOUND_TYPE);
        t.registerClassRedirect("net/minecraftforge/common/util/ForgeSoundType", DEFERRED_SOUND_TYPE);
        registerCommandResults(t);
        // A resource handler slot names its screen section on 26.4, as a vanilla slot does; an old one is a container slot.
        String section = "net/minecraft/world/inventory/Slot$Section";
        String handlerSlot = "Lnet/neoforged/neoforge/transfer/ResourceHandler;Lnet/neoforged/neoforge/transfer/IndexModifier;III";
        t.registerSuperConstructorRedirect("net/neoforged/neoforge/transfer/item/ResourceHandlerSlot", "(" + handlerSlot + ")V",
                "(" + handlerSlot + "L" + section + ";)V", section, "CONTAINER", "L" + section + ";");
    }

    // The command event carries 26.4's parse result, so old listeners read and replace old results through a view of it.
    private static void registerCommandResults(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, COMMAND_RESULTS);
        String results = "Lcom/mojang/brigadier/ParseResults;";
        for (String event : new String[] {"net/neoforged/neoforge/event/CommandEvent", "net/minecraftforge/event/CommandEvent"}) {
            String neoEvent = "Lnet/neoforged/neoforge/event/CommandEvent;";
            t.registerMethodRedirect(event, "getParseResults", "()" + results, COMMAND_RESULTS, "getParseResults",
                    "(" + neoEvent + ")" + results, true);
            t.registerMethodRedirect(event, "setParseResults", "(" + results + ")V", COMMAND_RESULTS, "setParseResults",
                    "(" + neoEvent + results + ")V", true);
        }
    }

    // GameData's static lookups moved to RegistryManager with the same shapes, and its vanilla snapshot was renamed.
    private static void registerGameData(RetromodTransformer t) {
        String gameData = "net/neoforged/neoforge/registries/GameData";
        String manager = "net/neoforged/neoforge/registries/RegistryManager";
        String[][] lookups = {
            {"getBlockItemMap", "()Ljava/util/Map;"},
            {"getBlockStateIDMap", "()Lnet/minecraft/core/IdMapper;"},
            {"getBlockStatePointOfInterestTypeMap", "()Ljava/util/Map;"},
            {"getFlowerPotBlockTable", "()Lcom/google/common/collect/Table;"},
        };
        for (String[] lookup : lookups) t.registerMethodRedirect(gameData, lookup[0], lookup[1], manager, lookup[0], lookup[1]);
        t.registerMethodRedirect(gameData, "vanillaSnapshot", "()V", manager, "takeVanillaSnapshot", "()V");
    }

    /** The removed single-key and by-name factories, rebuilt on the two-key ones. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);

        // create(key): DeferredHolder.create(key.registryKey(), key)
        MethodVisitor byKey = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "create", "(" + L_KEY + ")" + L_HOLDER, null, null);
        byKey.visitCode();
        byKey.visitVarInsn(ALOAD, 0);
        byKey.visitMethodInsn(INVOKEVIRTUAL, KEY, "registryKey", "()" + L_KEY, false);
        byKey.visitVarInsn(ALOAD, 0);
        byKey.visitMethodInsn(INVOKESTATIC, DEFERRED_HOLDER, "create", "(" + L_KEY + L_KEY + ")" + L_HOLDER, false);
        byKey.visitInsn(ARETURN);
        byKey.visitMaxs(0, 0);
        byKey.visitEnd();

        // create(registryName, valueName): the registry key, then the value's key inside it.
        MethodVisitor byName = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "create", "(" + L_ID + L_ID + ")" + L_HOLDER, null, null);
        byName.visitCode();
        byName.visitVarInsn(ALOAD, 0);
        byName.visitMethodInsn(INVOKESTATIC, KEY, "createRegistryKey", "(" + L_ID + ")" + L_KEY, false);
        byName.visitVarInsn(ASTORE, 2);
        byName.visitVarInsn(ALOAD, 2);
        byName.visitVarInsn(ALOAD, 2);
        byName.visitVarInsn(ALOAD, 1);
        byName.visitMethodInsn(INVOKESTATIC, KEY, "create", "(" + L_KEY + L_ID + ")" + L_KEY, false);
        byName.visitMethodInsn(INVOKESTATIC, DEFERRED_HOLDER, "create", "(" + L_KEY + L_KEY + ")" + L_HOLDER, false);
        byName.visitInsn(ARETURN);
        byName.visitMaxs(0, 0);
        byName.visitEnd();

        // register(registryName, namespace): DeferredRegister.create(the registry's key, namespace)
        MethodVisitor register = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "register",
                "(" + L_ID + "Ljava/lang/String;)" + L_REGISTER, null, null);
        register.visitCode();
        register.visitVarInsn(ALOAD, 0);
        register.visitMethodInsn(INVOKESTATIC, KEY, "createRegistryKey", "(" + L_ID + ")" + L_KEY, false);
        register.visitVarInsn(ALOAD, 1);
        register.visitMethodInsn(INVOKESTATIC, DEFERRED_REGISTER, "create", "(" + L_KEY + "Ljava/lang/String;)" + L_REGISTER, false);
        register.visitInsn(ARETURN);
        register.visitMaxs(0, 0);
        register.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
