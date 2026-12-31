/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.embedder.ModVersionInfo;
import com.retromod.shim.OfflineRegistration;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.LocalVariableNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** A locals capture follows the host when it swaps two locals, moves the point into a private helper, or changes what the method returns. */
class MixinCapturedLocalOrderTest {

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path CLIENT_2612 = WORK.resolve("poc-changedb/jars/client-26.1.2.jar");
    private static final Path CLIENT_263 = WORK.resolve("issuetest/v264/jars/client-26.3.jar");
    private static final Path CLIENT_264 = WORK.resolve("issuetest/v264/jars/client-26.4.jar");
    private static final Path CLIENT_2641 = WORK.resolve("poc-changedb/jars/client-26.4.1.jar");
    private static final Path NEOFORGE_2641 = WORK.resolve("poc-changedb/corpus-nf261/hosts/minecraft-client-patched-26.4.1.4-beta.jar");
    private static final Path SPR_FABRIC = WORK.resolve("poc-changedb/corpus/dl/sound-physics-remastered-fabric-1.5.5+26.1.2.jar");
    private static final Path SPR_NEOFORGE = WORK.resolve("poc-changedb/corpus-nf261/dl/sound-physics-remastered-neoforge-1.5.5+26.1.2.jar");
    // The 1.21.1 builds, made when play returned nothing, take CallbackInfo.
    private static final Path SPR_FABRIC_1211 = WORK.resolve("survey/dl-fabric1211/sound-physics-remastered-fabric-1.21.1-1.5.2.jar");
    private static final Path SPR_NEOFORGE_1211 = WORK.resolve("survey/dl-neoforge1211/sound-physics-remastered-neoforge-1.21.1-1.5.2.jar");
    private static final String SOUND_MIXIN = "com/sonicether/soundphysics/mixin/SoundSystemMixin";

    private static final String SOUND_ENGINE = "net/minecraft/client/sounds/SoundEngine";
    private static final String PLAY_DESC = "(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;";
    private static final String CIR = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";
    private static final String CI = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String WEIGHED = "Lnet/minecraft/client/sounds/WeighedSoundEvents;";
    private static final String IDENTIFIER = "Lnet/minecraft/resources/Identifier;";
    private static final String CAPTURED_TAIL = "Lnet/minecraft/client/resources/sounds/Sound;FFLnet/minecraft/sounds/SoundSource;";
    private static final String OLD_PLAY_HANDLER = "(Lnet/minecraft/client/resources/sounds/SoundInstance;" + CIR + WEIGHED + IDENTIFIER
            + CAPTURED_TAIL + ")V";
    private static final String NEW_PLAY_HANDLER = "(Lnet/minecraft/client/resources/sounds/SoundInstance;" + CIR + IDENTIFIER + WEIGHED
            + CAPTURED_TAIL + ")V";
    private static final List<String> NAMES_2641 =
            List.of("eventLocation", "soundEvent", "sound", "instanceVolume", "attenuationDistance", "soundSource");
    private static final List<String> NAMES_2612 =
            List.of("soundEvent", "eventLocation", "sound", "instanceVolume", "attenuationDistance", "soundSource");

    // The index reads only Minecraft and loader packages, so the small host lives in one.
    private static final String HOST = "net/minecraft/test/Host";
    private static final String MIXIN = "test/HostMixin";
    private static final String SINK = "test/Sink";
    private static final String KEY = "Ltest/Key;";
    private static final String VALUE = "Ltest/Value;";
    private static final String POINT = "L" + HOST + ";counter:I";
    private static final String OBJECT = "Ljava/lang/Object;";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final ClassLoader savedHost = ClassResourceInspector.offlineHost();

