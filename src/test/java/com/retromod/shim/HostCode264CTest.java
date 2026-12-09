/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.api.fabric.LegacyLevelRenderBridge;
import com.retromod.shim.common.LegacyBakedQuadSynthetic;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Retromod's own client classes and old mods' client calls, written against 26.3, reach the members 26.4 put in place of the old ones. */
class HostCode264CTest {

    private static final String FAPI = "net/fabricmc/fabric/api/client/rendering/v1/";
    private static final String LEVEL_CONTEXT = FAPI + "level/LevelRenderContext";
    private static final String SUBMIT_CONTEXT = FAPI + "level/LevelSubmitContext";
    private static final String TERRAIN_CONTEXT = FAPI + "level/LevelTerrainRenderContext";
    private static final String RENDER_PASS_CONTEXT = FAPI + "level/LevelRenderPassRenderContext";
    private static final String LEVEL_EVENTS = FAPI + "level/LevelRenderEvents";
    private static final String WORLD_EVENTS = FAPI + "world/WorldRenderEvents";
    private static final String SYNTH = "com/retromod/generated/legacyevents/WorldRenderEvents";
    private static final String WORLD_SYNTH = "com/retromod/generated/legacyevents/world/WorldRenderEvents";
    private static final String QUAD_INSTANCE = "com/mojang/blaze3d/vertex/QuadInstance";
    private static final String LISTENER = "net/minecraft/client/multiplayer/ClientPacketListener";
    private static final String ROOT = RebuiltApiClasses.ROOT;
    private static final String DEBUG = "net/minecraft/client/gui/components/debug/";
    private static final String DEBUG_ENTRY = "L" + DEBUG + "DebugScreenEntry;";
    private static final String DISPLAYER = DEBUG + "DebugScreenDisplayer";
    private static final String ENTRY_LIST = DEBUG + "DebugScreenEntryList";
    private static final String STATUS = DEBUG + "DebugScreenEntryStatus";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(null);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void aQuadWithPerVertexBrightnessKeepsOneColorAndScalesEachVertexOn26_4() {
        String perVertex = "(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;"
                + "Lnet/minecraft/client/resources/model/geometry/BakedQuad;[FFFFF[II)V";
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        byte[] on264 = LegacyBakedQuadSynthetic.generate();
        MethodNode draw = method(read(on264), "putBulkData", perVertex);
        assertTrue(calls(draw, QUAD_INSTANCE, "setColor", "(I)V"), "26.4 holds one color for the quad");
        assertTrue(calls(draw, QUAD_INSTANCE, "setBrightness", "(IS)V"), "each vertex takes its brightness on 26.4");
        assertFalse(calls(draw, QUAD_INSTANCE, "setColor", "(II)V"), "26.4 has no per-vertex color");
        assertVerifies(on264);

        RetromodVersion.TARGET_MC_VERSION = "26.3";
        draw = method(read(LegacyBakedQuadSynthetic.generate()), "putBulkData", perVertex);
        assertTrue(calls(draw, QUAD_INSTANCE, "setColor", "(II)V"), "26.3 still colors each vertex");
        assertFalse(calls(draw, QUAD_INSTANCE, "setBrightness", null), "26.3 has no brightness setter");
    }

    @Test
    void oldWorldRenderCallbacksTakeFabricApi264sSplitContexts() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        ClassResourceInspector.setOfflineHost(hostWith(SUBMIT_CONTEXT));
        RetromodTransformer t = freshTransformer();
        LegacyLevelRenderBridge.register(t);

        assertEquals(SUBMIT_CONTEXT, t.getClassRedirects().get(LEVEL_CONTEXT),
                "old code reading the level render context reaches the submit context, which keeps the pose stack");
        ClassNode start = read(t.getSyntheticClasses().get(SYNTH + "$Start"));
        assertNotNull(method(start, "onStart", "(L" + SUBMIT_CONTEXT + ";)V"), "the old callback takes the submit context");
        MethodNode forward = method(start, "startMain", "(L" + RENDER_PASS_CONTEXT + ";)V");
        assertNotNull(forward, "the bridge implements 26.4's StartMain, which passes a render pass context");
        assertTrue(casts(forward, SUBMIT_CONTEXT), "Fabric API's one context object is cast to the old callback's type");

