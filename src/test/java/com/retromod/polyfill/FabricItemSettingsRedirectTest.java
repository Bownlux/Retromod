/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.polyfill;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.fabric.FabricApiPolyfill;
import com.retromod.shim.common.LegacyItemCategoryBridge;
import com.retromod.shim.fabric.Fabric_1_19_2_to_1_19_3;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.objectweb.asm.Opcodes.*;

/** FabricItemSettings becomes the host's own item settings, named as the host names it (#443). */
class FabricItemSettingsRedirectTest {

    private static final String SETTINGS = "net/fabricmc/fabric/api/item/v1/FabricItemSettings";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(false);
        McReflect.setForceNeoForge(false);
        transformer.clearRedirectsForTesting();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"fabric, true", "forge, false", "neoforge, false"})
    @DisplayName("on 1.20.1 FabricItemSettings' group takes the tab bridge on Fabric only, since no Forge mod names it")
    void groupRedirectStaysOnFabric(String loader, boolean redirected) {
        RetromodVersion.TARGET_MC_VERSION = "1.20.1";
        transformer.clearRedirectsForTesting();
        McReflect.setForceForge(loader.equals("forge"));
        McReflect.setForceNeoForge(loader.equals("neoforge"));
        // Each loader's own shim registers the tab bridge first: intermediary names on Fabric, Mojang's on the others.
        if (loader.equals("fabric")) {
            new Fabric_1_19_2_to_1_19_3().registerRedirects(transformer);
        } else {
            LegacyItemCategoryBridge.register(transformer, true);
        }
        new FabricApiPolyfill().registerPolyfills(transformer);
        boolean group = transformer.getMethodRedirects().keySet().stream()
                .anyMatch(key -> key.owner().equals(SETTINGS) && key.name().equals("group"));
        assertEquals(redirected, group);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"1.21.1, net/minecraft/class_1792$class_1793", "26.3, net/minecraft/world/item/Item$Properties", "1.20.4, ''",
            // Fabric API for 1.20.5 already dropped FabricItemSettings.
            "1.20.5, net/minecraft/class_1792$class_1793"})
    @DisplayName("offline, the target decides: intermediary before 26.1, Mojang from it, and none while Fabric API ships it")
    void redirectFollowsTheHost(String target, String expected) {
        RetromodVersion.TARGET_MC_VERSION = target;
        transformer.clearRedirectsForTesting();
        new FabricApiPolyfill().registerPolyfills(transformer);
        String redirect = transformer.getClassRedirects().get(SETTINGS);
        if (expected.isEmpty()) {
            assertNull(redirect, "Fabric API for 1.20.4 still ships FabricItemSettings");
        } else {
            assertEquals(expected, redirect, "an item built with new FabricItemSettings() takes the host's settings");
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"1.21.1, net/minecraft/class_1792$class_1793, method_7889", "26.3, net/minecraft/world/item/Item$Properties, stacksTo"})
    @DisplayName("a chained maxCount(int) call reaches the host's own stack size builder")
    void builderCallsReachTheHostMethods(String target, String settings, String hostName) {
        RetromodVersion.TARGET_MC_VERSION = target;
        transformer.clearRedirectsForTesting();
        new FabricApiPolyfill().registerPolyfills(transformer);
        // NaturesCompass builds its item with new FabricItemSettings().maxCount(1).
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC, "mod/Items", null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC,
                "settings", "()Ljava/lang/Object;", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, SETTINGS);
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESPECIAL, SETTINGS, "<init>", "()V", false);
        mv.visitInsn(ICONST_1);
        mv.visitMethodInsn(INVOKEVIRTUAL, SETTINGS, "maxCount", "(I)L" + SETTINGS + ";", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        ClassNode out = new ClassNode();
        new ClassReader(transformer.transformClass(cw.toByteArray(), "mod/Items")).accept(out, 0);
        List<String> calls = new ArrayList<>();
        for (AbstractInsnNode insn : out.methods.stream().filter(m -> m.name.equals("settings")).findFirst().orElseThrow().instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name + call.desc);
        }
        assertTrue(calls.contains(settings + "." + hostName + "(I)L" + settings + ";"), calls.toString());
    }
}