    @TempDir
    Path dir;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        ClassResourceInspector.setOfflineHost(savedHost);
    }

    // ---- Sound Physics Remastered on the real hosts --------------------------------------------

    @Test
    @DisplayName("Sound Physics Remastered's play capture takes 26.4.1's locals in their new order, and they are the same named locals")
    void soundPhysicsCaptureFitsFabric2641() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_2641) && Files.isRegularFile(CLIENT_2612) && Files.isRegularFile(SPR_FABRIC),
                "no 26.4.1 client or Sound Physics Remastered jar under " + WORK);
        byte[] original = readEntry(SPR_FABRIC, SOUND_MIXIN);
        try (HostJar host = new HostJar(CLIENT_2641); HostJar old = new HostJar(CLIENT_2612)) {
            // On the jar the mod was built for, the handler's locals are these, by name.
            MethodNode before = method(node(original), "play");
            assertEquals(OLD_PLAY_HANDLER, before.desc);
            assertEquals(NAMES_2612, capturedNames(old, before, "play"));

            ClassNode fitted = node(MixinCapturedLocalOrder.apply(original, host.index(), host::code));

            MethodNode play = method(fitted, "play");
            assertEquals(NEW_PLAY_HANDLER, play.desc, "the identifier now comes before the sound events, as on 26.4.1");
            assertEquals(List.of("play"), selectors(play), "vanilla 26.4.1 still holds the point in play");
            assertEquals(NAMES_2641, capturedNames(host, play, "play"));
            // The body still passes the sound source and the instance's identifier, now from their new slots.
            assertEquals(List.of(8, 1), loadsBefore(play, "com/sonicether/soundphysics/SoundPhysics", "setLastSoundCategoryAndName"));
            assertEquals("Lnet/minecraft/sounds/SoundSource;", parameterAt(play, 8));
            assertEquals("resourceLocation", localName(play, 3), "the handler's own names travel with their parameters");
            assertEquals("weighedSoundEvents", localName(play, 4));
            // The handler 26.4.1 already fits is left as it was.
            assertEquals(method(node(original), "tickNonPaused").desc, method(fitted, "tickNonPaused").desc);
            assertResolves(fitted, host);
        }
    }

    @Test
    @DisplayName("The NeoForge build follows play's body into NeoForge 26.4.1's playWithoutEvent and takes its locals in the new order")
    void soundPhysicsCaptureFitsNeoForge2641() throws Exception {
        assumeTrue(Files.isRegularFile(NEOFORGE_2641) && Files.isRegularFile(SPR_NEOFORGE),
                "no NeoForge 26.4.1 client or Sound Physics Remastered NeoForge jar under " + WORK);
        byte[] original = readEntry(SPR_NEOFORGE, SOUND_MIXIN);
        try (HostJar host = new HostJar(NEOFORGE_2641)) {
            ClassNode fitted = node(MixinCapturedLocalOrder.apply(original, host.index(), host::code));

            MethodNode play = method(fitted, "play");
            assertEquals(NEW_PLAY_HANDLER, play.desc);
            assertEquals(List.of("playWithoutEvent" + PLAY_DESC), selectors(play),
                    "NeoForge's play only fires the sound event and hands the instance to playWithoutEvent");
            assertEquals(NAMES_2641, capturedNames(host, play, "playWithoutEvent"));
            assertResolves(fitted, host);
        }
    }

    @Test
    @DisplayName("Vanilla 26.4 takes the same new order, and 26.1.2 and 26.3, which keep the old one, leave the class untouched")
    void olderHostsAreLeftAlone() throws Exception {
        assumeTrue(Files.isRegularFile(SPR_FABRIC) && Files.isRegularFile(CLIENT_2612) && Files.isRegularFile(CLIENT_263)
                && Files.isRegularFile(CLIENT_264), "no 26.1.2, 26.3 or 26.4 client under " + WORK);
        byte[] original = readEntry(SPR_FABRIC, SOUND_MIXIN);
        for (Path oldHost : List.of(CLIENT_2612, CLIENT_263)) {
            try (HostJar host = new HostJar(oldHost)) {
                assertSame(original, MixinCapturedLocalOrder.apply(original, host.index(), host::code), oldHost.getFileName().toString());
            }
        }
        try (HostJar host = new HostJar(CLIENT_264)) {
            assertEquals(NEW_PLAY_HANDLER, method(node(MixinCapturedLocalOrder.apply(original, host.index(), host::code)), "play").desc);
        }
    }

    @Test
    @DisplayName("The post-remap pipeline runs the fit and reads the host from the offline host jars")
    void postRemapPipelineFitsTheCapture() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_2641) && Files.isRegularFile(SPR_FABRIC), "no 26.4.1 client under " + WORK);
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        RetromodTransformer transformer = freshTransformer();
        transformer.initFuzzyResolver(CLIENT_2641);
        try (URLClassLoader hostJars = new URLClassLoader(new java.net.URL[] {CLIENT_2641.toUri().toURL()}, null)) {
            ClassResourceInspector.setOfflineHost(hostJars);
            byte[] out = new MixinCompatibilityTransformer(transformer).applyPostRemapRepairs(readEntry(SPR_FABRIC, SOUND_MIXIN));
            assertEquals(NEW_PLAY_HANDLER, method(node(out), "play").desc);
        }
    }

    // ---- the 1.21.1 builds, whose handler takes CallbackInfo --------------------------------------

    @Test
    @DisplayName("On 26.1.2 the Fabric 1.21.1 build keeps its capture order, and its unread CallbackInfo becomes returnable")
    void voidEraCaptureTakesReturnableCallbackOn2612() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_2612) && Files.isRegularFile(SPR_FABRIC_1211),
                "no 26.1.2 client or Sound Physics Remastered 1.21.1 jar under " + WORK);
        MethodNode play = method(node(translatedFrom1211(SPR_FABRIC_1211, "fabric", CLIENT_2612, "26.1.2")), "play");
        assertEquals(OLD_PLAY_HANDLER, play.desc, "the captured locals already match 26.1.2, so only the callback changes");
        assertEquals(CIR, localDesc(play, 2), "the callback's local entry names the new type too");
        try (HostJar host = new HostJar(CLIENT_2612)) {
            assertEquals(NAMES_2612, capturedNames(host, play, "play"));
        }
    }

    @Test
    @DisplayName("The Fabric 1.21.1 build takes 26.4.1's new order and a returnable callback")
    void voidEraCaptureFitsFabric2641() throws Exception {
        assumeTrue(Files.isRegularFile(CLIENT_2641) && Files.isRegularFile(SPR_FABRIC_1211),
                "no 26.4.1 client or Sound Physics Remastered 1.21.1 jar under " + WORK);
        ClassNode fitted = node(translatedFrom1211(SPR_FABRIC_1211, "fabric", CLIENT_2641, "26.4.1"));
        MethodNode play = method(fitted, "play");
        assertEquals(NEW_PLAY_HANDLER, play.desc);
        assertEquals(CIR, localDesc(play, 2));
        try (HostJar host = new HostJar(CLIENT_2641)) {
            assertEquals(NAMES_2641, capturedNames(host, play, "play"));
            assertResolves(fitted, host);
        }
    }

    @Test
    @DisplayName("The NeoForge 1.21.1 build follows play's body into playWithoutEvent, in the new order, with a returnable callback")
    void voidEraCaptureFitsNeoForge2641() throws Exception {
        assumeTrue(Files.isRegularFile(NEOFORGE_2641) && Files.isRegularFile(SPR_NEOFORGE_1211),
                "no NeoForge 26.4.1 client or Sound Physics Remastered NeoForge 1.21.1 jar under " + WORK);
        ClassNode fitted = node(translatedFrom1211(SPR_NEOFORGE_1211, "neoforge", NEOFORGE_2641, "26.4.1"));
        MethodNode play = method(fitted, "play");
        assertEquals(NEW_PLAY_HANDLER, play.desc);
        assertEquals(List.of("playWithoutEvent" + PLAY_DESC), selectors(play));
        try (HostJar host = new HostJar(NEOFORGE_2641)) {
            assertEquals(NAMES_2641, capturedNames(host, play, "playWithoutEvent"));
            assertResolves(fitted, host);
        }
    }

    // ---- the rules, on small hosts ----------------------------------------------------------

    @Test
    @DisplayName("Two swapped locals of different types are reordered, and every load in the handler follows its parameter")
    void swappedLocalsAreReordered() throws Exception {
        Map<String, byte[]> host = Map.of(HOST, host(List.of(VALUE, KEY, "F", "J"), false, false));
        byte[] mixin = mixin(List.of(KEY, VALUE, "F", "J"), "play");

        ClassNode fitted = node(MixinCapturedLocalOrder.apply(mixin, index(host), code(host)));

        MethodNode handler = method(fitted, "handle");
        assertEquals("(Ljava/lang/Object;" + CI + VALUE + KEY + "FJ)V", handler.desc);
        // The sink still receives the key, the value, the float and the long, in its own order.
        List<Integer> loads = loadsBefore(handler, SINK, "take");
        assertEquals(List.of(KEY, VALUE, "F", "J"), loads.stream().map(slot -> parameterAt(handler, slot)).toList());
        assertEquals("key", localName(handler, 4));
        assertEquals("value", localName(handler, 3));
    }

    @Test
    @DisplayName("A capture is left alone when a type that occurs twice would have to move")
    void repeatedTypesNeverMove() throws Exception {
        Map<String, byte[]> host = Map.of(HOST, host(List.of("F", KEY, "F"), false, false));
        byte[] mixin = mixin(List.of(KEY, "F", "F"), "play");
        assertSame(mixin, MixinCapturedLocalOrder.apply(mixin, index(host), code(host)));
    }

    @Test
    @DisplayName("A capture is left alone when the moved type has a second live local in the host")
    void ambiguousMovedTypeIsDeclined() throws Exception {
        Map<String, byte[]> host = Map.of(HOST, host(List.of(VALUE, KEY, KEY), false, false));
        byte[] mixin = mixin(List.of(KEY, VALUE), "play");
        assertSame(mixin, MixinCapturedLocalOrder.apply(mixin, index(host), code(host)));
    }

    @Test
    @DisplayName("A point moved into a private helper is followed only when play is that helper's one caller")
    void helperWithAnotherCallerIsNotFollowed() throws Exception {
        Map<String, byte[]> split = Map.of(HOST, host(List.of(VALUE, KEY), true, false));
        byte[] mixin = mixin(List.of(KEY, VALUE), "play");
        MethodNode followed = method(node(MixinCapturedLocalOrder.apply(mixin, index(split), code(split))), "handle");
        assertEquals(List.of("playBody(Ljava/lang/Object;)V"), selectors(followed));
        assertEquals("(Ljava/lang/Object;" + CI + VALUE + KEY + ")V", followed.desc);

        Map<String, byte[]> shared = Map.of(HOST, host(List.of(VALUE, KEY), true, true));
        assertSame(mixin, MixinCapturedLocalOrder.apply(mixin, index(shared), code(shared)));
    }

    @Test
    @DisplayName("An unread CallbackInfo becomes CallbackInfoReturnable when play now returns a value, with or without a reorder")
    void unreadCallbackFollowsTheReturnType() throws Exception {
        Map<String, byte[]> swapped = Map.of(HOST, host(List.of(VALUE, KEY), false, false, false, OBJECT));
        MethodNode reordered = method(node(MixinCapturedLocalOrder.apply(mixin(List.of(KEY, VALUE), "play"), index(swapped),
                code(swapped))), "handle");
        assertEquals("(Ljava/lang/Object;" + CIR + VALUE + KEY + ")V", reordered.desc);
        assertEquals(CIR, localDesc(reordered, 2), "the callback's local entry names the new type too");

        Map<String, byte[]> inPlace = Map.of(HOST, host(List.of(KEY, VALUE), false, false, false, OBJECT));
        MethodNode kept = method(node(MixinCapturedLocalOrder.apply(mixin(List.of(KEY, VALUE), "play"), index(inPlace),
                code(inPlace))), "handle");
        assertEquals("(Ljava/lang/Object;" + CIR + KEY + VALUE + ")V", kept.desc);
    }

    @Test
    @DisplayName("A handler that reads its callback keeps CallbackInfo, so the whole capture is left alone")
    void readCallbackIsNeverRetyped() throws Exception {
        Map<String, byte[]> host = Map.of(HOST, host(List.of(VALUE, KEY), false, false, false, OBJECT));
        byte[] cancels = mixin(List.of(KEY, VALUE), "play", CI, -1, true);
        assertSame(cancels, MixinCapturedLocalOrder.apply(cancels, index(host), code(host)));
    }

    @Test
    @DisplayName("A handler with full frames and a long verifies after its captures move, and passes the sink the same values")
    void framesAndWideLocalsStillVerify() throws Exception {
        // The long moves to the front, so the value stays second in the capture but its slot moves by one.
        Map<String, byte[]> host = Map.of(HOST, host(List.of("J", VALUE, KEY), false, false));
        byte[] mixin = branchingMixin();
        assertEquals(2, fullFrames(method(node(mixin), "handle")), "the handler's two branch targets carry full frames");

        byte[] fitted = MixinCapturedLocalOrder.apply(mixin, index(host), code(host));

        assertEquals("(Ljava/lang/Object;" + CI + "J" + VALUE + KEY + ")V", method(node(fitted), "handle").desc,
                "the long comes first, and play returns nothing now, so the callback is the plain one");
        // Defining and linking the classes runs the JVM's verifier over the rewritten frames.
        ClassLoader loader = load(Map.of(MIXIN, fitted, SINK, sink(), "test/Key", plainClass("test/Key"),
                "test/Value", plainClass("test/Value")));
        Class<?> keyType = loader.loadClass("test.Key");
        Class<?> valueType = loader.loadClass("test.Value");
        Class<?> mixinType = loader.loadClass("test.HostMixin");
        Method handle = mixinType.getDeclaredMethod("handle", Object.class, CallbackInfo.class, long.class, valueType, keyType);
        handle.setAccessible(true);
        Object key = keyType.getConstructor().newInstance();
        Object value = valueType.getConstructor().newInstance();
        handle.invoke(mixinType.getConstructor().newInstance(), null, null, 42L, value, key);
        Class<?> sink = loader.loadClass("test.Sink");
        assertSame(key, sink.getField("key").get(null));
        assertSame(value, sink.getField("value").get(null));
        assertEquals(42L, sink.getField("number").get(null));
    }

    @Test
    @DisplayName("An ordinal picks the one read whose locals decide the order; without it the two reads disagree")
    void ordinalChoosesTheSite() throws Exception {
        // The first read comes before any local is stored, the second after both.
        Map<String, byte[]> host = Map.of(HOST, host(List.of(VALUE, KEY), false, false, true, "V"));
        byte[] second = mixin(List.of(KEY, VALUE), "play", CI, 1, false);
        assertEquals("(Ljava/lang/Object;" + CI + VALUE + KEY + ")V",
                method(node(MixinCapturedLocalOrder.apply(second, index(host), code(host))), "handle").desc);
        for (int ordinal : new int[] {-1, 0, 2}) {
            byte[] other = mixin(List.of(KEY, VALUE), "play", CI, ordinal, false);
            assertSame(other, MixinCapturedLocalOrder.apply(other, index(host), code(host)), "ordinal " + ordinal);
        }
    }

    // ---- the 1.21.1 builds through the real pipeline --------------------------------------------

    /** The 1.21.1 build's sound mixin as the CLI translates it for {@code client}: its chain, the mixin pass, the remap, the repairs. */
    private static byte[] translatedFrom1211(Path modJar, String loader, Path client, String target) throws Exception {
        Map<String, byte[]> classes = classesOf(modJar);
        RetromodVersion.TARGET_MC_VERSION = target;
        RetromodTransformer transformer = freshTransformer();
        transformer.initFuzzyResolver(client);
        try (URLClassLoader hostJars = new URLClassLoader(new java.net.URL[] {client.toUri().toURL()}, null)) {
            ClassResourceInspector.setOfflineHost(hostJars);
            // What the CLI registers: the whole chain, intermediary names for Fabric, Mojang renames for NeoForge.
            transformer.setModSourceVersion("1.21.1");
            ShimRegistry registry = new ShimRegistry();
            ServiceLoader.load(VersionShim.class).forEach(registry::register);
            List<VersionShim> chain = registry.findTranslationShims(loader, "1.21.1", target, false);
            assertTrue(chain.size() > 1, "a 1.21.1 mod takes every step up to " + target);
            ModVersionInfo info = new ModVersionInfo("sound_physics_remastered", "1.5.2", "1.21.1", loader, "", Set.of(), Set.of(), false);
            OfflineRegistration.register(transformer, registry, info, target, chain);
            MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer);
            try (var own = transformer.pushJarClassBytesProvider(classes::get);
                    var shared = RetromodTransformer.getInstance().pushJarClassBytesProvider(classes::get)) {
                byte[] data = transformer.transformClass(mixins.transformMixinClass(classes.get(SOUND_MIXIN)), SOUND_MIXIN + ".class");
                return mixins.applyPostRemapRepairs(data);
            }
        } finally {
            // Runs the reset hooks the chain's registrations left, so no static gate outlives this test.
            transformer.clearRedirectsForTesting();
        }
    }

    private static Map<String, byte[]> classesOf(Path jar) throws IOException {
        Map<String, byte[]> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
                if (!entry.getName().endsWith(".class")) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    classes.put(entry.getName().substring(0, entry.getName().length() - ".class".length()), in.readAllBytes());
                }
            }
        }
        return classes;
    }

    // ---- what the tests read ----------------------------------------------------------------

    /** The host's local variable names at the handler's point, in the order the handler captures them. */
    private static List<String> capturedNames(HostJar host, MethodNode handler, String hostMethod) {
        ClassNode engine = host.code(SOUND_ENGINE);
        MethodNode method = engine.methods.stream().filter(m -> m.name.equals(hostMethod) && m.desc.equals(PLAY_DESC)).findFirst()
                .orElseThrow();
        AbstractInsnNode site = null;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode f && f.name.equals("instanceBySource")) site = insn;
        }
        assertNotNull(site, "the host reads instanceBySource in " + hostMethod);
        int at = method.instructions.indexOf(site);
        Map<Integer, LocalVariableNode> live = new HashMap<>();
        for (LocalVariableNode local : method.localVariables) {
            if (method.instructions.indexOf(local.start) <= at && method.instructions.indexOf(local.end) > at) live.put(local.index, local);
        }
        Type[] args = Type.getArgumentTypes(handler.desc);
        List<String> names = new ArrayList<>();
        int slot = 2;
        for (int i = 2; i < args.length; i++) {
            LocalVariableNode local = live.get(slot);
            assertNotNull(local, "a live local in slot " + slot);
            assertEquals(args[i].getDescriptor(), local.desc, "the handler's parameter " + i + " has the type of " + local.name);
            names.add(local.name);
            slot += args[i].getSize();
        }
        return names;
    }

    /** Asserts each selector, point, shadow and accessor of the mixin names a member the host has with that descriptor. */
    private static void assertResolves(ClassNode mixin, HostJar host) {
        String target = ((Type) ((List<?>) value(annotation(mixin.invisibleAnnotations, "Lorg/spongepowered/asm/mixin/Mixin;"), "value"))
                .get(0)).getInternalName();
        ClassNode targetClass = host.code(target);
        for (FieldNode field : mixin.fields) {
            if (annotation(field.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;") != null) {
                assertTrue(host.hasField(target, field.name, field.desc), "shadow field " + field.name);
            }
        }
        for (MethodNode method : mixin.methods) {
            if (annotation(method.visibleAnnotations, "Lorg/spongepowered/asm/mixin/Shadow;") != null
                    || annotation(method.visibleAnnotations, "Lorg/spongepowered/asm/mixin/gen/Accessor;") != null) {
                assertTrue(host.hasMethod(target, method.name, method.desc), "shadow or accessor " + method.name);
            }
            AnnotationNode inject = annotation(method.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;");
            if (inject == null) continue;
            for (String selector : selectors(method)) {
                int paren = selector.indexOf('(');
                String name = paren < 0 ? selector : selector.substring(0, paren);
                long matches = targetClass.methods.stream()
                        .filter(m -> m.name.equals(name) && (paren < 0 || m.desc.equals(selector.substring(paren)))).count();
                assertEquals(1, matches, "selector " + selector + " names one method of " + target);
            }
            for (Object at : (List<?>) value(inject, "at")) {
                String pointTarget = (String) value((AnnotationNode) at, "target");
                if (pointTarget == null) continue;
                String owner = pointTarget.substring(1, pointTarget.indexOf(';'));
                String member = pointTarget.substring(pointTarget.indexOf(';') + 1);
                boolean field = member.contains(":");
                String memberName = member.substring(0, field ? member.indexOf(':') : member.indexOf('('));
                String memberDesc = member.substring(field ? member.indexOf(':') + 1 : member.indexOf('('));
                assertTrue(field ? host.hasField(owner, memberName, memberDesc) : host.hasMethod(owner, memberName, memberDesc),
                        "point " + pointTarget);
            }
        }
    }

    /** The slots the handler loads, in order, before its call to {@code owner.name}. */
    private static List<Integer> loadsBefore(MethodNode handler, String owner, String name) {
        List<Integer> loads = new ArrayList<>();
        for (AbstractInsnNode insn : handler.instructions) {
            if (insn instanceof VarInsnNode load) loads.add(load.var);
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) return loads;
        }
        throw new AssertionError("no call to " + owner + "." + name);
    }

    /** The descriptor of the handler parameter that occupies {@code slot}. */
    private static String parameterAt(MethodNode handler, int slot) {
        int at = (handler.access & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        for (Type arg : Type.getArgumentTypes(handler.desc)) {
            if (at == slot) return arg.getDescriptor();
            at += arg.getSize();
        }
        throw new AssertionError("slot " + slot + " is not a parameter");
    }

    private static String localName(MethodNode handler, int slot) {
        return handler.localVariables.stream().filter(local -> local.index == slot).findFirst().orElseThrow().name;
    }

    private static String localDesc(MethodNode handler, int slot) {
        return handler.localVariables.stream().filter(local -> local.index == slot).findFirst().orElseThrow().desc;
    }

    private static long fullFrames(MethodNode handler) {
        return Arrays.stream(handler.instructions.toArray())
                .filter(insn -> insn instanceof FrameNode frame && frame.type == Opcodes.F_FULL).count();
    }

    @SuppressWarnings("unchecked")
    private static List<String> selectors(MethodNode handler) {
        return (List<String>) value(annotation(handler.visibleAnnotations, "Lorg/spongepowered/asm/mixin/injection/Inject;"), "method");
    }

    // ---- hosts ------------------------------------------------------------------------------

    /** A real client jar: its index for the repair, and its classes with code and local variable tables. */
    private static final class HostJar implements AutoCloseable {
        private final ZipFile zip;
        private final FuzzyMethodResolver index = new FuzzyMethodResolver();
        private final Map<String, ClassNode> classes = new HashMap<>();

        HostJar(Path jar) throws IOException {
            zip = new ZipFile(jar.toFile());
            index.indexJar(jar);
        }

        FuzzyMethodResolver index() {
            return index;
        }

        ClassNode code(String name) {
            return classes.computeIfAbsent(name, key -> {
                ZipEntry entry = zip.getEntry(key + ".class");
                if (entry == null) return null;
                try (InputStream in = zip.getInputStream(entry)) {
                    ClassNode node = new ClassNode();
                    new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_FRAMES);
                    return node;
                } catch (IOException e) {
                    return null;
                }
            });
        }

        boolean hasField(String owner, String name, String desc) {
            for (ClassNode type = code(owner); type != null; type = type.superName == null ? null : code(type.superName)) {
                if (type.fields.stream().anyMatch(f -> f.name.equals(name) && f.desc.equals(desc))) return true;
            }
            return false;
        }

        boolean hasMethod(String owner, String name, String desc) {
            ClassNode type = code(owner);
            if (type == null) return index.hasMethod(owner, name, desc);
            for (; type != null; type = type.superName == null ? null : code(type.superName)) {
                if (type.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc))) return true;
                for (String face : type.interfaces) if (hasMethod(face, name, desc)) return true;
            }
            return false;
        }

        @Override
        public void close() throws IOException {
            zip.close();
        }
    }

    private FuzzyMethodResolver index(Map<String, byte[]> classes) throws IOException {
        Path jar = dir.resolve("host-" + System.nanoTime() + ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey() + ".class"));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        FuzzyMethodResolver index = new FuzzyMethodResolver();
        index.indexJar(jar);
        return index;
    }

    private static Function<String, ClassNode> code(Map<String, byte[]> classes) {
        return name -> classes.containsKey(name) ? node(classes.get(name)) : null;
    }

    /** A host whose {@code play(Object)} stores {@code locals} in order, then reads {@code counter}. */
    private static byte[] host(List<String> locals, boolean split, boolean secondCaller) {
        return host(locals, split, secondCaller, false, "V");
    }

    /** The same host, also reading {@code counter} before any local when {@code readFirst}, with play returning {@code returns}. */
    private static byte[] host(List<String> locals, boolean split, boolean secondCaller, boolean readFirst, String returns) {
        String desc = "(Ljava/lang/Object;)" + returns;
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, HOST, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE, "counter", "I", null, null).visitEnd();
        // With split, play only hands its argument to a private playBody that holds the locals, and replay may call it too.
        if (split) {
            delegate(cw, "play", desc);
            if (secondCaller) delegate(cw, "replay", desc);
        }
        MethodVisitor body = cw.visitMethod(split ? Opcodes.ACC_PRIVATE : Opcodes.ACC_PUBLIC, split ? "playBody" : "play", desc, null, null);
        body.visitCode();
        if (readFirst) readCounter(body);
        Label end = new Label();
        List<Label> starts = new ArrayList<>();
        int slot = 2;
        for (String local : locals) {
            Type type = Type.getType(local);
            body.visitInsn(switch (type.getSort()) {
                case Type.FLOAT -> Opcodes.FCONST_0;
                case Type.LONG -> Opcodes.LCONST_0;
                default -> Opcodes.ACONST_NULL;
            });
            body.visitVarInsn(type.getOpcode(Opcodes.ISTORE), slot);
            Label start = new Label();
            body.visitLabel(start);
            starts.add(start);
            slot += type.getSize();
        }
        readCounter(body);
        if (!returns.equals("V")) body.visitInsn(Opcodes.ACONST_NULL);
        body.visitInsn(Type.getType(returns).getOpcode(Opcodes.IRETURN));
        body.visitLabel(end);
        slot = 2;
        for (int i = 0; i < locals.size(); i++) {
            body.visitLocalVariable("local" + i, locals.get(i), null, starts.get(i), end, slot);
            slot += Type.getType(locals.get(i)).getSize();
        }
        body.visitMaxs(0, 0);
        body.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void readCounter(MethodVisitor body) {
        body.visitVarInsn(Opcodes.ALOAD, 0);
        body.visitFieldInsn(Opcodes.GETFIELD, HOST, "counter", "I");
        body.visitInsn(Opcodes.POP);
    }

    private static void delegate(ClassWriter cw, String name, String desc) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, HOST, "playBody", desc, false);
        mv.visitInsn(Type.getReturnType(desc).getOpcode(Opcodes.IRETURN));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** A mixin on the host whose {@code handle} captures {@code captured} at the counter read and passes them to a sink in order. */
    private static byte[] mixin(List<String> captured, String selector) {
        return mixin(captured, selector, CI, -1, false);
    }

    /** The same mixin taking {@code callback}, with an ordinal when not negative, and cancelling first when {@code cancels}. */
    private static byte[] mixin(List<String> captured, String selector, String callback, int ordinal, boolean cancels) {
        ClassWriter cw = mixinClass();
        String capturedDescs = String.join("", captured);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "handle", "(Ljava/lang/Object;" + callback + capturedDescs + ")V", null, null);
        inject(mv, selector, ordinal);
        mv.visitCode();
        Label start = new Label();
        Label end = new Label();
        mv.visitLabel(start);
        if (cancels) {
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, Type.getType(callback).getInternalName(), "cancel", "()V", false);
        }
        int slot = 3;
        List<String> names = new ArrayList<>();
        for (String desc : captured) {
            mv.visitVarInsn(Type.getType(desc).getOpcode(Opcodes.ILOAD), slot);
            names.add(desc.equals(KEY) ? "key" : desc.equals(VALUE) ? "value" : "p" + slot);
            slot += Type.getType(desc).getSize();
        }
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, SINK, "take", "(" + capturedDescs + ")V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitLabel(end);
        mv.visitLocalVariable("this", "L" + MIXIN + ";", null, start, end, 0);
        mv.visitLocalVariable("instance", "Ljava/lang/Object;", null, start, end, 1);
        mv.visitLocalVariable("ci", callback, null, start, end, 2);
        slot = 3;
        for (int i = 0; i < captured.size(); i++) {
            mv.visitLocalVariable(names.get(i), captured.get(i), null, start, end, slot);
            slot += Type.getType(captured.get(i)).getSize();
        }
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A mixin built for a play that returned a value: {@code handle} captures a key, a value and a long, and branches. */
    private static byte[] branchingMixin() {
        ClassWriter cw = mixinClass();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        String take = "(" + KEY + VALUE + "J)V";
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "handle", "(Ljava/lang/Object;" + CIR + KEY + VALUE + "J)V", null, null);
        inject(mv, "play", -1);
        mv.visitCode();
        Label start = new Label();
        Label orNull = new Label();
        Label join = new Label();
        Label end = new Label();
        // Sink.take(key, value != null ? value : null, number): both branch targets need a full frame.
        Object[] locals = {MIXIN, "java/lang/Object", Type.getType(CIR).getInternalName(), "test/Key", "test/Value", Opcodes.LONG};
        mv.visitLabel(start);
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitJumpInsn(Opcodes.IFNULL, orNull);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitJumpInsn(Opcodes.GOTO, join);
        mv.visitLabel(orNull);
        mv.visitFrame(Opcodes.F_FULL, locals.length, locals, 1, new Object[] {"test/Key"});
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitLabel(join);
        mv.visitFrame(Opcodes.F_FULL, locals.length, locals, 2, new Object[] {"test/Key", "test/Value"});
        mv.visitVarInsn(Opcodes.LLOAD, 5);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, SINK, "take", take, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitLabel(end);
        mv.visitLocalVariable("this", "L" + MIXIN + ";", null, start, end, 0);
        mv.visitLocalVariable("instance", "Ljava/lang/Object;", null, start, end, 1);
        mv.visitLocalVariable("cir", CIR, null, start, end, 2);
        mv.visitLocalVariable("key", KEY, null, start, end, 3);
        mv.visitLocalVariable("value", VALUE, null, start, end, 4);
        mv.visitLocalVariable("number", "J", null, start, end, 5);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassWriter mixinClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(HOST));
        targets.visitEnd();
        mixin.visitEnd();
        return cw;
    }

    /** An {@code @Inject} on the counter read of {@code selector} that captures locals, with an ordinal when not negative. */
    private static void inject(MethodVisitor mv, String selector, int ordinal) {
        AnnotationVisitor inject = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, selector);
        methods.visitEnd();
        AnnotationVisitor points = inject.visitArray("at");
        AnnotationVisitor at = points.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "FIELD");
        at.visit("target", POINT);
        if (ordinal >= 0) at.visit("ordinal", ordinal);
        at.visitEnd();
        points.visitEnd();
        inject.visitEnum("locals", "Lorg/spongepowered/asm/mixin/injection/callback/LocalCapture;", "CAPTURE_FAILSOFT");
        inject.visitEnd();
    }

    /** The sink the branching mixin calls: it keeps the key, the value and the number it was last given. */
    private static byte[] sink() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SINK, null, "java/lang/Object", null);
        int field = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
        cw.visitField(field, "key", "Ljava/lang/Object;", null, null).visitEnd();
        cw.visitField(field, "value", "Ljava/lang/Object;", null, null).visitEnd();
        cw.visitField(field, "number", "J", null, null).visitEnd();
        MethodVisitor take = cw.visitMethod(field, "take", "(" + KEY + VALUE + "J)V", null, null);
        take.visitCode();
        take.visitVarInsn(Opcodes.ALOAD, 0);
        take.visitFieldInsn(Opcodes.PUTSTATIC, SINK, "key", "Ljava/lang/Object;");
        take.visitVarInsn(Opcodes.ALOAD, 1);
        take.visitFieldInsn(Opcodes.PUTSTATIC, SINK, "value", "Ljava/lang/Object;");
        take.visitVarInsn(Opcodes.LLOAD, 2);
        take.visitFieldInsn(Opcodes.PUTSTATIC, SINK, "number", "J");
        take.visitInsn(Opcodes.RETURN);
        take.visitMaxs(0, 0);
        take.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An empty public class with a public no-argument constructor. */
    private static byte[] plainClass(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A class loader of its own that defines {@code classes}, so the JVM verifies each one as it links. */
    private static ClassLoader load(Map<String, byte[]> classes) {
        return new ClassLoader(MixinCapturedLocalOrderTest.class.getClassLoader()) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name.replace('.', '/'));
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }

    // ---- small helpers -----------------------------------------------------------------------

    private static RetromodTransformer freshTransformer() throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    private static byte[] readEntry(Path jar, String className) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile()); InputStream in = zip.getInputStream(zip.getEntry(className + ".class"))) {
            return in.readAllBytes();
        }
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String desc) {
        if (annotations == null) return null;
        return annotations.stream().filter(a -> a.desc.equals(desc)).findFirst().orElse(null);
    }

    private static Object value(AnnotationNode annotation, String key) {
        if (annotation == null || annotation.values == null) return null;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }
}
