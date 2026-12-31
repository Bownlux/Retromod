/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** On 26.4's key exchange, no login hook of e4mc or Krypton finds a point to change, so vanilla encryption and key checks stay in force. */
class LoginEncryptionHooks264Test {

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path CLIENT_2612 = WORK.resolve("poc-changedb/jars/client-26.1.2.jar");
    private static final Path CLIENT_2641 = WORK.resolve("poc-changedb/jars/client-26.4.1.jar");
    private static final Path E4MC = WORK.resolve("poc-changedb/corpus/dl/e4mc-fabric-6.1.2-modern.jar");
    private static final Path KRYPTON = WORK.resolve("poc-changedb/corpus/dl/krypton-0.3.0.jar");
    // The hooks that skip encryption, the challenge check or the secret key for e4mc's tunnel, and Krypton's cipher swap.
    private static final Map<Path, List<String>> LOGIN_MIXINS = Map.of(
            E4MC, List.of("link/e4mc/mixin/ServerLoginPacketListenerImplMixin", "link/e4mc/mixin/ClientHandshakePacketListenerImplMixin",
                    "link/e4mc/mixin/ServerboundKeyPacketMixin"),
            KRYPTON, List.of("me/steinborn/krypton/mixin/shared/network/pipeline/encryption/ServerLoginPacketListenerImplMixin"));
    private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
    private static final String KRYPTON_LOGIN = "me/steinborn/krypton/mixin/shared/network/pipeline/encryption/ServerLoginPacketListenerImplMixin";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final ClassLoader savedHost = ClassResourceInspector.offlineHost();

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(savedHost);
    }

    @Test
    @DisplayName("After every host repair, each login hook of e4mc and Krypton matches no call, field or method of the 26.4.1 login code")
    void loginHooksStayOffTheNewKeyExchange() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_2641) && Files.isRegularFile(E4MC) && Files.isRegularFile(KRYPTON),
                "no 26.4.1 client, e4mc or Krypton jar under " + WORK);
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(CLIENT_2641);
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer);
        int hooks = 0;
        try (URLClassLoader hostJars = new URLClassLoader(new java.net.URL[] {CLIENT_2641.toUri().toURL()}, null);
                ZipFile client = new ZipFile(CLIENT_2641.toFile())) {
            ClassResourceInspector.setOfflineHost(hostJars);
            for (Map.Entry<Path, List<String>> mod : LOGIN_MIXINS.entrySet()) {
                for (String name : mod.getValue()) {
                    ClassNode mixin = node(mixins.applyPostRemapRepairs(readEntry(mod.getKey(), name)));
                    ClassNode target = node(readEntry(client, target(mixin)));
                    for (MethodNode handler : mixin.methods) {
                        for (AnnotationNode injector : injectors(handler)) {
                            hooks++;
                            assertEquals(0, matches(target, injector), name + "." + handler.name + " finds a point on 26.4.1");
                        }
                    }
                }
            }
        }
        assertEquals(13, hooks, "every login hook of both mods was checked");
    }

    @Test
    @DisplayName("On 26.1.2, the login code the mods were built for, the same check finds Krypton's two cipher calls and its key install")
    void checkFindsThePointsOnTheOldLoginCode() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_2612) && Files.isRegularFile(KRYPTON), "no 26.1.2 client or Krypton jar under " + WORK);
        try (ZipFile client = new ZipFile(CLIENT_2612.toFile())) {
            ClassNode mixin = node(readEntry(KRYPTON, KRYPTON_LOGIN));
            ClassNode target = node(readEntry(client, target(mixin)));
            List<Integer> found = new ArrayList<>();
            for (MethodNode handler : mixin.methods) for (AnnotationNode injector : injectors(handler)) found.add(matches(target, injector));
            assertEquals(List.of(2, 1), found, "getCipher twice and setEncryptionKey once in handleKey");
        }
    }

    /** How many places in the host class the injector would change: selected methods for a head point, else matching instructions. */
    private static int matches(ClassNode target, AnnotationNode injector) {
        List<MethodNode> selected = new ArrayList<>();
        for (Object selector : (List<?>) value(injector, "method")) {
            for (MethodNode method : target.methods) if (selects((String) selector, method)) selected.add(method);
        }
        Object at = value(injector, "at");
        AnnotationNode point = (AnnotationNode) (at instanceof List<?> list ? list.get(0) : at);
        String kind = (String) value(point, "value");
        if (List.of("HEAD", "RETURN", "TAIL").contains(kind)) return selected.size();
        String wanted = (String) value(point, "target");
        int found = 0;
        for (MethodNode method : selected) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && names(wanted, call.owner, call.name, call.desc)) found++;
                if (insn instanceof FieldInsnNode field && names(wanted, field.owner, field.name, ":" + field.desc)) found++;
            }
        }
        return found;
    }

    /** Whether a selector such as {@code handleKey(...)V}, {@code <init>(...)V} or {@code *(...)[B} names the method. */
    private static boolean selects(String selector, MethodNode method) {
        int paren = selector.indexOf('(');
        String name = paren < 0 ? selector : selector.substring(0, paren);
        return (name.equals("*") || name.equals(method.name)) && (paren < 0 || selector.substring(paren).equals(method.desc));
    }

    /** Whether a point target such as {@code Lowner;name(desc)} or {@code *(desc)} names the member. */
    private static boolean names(String wanted, String owner, String name, String desc) {
        String member = wanted;
        if (wanted.startsWith("L") && wanted.indexOf(';') > 0) {
            if (!wanted.substring(1, wanted.indexOf(';')).equals(owner)) return false;
            member = wanted.substring(wanted.indexOf(';') + 1);
        }
        int split = member.indexOf(member.contains(":") ? ':' : '(');
        String wantedName = member.substring(0, split);
        return (wantedName.equals("*") || wantedName.equals(name)) && member.substring(split).equals(desc);
    }

    private static List<AnnotationNode> injectors(MethodNode handler) {
        List<AnnotationNode> found = new ArrayList<>();
        for (List<AnnotationNode> list : Arrays.asList(handler.visibleAnnotations, handler.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) {
                if (annotation.desc.startsWith(INJECTION) && value(annotation, "at") != null) found.add(annotation);
            }
        }
        return found;
    }

    private static String target(ClassNode mixin) {
        for (AnnotationNode annotation : mixin.invisibleAnnotations) {
            if (annotation.desc.equals("Lorg/spongepowered/asm/mixin/Mixin;")) {
                return ((Type) ((List<?>) value(annotation, "value")).get(0)).getInternalName();
            }
        }
        throw new AssertionError("no @Mixin on " + mixin.name);
    }

    private static byte[] readEntry(Path jar, String className) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            return readEntry(zip, className);
        }
    }

    private static byte[] readEntry(ZipFile zip, String className) throws IOException {
        ZipEntry entry = zip.getEntry(className + ".class");
        assertNotNull(entry, className);
        try (InputStream in = zip.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }
}