        // The kept 1.21.9 callbacks whose 26.4 argument changed get bridges of their own.
        assertEquals(WORLD_SYNTH + "$StartMain", t.getClassRedirects().get(WORLD_EVENTS + "$StartMain"));
        assertEquals(WORLD_SYNTH + "$EndMain", t.getClassRedirects().get(WORLD_EVENTS + "$EndMain"));
        ClassNode worldStart = read(t.getSyntheticClasses().get(WORLD_SYNTH + "$StartMain"));
        assertNotNull(method(worldStart, "startMain", "(L" + TERRAIN_CONTEXT + ";)V"), "the old terrain callback stays abstract");
        assertNotNull(method(worldStart, "startMain", "(L" + RENDER_PASS_CONTEXT + ";)V"), "26.4's StartMain forwards to it");

        for (Map.Entry<String, byte[]> generated : t.getSyntheticClasses().entrySet()) {
            if (!generated.getKey().contains("legacyevents")) continue;
            assertFalse(names(generated.getValue(), LEVEL_CONTEXT), generated.getKey() + " must not name a class Fabric API 26.4 lacks");
            assertVerifies(generated.getValue());
        }
    }

    @Test
    void oldWorldRenderCallbacksKeepTheLevelContextOn26_3() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        ClassResourceInspector.setOfflineHost(hostWith(LEVEL_CONTEXT));
        RetromodTransformer t = freshTransformer();
        LegacyLevelRenderBridge.register(t);

        assertNull(t.getClassRedirects().get(LEVEL_CONTEXT), "26.3 still has LevelRenderContext");
        ClassNode start = read(t.getSyntheticClasses().get(SYNTH + "$Start"));
        assertNotNull(method(start, "onStart", "(L" + LEVEL_CONTEXT + ";)V"));
        assertNotNull(method(start, "startMain", "(L" + TERRAIN_CONTEXT + ";)V"), "26.3's StartMain passes the terrain context");
        assertEquals(LEVEL_EVENTS + "$EndMain", t.getClassRedirects().get(WORLD_EVENTS + "$EndMain"),
                "a kept callback is still the host's own interface on 26.3");
    }

    @Test
    void theRebuiltClientCallsReachThe26_4Members() {
        RetromodTransformer t = freshTransformer();
        for (String rebuilt : new String[] {"minecraft/client/LegacySmallClientCalls", "minecraft/client/renderer/entity/LegacyHitBoxes",
                "minecraft/network/FriendlyByteBufMembers"}) {
            RebuiltApiClasses.registerTree(t, ROOT + rebuilt);
        }
        Mc26_3To26_4CoreMoves.register(t);
        Map<String, byte[]> host = t.getSyntheticClassesForHost();

        MethodNode send = method(read(host.get(ROOT + "minecraft/client/LegacySmallClientCalls")), "sendUnsignedCommand",
                "(L" + LISTENER + ";Ljava/lang/String;)Z");
        assertTrue(calls(send, ROOT + "minecraft/client/multiplayer/LegacyClientCommands", "getCommands", null),
                "26.4 keeps the dispatcher in the listener's suggestion box");
        assertTrue(calls(send, LISTENER, "getSuggestionsProvider", "()Lnet/minecraft/commands/suggestions/SuggestionContext;"));
        assertTrue(calls(send, "net/minecraft/network/chat/SignableCommand", "requiresSignature", null),
                "26.4 renamed the signature check");

        MethodNode hitBoxes = method(read(host.get(ROOT + "minecraft/client/renderer/entity/LegacyHitBoxes")), "setRenderHitBoxes", null);
        String debug = ROOT + "minecraft/client/gui/components/debug/LegacyDebugEntries";
        assertTrue(calls(hitBoxes, debug, "entityHitboxes", null), "the hitbox id comes from the stand-in, not 26.4's key field");
        assertTrue(calls(hitBoxes, debug, "toggleStatus", null), "the id is turned into 26.4's registry key");

        MethodNode publicKey = method(read(host.get(ROOT + "minecraft/network/FriendlyByteBufMembers")), "readPublicKey", null);
        assertTrue(calls(publicKey, "net/minecraft/util/crypto/SigningCryptoUtils", "byteToPublicKey", null));
    }

    @Test
    void anOldModsDebugScreenCallsReachThe26_4RegistryAndGroups() {
        RetromodTransformer t = freshTransformer();
        Mc26_3To26_4CoreMoves.register(t);
        ClassNode mod = read(t.transformClass(debugScreenMod(), "probe/DebugScreenMod"));

        String entries = ROOT + "minecraft/client/gui/components/debug/LegacyDebugEntries";
        String groups = ROOT + "minecraft/client/gui/components/debug/LegacyDebugGroups";
        String register = "(Lnet/minecraft/resources/Identifier;" + DEBUG_ENTRY + ")Lnet/minecraft/resources/Identifier;";
        assertTrue(calls(method(mod, "registerById", null), entries, "register", register),
                "DebugScreenEntries.register(Identifier, entry) is gone in 26.4, so the rebuilt one adds to the client registry");
        assertTrue(calls(method(mod, "registerByPath", null), entries, "register",
                "(Ljava/lang/String;" + DEBUG_ENTRY + ")Lnet/minecraft/resources/Identifier;"));
        assertTrue(calls(method(mod, "line", null), groups, "addLine", "(L" + DISPLAYER + ";Ljava/lang/String;)V"),
                "addLine(String) is gone in 26.4, so the line goes to a group");
        assertTrue(calls(method(mod, "status", null), entries, "setStatus",
                "(L" + ENTRY_LIST + ";Lnet/minecraft/resources/Identifier;L" + STATUS + ";)V"),
                "setStatus takes 26.4's registry key, so the old id is turned into one");
        assertTrue(t.getSyntheticClasses().containsKey(entries) && t.getSyntheticClasses().containsKey(groups),
                "the rebuilt classes must ship with the mod that calls them");
    }

    @Test
    void theRebuiltRegisterWritesThe26_4ClientRegistryAndALineGoesToTheMiscGroup() {
        RetromodTransformer t = freshTransformer();
        Mc26_3To26_4CoreMoves.register(t);
        String entries = ROOT + "minecraft/client/gui/components/debug/LegacyDebugEntries";
        ClassNode rebuilt = read(t.getSyntheticClasses().get(entries));

        MethodNode byId = method(rebuilt, "register", "(Lnet/minecraft/resources/Identifier;" + DEBUG_ENTRY
                + ")Lnet/minecraft/resources/Identifier;");
        assertTrue(reads(byId, "net/minecraft/client/core/registries/BuiltInClientRegistries", "DEBUG_SCREEN_ENTRY"),
                "26.4 lists debug screen entries in its client registry");
        assertTrue(calls(method(rebuilt, "add", null), "net/minecraft/core/Registry", "register",
                "(Lnet/minecraft/core/Registry;Lnet/minecraft/resources/Identifier;Ljava/lang/Object;)Ljava/lang/Object;"));
        assertTrue(calls(method(rebuilt, "register", "(Ljava/lang/String;" + DEBUG_ENTRY + ")Lnet/minecraft/resources/Identifier;"),
                "net/minecraft/resources/Identifier", "withDefaultNamespace", null), "26.3 put a bare path in the minecraft namespace");
        assertVerifies(t.getSyntheticClasses().get(entries));

        byte[] groupBytes = t.getSyntheticClasses().get(ROOT + "minecraft/client/gui/components/debug/LegacyDebugGroups");
        MethodNode addLine = method(read(groupBytes), "addLine", null);
        assertTrue(reads(addLine, "net/minecraft/client/gui/components/debug/DebugGroups", "MISC"),
                "26.4 moved its own plain lines to the titleless misc group");
        assertTrue(calls(addLine, DISPLAYER, "addToGroup", "(Lnet/minecraft/client/gui/components/debug/DebugGroup;Ljava/lang/String;)V"));
        assertVerifies(groupBytes);
    }

    @Test
    void anOldRegistrationAddsTheEntryWhileTheClientRegistryIsOpenAndKeepsTheFirstOfTwo() throws Exception {
        DebugHost host = new DebugHost(FakeMappedRegistry.class);
        Object first = host.entry();

        assertEquals(host.id("minecraft:distant_horizons"), host.register("distant_horizons", first),
                "a bare path lands in the minecraft namespace and the old call returns its id");
        assertEquals(host.id("appleskin:food"), host.register(host.id("appleskin:food"), host.entry()));
        assertEquals(host.id("appleskin:food"), host.register(host.id("appleskin:food"), host.entry()),
                "26.3 replaced a taken id; the registry keeps the first entry instead of failing");
        assertEquals(2, host.entries().size());
        assertTrue(host.entries().get(host.id("minecraft:distant_horizons")) == first);
    }

    @Test
    void aLateRegistrationReopensANeoForgeRegistryAndLeavesAVanillaOneAsItIs() throws Exception {
        DebugHost vanilla = new DebugHost(FakeMappedRegistry.class);
        vanilla.freeze();
        assertEquals(vanilla.id("mod:late"), vanilla.register(vanilla.id("mod:late"), vanilla.entry()),
                "a frozen registry that cannot reopen leaves the entry out without failing the mod's setup");
        assertTrue(vanilla.entries().isEmpty());

        // NeoForge freezes its client registries before client setup, where old NeoForge mods register.
        DebugHost neoForge = new DebugHost(FakeReopenableRegistry.class);
        neoForge.freeze();
        neoForge.register(neoForge.id("appleskin:food"), neoForge.entry());
        assertEquals(1, neoForge.entries().size(), "NeoForge's registry reopens for the late entry");
        assertTrue(neoForge.frozen(), "the registry is frozen again afterwards");
    }

    @Test
    void anOldAtlasHolderBuildsTheAtlasThroughTheHostsOwnConstructor() {
        RetromodTransformer t = freshTransformer();
        RebuiltApiClasses.registerTree(t, ROOT + "minecraft/client/resources/LegacyTextureAtlasHolder");
        Mc26_3To26_4CoreMoves.register(t);
        ClassNode holder = read(t.getSyntheticClassesForHost().get(ROOT + "minecraft/client/resources/LegacyTextureAtlasHolder"));

        for (MethodNode method : holder.methods) {
            assertFalse(calls(method, "net/minecraft/client/renderer/texture/TextureAtlas", "<init>", null),
                    method.name + " must not call a TextureAtlas constructor directly; each host has only one of the two");
        }
        // Before 26.4 the atlas is registered as a texture; that call must still verify on 26.4, where it never runs.
        MethodNode create = method(holder, "newAtlas", null);
        MethodInsnNode register = firstCall(create, ROOT + "minecraft/client/renderer/texture/LegacyTextures", "register");
        assertNotNull(register, "26.4 registers old textures through the rebuilt texture calls");
        assertTrue(register.getPrevious() instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST,
                "the atlas is cast to the texture type right before it is registered");
    }

    private static RetromodTransformer freshTransformer() {
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        return t;
    }

    /** The rebuilt debug entry class in its own loader, against stand-ins for 26.4's identifier, entry and client registry. */
    private static final class DebugHost {
        private final ClassLoader loader;

        DebugHost(Class<?> registryType) throws Exception {
            Map<String, String> names = new HashMap<>();
            names.put(internal(FakeIdentifier.class), "net/minecraft/resources/Identifier");
            names.put(internal(FakeDebugEntry.class), DEBUG + "DebugScreenEntry");
            names.put(internal(FakeRegistry.class), "net/minecraft/core/Registry");
            names.put(internal(FakeMappedRegistry.class), "net/minecraft/core/MappedRegistry");
            names.put(internal(FakeReopenableRegistry.class), "net/minecraft/core/ReopenableRegistry");
            names.put(internal(FakeClientRegistries.class), "net/minecraft/client/core/registries/BuiltInClientRegistries");
            Map<String, byte[]> classes = new HashMap<>();
            for (Map.Entry<String, String> fake : names.entrySet()) {
                classes.put(fake.getValue().replace('/', '.'), standIn(fake.getKey(), names));
            }
            RetromodTransformer t = freshTransformer();
            Mc26_3To26_4CoreMoves.register(t);
            String entries = ROOT + "minecraft/client/gui/components/debug/LegacyDebugEntries";
            classes.put(entries.replace('/', '.'), t.getSyntheticClasses().get(entries));
            String log = "com/retromod/shim/common/embedded/LegacyLog";
            classes.put(log.replace('/', '.'), bytesOf(log));
            loader = new ClassLoader(ClassLoader.getPlatformClassLoader()) {
                @Override
                protected Class<?> findClass(String name) throws ClassNotFoundException {
                    byte[] bytes = classes.get(name);
                    // The verifier loads the list and key types the other calls name; empty ones are enough here.
                    if (bytes == null && name.startsWith("net.minecraft.")) bytes = empty(name.replace('.', '/'));
                    if (bytes == null) throw new ClassNotFoundException(name);
                    return defineClass(name, bytes, 0, bytes.length);
                }
            };
            Object registry = type(names.get(internal(registryType))).getConstructor().newInstance();
            type("net/minecraft/client/core/registries/BuiltInClientRegistries").getField("DEBUG_SCREEN_ENTRY").set(null, registry);
        }

        Object id(String text) throws Exception {
            return type("net/minecraft/resources/Identifier").getConstructor(String.class).newInstance(text);
        }

        Object entry() throws Exception {
            Class<?> entry = type(DEBUG + "DebugScreenEntry");
            return java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[] {entry}, (proxy, method, args) ->
                    method.getName().equals("equals") ? proxy == args[0] : method.getName().equals("hashCode")
                            ? System.identityHashCode(proxy) : null);
        }

        Object register(Object idOrPath, Object entry) throws Exception {
            Class<?> key = idOrPath instanceof String ? String.class : type("net/minecraft/resources/Identifier");
            return helper().getMethod("register", key, type(DEBUG + "DebugScreenEntry")).invoke(null, idOrPath, entry);
        }

        void freeze() throws Exception {
            registry().getClass().getMethod("freeze").invoke(registry());
        }

        boolean frozen() throws Exception {
            return registry().getClass().getField("frozen").getBoolean(registry());
        }

        @SuppressWarnings("unchecked")
        Map<Object, Object> entries() throws Exception {
            return (Map<Object, Object>) registry().getClass().getField("entries").get(registry());
        }

        private Object registry() throws Exception {
            return type("net/minecraft/client/core/registries/BuiltInClientRegistries").getField("DEBUG_SCREEN_ENTRY").get(null);
        }

        private Class<?> helper() throws ClassNotFoundException {
            return type(ROOT + "minecraft/client/gui/components/debug/LegacyDebugEntries");
        }

        private Class<?> type(String internalName) throws ClassNotFoundException {
            return Class.forName(internalName.replace('/', '.'), true, loader);
        }
    }

    /** Stand-in for 26.4's {@code Identifier}, equal by its text. */
    public static final class FakeIdentifier {
        public final String text;

        public FakeIdentifier(String text) {
            this.text = text;
        }

        public static FakeIdentifier withDefaultNamespace(String path) {
            return new FakeIdentifier("minecraft:" + path);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof FakeIdentifier id && id.text.equals(text);
        }

        @Override
        public int hashCode() {
            return text.hashCode();
        }

        @Override
        public String toString() {
            return text;
        }
    }

    /** Stand-in for {@code DebugScreenEntry}. */
    public interface FakeDebugEntry {}

    /** Stand-in for 26.4's {@code Registry}, with the static {@code register} old code reaches through the rebuilt class. */
    public interface FakeRegistry<T> {
        boolean containsKey(FakeIdentifier id);

        static <V, T extends V> T register(FakeRegistry<V> registry, FakeIdentifier id, T value) {
            ((FakeMappedRegistry<V>) registry).add(id, value);
            return value;
        }
    }

    /** Stand-in for vanilla's {@code MappedRegistry}: refuses writes once frozen and cannot reopen. */
    public static class FakeMappedRegistry<T> implements FakeRegistry<T> {
        public final Map<FakeIdentifier, Object> entries = new java.util.LinkedHashMap<>();
        public boolean frozen;

        public FakeMappedRegistry() {}

        @Override
        public boolean containsKey(FakeIdentifier id) {
            return entries.containsKey(id);
        }

        public void add(FakeIdentifier id, Object value) {
            if (frozen) throw new IllegalStateException("Registry is already frozen (trying to add key " + id.text + ")");
            if (entries.containsKey(id)) throw new IllegalStateException("Adding duplicate key " + id.text);
            entries.put(id, value);
        }

        public void bindAllTagsToEmpty() {}

        public FakeRegistry<T> freeze() {
            frozen = true;
            return this;
        }
    }

    /** Stand-in for a NeoForge registry, which reopens through a protected {@code unfreeze(boolean)}. */
    public static class FakeReopenableRegistry<T> extends FakeMappedRegistry<T> {
        public FakeReopenableRegistry() {}

        protected void unfreeze(boolean clearTags) {
            frozen = false;
        }
    }

    /** Stand-in for 26.4's {@code BuiltInClientRegistries}, set per test. */
    public static final class FakeClientRegistries {
        public static FakeRegistry<FakeDebugEntry> DEBUG_SCREEN_ENTRY;
    }

    // A stand-in under its host name, without the nest and inner class records that tie it to this test class.
    private static byte[] standIn(String internalName, Map<String, String> names) throws java.io.IOException {
        ClassWriter cw = new ClassWriter(0);
        ClassVisitor flat = new ClassVisitor(Opcodes.ASM9, cw) {
            @Override public void visitNestHost(String host) {}
            @Override public void visitNestMember(String member) {}
            @Override public void visitInnerClass(String name, String outer, String inner, int access) {}
            @Override public void visitOuterClass(String owner, String name, String descriptor) {}
        };
        new ClassReader(bytesOf(internalName)).accept(new ClassRemapper(flat, new SimpleRemapper(Opcodes.ASM9, names)), 0);
        return cw.toByteArray();
    }

    private static byte[] empty(String internalName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] bytesOf(String internalName) throws java.io.IOException {
        try (InputStream in = HostCode264CTest.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            assertNotNull(in, internalName + " must be on the test class path");
            return in.readAllBytes();
        }
    }

    private static String internal(Class<?> type) {
        return type.getName().replace('.', '/');
    }

    /** A 26.3 mod that registers debug screen entries both ways, adds a plain line, and sets an entry's status by id. */
    private static byte[] debugScreenMod() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "probe/DebugScreenMod", null, "java/lang/Object", null);
        String entries = DEBUG + "DebugScreenEntries";
        String id = "Lnet/minecraft/resources/Identifier;";
        String[][] registrations = {{"registerById", id}, {"registerByPath", "Ljava/lang/String;"}};
        for (String[] registration : registrations) {
            String desc = "(" + registration[1] + DEBUG_ENTRY + ")" + id;
            MethodVisitor register = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, registration[0], desc, null, null);
            register.visitCode();
            register.visitVarInsn(Opcodes.ALOAD, 0);
            register.visitVarInsn(Opcodes.ALOAD, 1);
            register.visitMethodInsn(Opcodes.INVOKESTATIC, entries, "register", desc, false);
            register.visitInsn(Opcodes.ARETURN);
            register.visitMaxs(2, 2);
            register.visitEnd();
        }
        MethodVisitor line = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "line",
                "(L" + DISPLAYER + ";Ljava/lang/String;)V", null, null);
        line.visitCode();
        line.visitVarInsn(Opcodes.ALOAD, 0);
        line.visitVarInsn(Opcodes.ALOAD, 1);
        line.visitMethodInsn(Opcodes.INVOKEINTERFACE, DISPLAYER, "addLine", "(Ljava/lang/String;)V", true);
        line.visitInsn(Opcodes.RETURN);
        line.visitMaxs(2, 2);
        line.visitEnd();
        MethodVisitor status = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "status",
                "(L" + ENTRY_LIST + ";" + id + "L" + STATUS + ";)V", null, null);
        status.visitCode();
        status.visitVarInsn(Opcodes.ALOAD, 0);
        status.visitVarInsn(Opcodes.ALOAD, 1);
        status.visitVarInsn(Opcodes.ALOAD, 2);
        status.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ENTRY_LIST, "setStatus", "(" + id + "L" + STATUS + ";)V", false);
        status.visitInsn(Opcodes.RETURN);
        status.visitMaxs(3, 3);
        status.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static boolean reads(MethodNode method, String owner, String name) {
        assertNotNull(method, "the method must exist");
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC && field.owner.equals(owner)
                    && field.name.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** A host class loader with one empty interface, so a probe for it answers yes. */
    private static ClassLoader hostWith(String internalName) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, internalName, null,
                "java/lang/Object", null);
        cw.visitEnd();
        byte[] bytes = cw.toByteArray();
        return new ClassLoader(null) {
            @Override
            public InputStream getResourceAsStream(String name) {
                return name.equals(internalName + ".class") ? new ByteArrayInputStream(bytes) : null;
            }
        };
    }

    // The basic verifier checks stack and local shapes without loading Minecraft classes, which are not on the test path.
    private static void assertVerifies(byte[] bytes) {
        ClassNode node = read(bytes);
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    private static boolean names(byte[] bytes, String internalName) {
        return new String(bytes, StandardCharsets.ISO_8859_1).contains(internalName);
    }

    private static ClassNode read(byte[] bytes) {
        assertNotNull(bytes, "the class must be registered");
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        return node.methods.stream().filter(m -> m.name.equals(name) && (desc == null || m.desc.equals(desc)))
                .findFirst().orElse(null);
    }

    private static MethodInsnNode firstCall(MethodNode method, String owner, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) return call;
        }
        return null;
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        assertNotNull(method, "the method must exist");
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)
                    && (desc == null || call.desc.equals(desc))) {
                return true;
            }
        }
        return false;
    }

    private static boolean casts(MethodNode method, String type) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof TypeInsnNode cast && cast.getOpcode() == Opcodes.CHECKCAST && cast.desc.equals(type)) return true;
        }
        return false;
    }
}
