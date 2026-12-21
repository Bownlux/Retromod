/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.CliHarness;
import com.retromod.loaderapi.LoaderApiFixtures;
import com.retromod.loaderapi.LoaderApiTestSupport;
import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import com.retromod.loaderapi.fabric.v26.synth.HostSamSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.CheckClassAdapter;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Batch S3: a mod built for 26.3 keeps its screen, HUD and level render callbacks on 26.4, which reshaped them. */
class NewerModCallbacksTest {

    private static final String API = "net/fabricmc/fabric/api/client/";
    private static final String SCREEN_EVENTS = API + "screen/v1/ScreenEvents$";
    private static final String HUD_ELEMENT = API + "rendering/v1/hud/HudElement";
    private static final String LEVEL = API + "rendering/v1/level/";
    private static final String GRAPHICS = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String SCREEN_EVENT = "(Lnet/minecraft/client/gui/screens/Screen;" + GRAPHICS + "IIF)V";
    private static final String HUD_DRAW = "(" + GRAPHICS + "Lnet/minecraft/client/DeltaTracker;)V";
    private static final String LEVEL_CONTEXT = "L" + LEVEL + "LevelRenderContext;";
    private static final String TERRAIN_CONTEXT = "L" + LEVEL + "LevelTerrainRenderContext;";
    private static final String RECORDER = "fixture/Recorder";

    /** {fixture, interface, method, 26.3 descriptor}: the screen and HUD callbacks a 26.3 mod writes. */
    private static final String[][] GUI_CALLBACKS = {
        {"HudLambda", HUD_ELEMENT, "extractRenderState", HUD_DRAW},
        {"BeforeExtractLambda", SCREEN_EVENTS + "BeforeExtract", "beforeExtract", SCREEN_EVENT},
        {"AfterExtractLambda", SCREEN_EVENTS + "AfterExtract", "afterExtract", SCREEN_EVENT},
        {"AfterBackgroundLambda", SCREEN_EVENTS + "AfterBackground", "afterBackground", SCREEN_EVENT},
        {"AfterForegroundLambda", SCREEN_EVENTS + "AfterForeground", "afterForeground", SCREEN_EVENT},
    };

    /** {fixture, callback, method, 26.3 context, 26.4 context}: the level render callbacks a 26.3 mod writes. */
    private static final String[][] LEVEL_CALLBACKS = {
        {"StartMain", "StartMain", "startMain", TERRAIN_CONTEXT, "LevelRenderPassRenderContext"},
        {"EndMain", "EndMain", "endMain", LEVEL_CONTEXT, "LevelRenderPassRenderContext"},
        {"AfterTranslucentFeatures", "AfterTranslucentFeatures", "afterTranslucentFeatures", LEVEL_CONTEXT,
            "LevelTranslucentRenderContext"},
        {"CollectSubmits", "CollectSubmits", "collectSubmits", LEVEL_CONTEXT, "LevelSubmitContext"},
    };

    private AutoCloseable runtime;
    private String savedHost;

    @TempDir
    Path dir;

    @AfterEach
    void tearDown() throws Exception {
        if (runtime != null) runtime.close();
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        if (savedHost != null) RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @Test
    @DisplayName("On 26.4 a 26.3 mod's HUD elements and screen extract callbacks draw, as lambdas, classes and typed calls")
    void guiCallbacksDrawOn264() throws Exception {
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        for (String[] callback : GUI_CALLBACKS) {
            fixtures.put("fixture/s3/" + callback[0], lambda("fixture/s3/" + callback[0], callback[1], callback[2],
                    callback[3], false));
        }
        fixtures.put("fixture/s3/HudClass", implementor("fixture/s3/HudClass", HUD_ELEMENT, "extractRenderState", HUD_DRAW));
        fixtures.put("fixture/s3/BeforeExtractClass", implementor("fixture/s3/BeforeExtractClass",
                SCREEN_EVENTS + "BeforeExtract", "beforeExtract", SCREEN_EVENT));
        fixtures.put("fixture/s3/AfterForegroundClass", implementor("fixture/s3/AfterForegroundClass",
                SCREEN_EVENTS + "AfterForeground", "afterForeground", SCREEN_EVENT));
        fixtures.put("fixture/s3/HudCall", typedCall("fixture/s3/HudCall", HUD_ELEMENT, "extractRenderState", HUD_DRAW));
        fixtures.put("fixture/s3/AfterBackgroundCall", typedCall("fixture/s3/AfterBackgroundCall",
                SCREEN_EVENTS + "AfterBackground", "afterBackground", SCREEN_EVENT));
        Map<String, byte[]> translated = translate("s3gui", fixtures, "26.4");
        assertEquals(List.of(), linkProblems(translated, HostSurface.forHost("26.4")));

        List<String> problems = new ArrayList<>();
        try (FakeHost fake = FakeHost.start("26.4")) {
            ClassLoader mod = fake.defineMod(translated);
            List<?> events = (List<?>) fake.type("fixture.Recorder").getField("EVENTS").get(null);
            Object screen = fake.type("net.minecraft.client.gui.screens.Screen").getConstructor(String.class)
                    .newInstance("title");
            Object graphics = fake.type("net.minecraft.client.gui.GuiGraphicsExtractor").getConstructor(String.class)
                    .newInstance("frame");
            Map<String, Object> instances = new LinkedHashMap<>();
            for (String name : List.of("HudLambda", "BeforeExtractLambda", "AfterExtractLambda", "AfterBackgroundLambda",
                    "AfterForegroundLambda", "HudClass", "BeforeExtractClass", "AfterForegroundClass")) {
                instances.put(name, instanceOf(Class.forName("fixture.s3." + name, true, mod)));
            }
            instances.forEach((name, instance) -> {
                // 26.4 calls the screen events with the screen and graphics, and HUD elements with the graphics alone.
                boolean hud = name.startsWith("Hud");
                String expected = "fixture/s3/" + name + (hud ? "" : " 7 9 0.75");
                events.clear();
                try {
                    if (hud) hostCall(instance, "extractRenderState", graphics);
                    else hostCall(instance, hostMethod(name), screen, graphics);
                } catch (ReflectiveOperationException e) {
                    problems.add(name + ": " + (e instanceof InvocationTargetException ite ? ite.getCause() : e));
                }
                if (!events.contains(expected)) problems.add(name + ": 26.4's call ran " + events + ", not " + expected);
            });

            // A mod's own call of the 26.3 method reaches the element or callback through the host shape.
            events.clear();
            Object tracker = fake.type("net.minecraft.client.DeltaTracker").getField("ZERO").get(null);
            staticCall(Class.forName("fixture.s3.HudCall", true, mod), instances.get("HudLambda"), graphics, tracker);
            staticCall(Class.forName("fixture.s3.AfterBackgroundCall", true, mod), instances.get("AfterBackgroundLambda"),
                    screen, graphics, 1, 2, 3f);
            assertEquals(List.of("fixture/s3/HudLambda", "fixture/s3/AfterBackgroundLambda 7 9 0.75"), events);
        }
        assertEquals(List.of(), problems);
    }

    @Test
    @DisplayName("On 26.4 a 26.3 mod's level render callbacks get their phase's context and read the old context's members")
    void levelCallbacksRunOn264() throws Exception {
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        for (String[] callback : LEVEL_CALLBACKS) {
            String type = LEVEL + "LevelRenderEvents$" + callback[1];
            fixtures.put("fixture/s3/" + callback[0], lambda("fixture/s3/" + callback[0], type, callback[2],
                    "(" + callback[3] + ")V", true));
        }
        fixtures.put("fixture/s3/EndMainClass", implementor("fixture/s3/EndMainClass", LEVEL + "LevelRenderEvents$EndMain",
                "endMain", "(" + LEVEL_CONTEXT + ")V"));
        fixtures.put("fixture/s3/EndMainCall", typedCall("fixture/s3/EndMainCall", LEVEL + "LevelRenderEvents$EndMain",
                "endMain", "(" + LEVEL_CONTEXT + ")V"));
        Map<String, byte[]> translated = translate("s3level", fixtures, "26.4");
        assertEquals(List.of(), linkProblems(translated, HostSurface.forHost("26.4")));

        List<String> problems = new ArrayList<>();
        try (FakeHost fake = FakeHost.start("26.4")) {
            ClassLoader mod = fake.defineMod(translated);
            List<?> events = (List<?>) fake.type("fixture.Recorder").getField("EVENTS").get(null);
            Object context = fake.type("fixture.FakeLevelContext").getConstructor().newInstance();
            List<String[]> runs = new ArrayList<>(List.of(LEVEL_CALLBACKS));
            runs.add(new String[]{"EndMainClass", "EndMain", "endMain", LEVEL_CONTEXT, "LevelRenderPassRenderContext"});
            for (String[] run : runs) {
                String name = run[0];
                Object instance = instanceOf(Class.forName("fixture.s3." + name, true, mod));
                events.clear();
                try {
                    // 26.4 calls its own method, which takes the phase's context.
                    String binary = LEVEL.replace('/', '.');
                    Method host = fake.type(binary + "LevelRenderEvents$" + run[1])
                            .getMethod(run[2], fake.type(binary + run[4]));
                    host.invoke(instance, context);
                } catch (ReflectiveOperationException e) {
                    problems.add(name + ": " + (e instanceof InvocationTargetException ite ? ite.getCause() : e));
                }
                // The body reads the sections, and the pose stack where the 26.3 context had one.
                String expected = "fixture/s3/" + name + " sections" + (name.equals("StartMain") ? "" : " pose");
                if (!events.contains(expected)) problems.add(name + ": the host call ran " + events + ", not " + expected);
            }
            events.clear();
            staticCall(Class.forName("fixture.s3.EndMainCall", true, mod),
                    instanceOf(Class.forName("fixture.s3.EndMain", true, mod)), context);
            if (!events.contains("fixture/s3/EndMain sections pose")) problems.add("the typed call ran " + events);
        }
        assertEquals(List.of(), problems);
    }

    @Test
    @DisplayName("Hosts before 26.4 keep the 26.x callbacks as they are: no level specs and no alias names")
    void olderHostsKeepTheirCallbacks() {
        for (String host : List.of("26.1", "26.2", "26.3")) {
            assertTrue(LevelRenderRows.specs(host).isEmpty(), host);
            for (HostSamSpec spec : ScreenRows.hostTypes(host)) assertTrue(spec.aliases().isEmpty(), host + " " + spec);
        }
        assertEquals(7, LevelRenderRows.specs("26.4").size());
    }

    @Test
    @DisplayName("Every 26.4 level callback the typed call helper calls is on the 26.4 surface, and gone from 26.3")
    void levelHelperMembersExistOn264() throws Exception {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (java.lang.reflect.Field field : Class.forName(LevelRenderRows.HELPER.replace('/', '.')).getDeclaredFields()) {
            if (field.getType() != HostLink.Member.class) continue;
            field.setAccessible(true);
            HostLink.Member member = (HostLink.Member) field.get(null);
            checked++;
            if (HostSurface.forLine("26.4").member(member.owner(), member.name(), member.desc())
                    != HostSurface.Presence.PRESENT) {
                missing.add(member.owner() + "." + member.name() + member.desc());
            }
            // The rows start at 26.4 because 26.3 passed these callbacks other contexts.
            assertEquals(HostSurface.Presence.MISSING, HostSurface.forLine("26.3").member(member.owner(), member.name(),
                    member.desc()), member.toString());
        }
        assertEquals(7, checked);
        assertEquals(List.of(), missing);
    }

    // ---- Translation ---------------------------------------------------------------------------

    /** The fixtures as a mod built for 26.3, translated through the CLI for {@code host}. */
    private Map<String, byte[]> translate(String id, Map<String, byte[]> classes, String host) throws Exception {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        if (runtime == null) runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
        entries.put("fabric.mod.json", ("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0\","
                + "\"environment\":\"client\",\"depends\":{\"minecraft\":\"26.3\",\"fabric-api\":\"*\"}}")
                .getBytes(StandardCharsets.UTF_8));
        classes.forEach((name, bytes) -> entries.put(name + ".class", bytes));
        Path input = dir.resolve(id + ".jar");
        Files.write(input, LoaderApiFixtures.jar(entries));
        Path output = dir.resolve(id + "-" + host + ".jar");
        CliHarness.transform(input, output, host);
        Map<String, byte[]> translated = new HashMap<>();
        try (JarFile file = new JarFile(output.toFile())) {
            for (var it = file.entries(); it.hasMoreElements(); ) {
                var entry = it.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                translated.put(entry.getName().substring(0, entry.getName().length() - 6),
                        file.getInputStream(entry).readAllBytes());
            }
        }
        return translated;
    }

    /** Verifier errors and Fabric API members the host lacks, in every class of the translated jar. */
    private static List<String> linkProblems(Map<String, byte[]> classes, HostSurface surface) {
        List<String> problems = new ArrayList<>();
        classes.forEach((name, bytes) -> {
            try {
                new ClassReader(bytes).accept(new CheckClassAdapter(new ClassWriter(0), true), 0);
            } catch (RuntimeException e) {
                problems.add(name + ": does not verify: " + e.getMessage());
                return;
            }
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, 0);
            for (String iface : node.interfaces) {
                if (iface.startsWith("net/fabricmc/fabric/") && !surface.hasClass(iface)) {
                    problems.add(name + ": implements " + iface + ", which the host lacks");
                }
            }
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call && call.owner.startsWith("net/fabricmc/fabric/")
                            && surface.member(call.owner, call.name, call.desc) == HostSurface.Presence.MISSING) {
                        problems.add(name + ": calls " + call.owner + "." + call.name + call.desc + ", which the host lacks");
                    }
                }
            }
        });
        return problems;
    }

    // ---- Running on the fake host -------------------------------------------------------------------

    private static String hostMethod(String fixture) {
        String event = fixture.replace("Lambda", "").replace("Class", "");
        return Character.toLowerCase(event.charAt(0)) + event.substring(1);
    }

    private static Object instanceOf(Class<?> type) throws ReflectiveOperationException {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals("make") && method.getParameterCount() == 0) return method.invoke(null);
        }
        return type.getConstructor().newInstance();
    }

    /** Calls the public method {@code name} that takes {@code args.length} arguments, as the host would. */
    private static void hostCall(Object instance, String name, Object... args) throws ReflectiveOperationException {
        for (Method method : instance.getClass().getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == args.length
                    && accepts(method, args)) {
                method.invoke(instance, args);
                return;
            }
        }
        throw new NoSuchMethodException(instance.getClass().getName() + "." + name + " with " + args.length + " arguments");
    }

    private static boolean accepts(Method method, Object[] args) {
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < args.length; i++) {
            if (!types[i].isPrimitive() && !types[i].isInstance(args[i])) return false;
        }
        return true;
    }

    private static void staticCall(Class<?> type, Object... args) throws ReflectiveOperationException {
        type.getDeclaredMethods()[0].invoke(null, args);
    }

    // ---- Fixtures ---------------------------------------------------------------------------------

    /** A static {@code make()} returning a lambda of {@code iface} whose body notes what it received. */
    private static byte[] lambda(String className, String iface, String sam, String desc, boolean readsContext) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object", null);
        MethodVisitor make = LoaderApiFixtures.method(cw, "make", "()L" + iface + ";");
        LoaderApiFixtures.lambda(make, iface, sam, desc, className, "body");
        LoaderApiFixtures.end(make, Opcodes.ARETURN);
        MethodVisitor body = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                "body", desc, null, null);
        body.visitCode();
        note(body, className, Type.getArgumentTypes(desc), 0, readsContext);
        LoaderApiFixtures.end(body, Opcodes.RETURN);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A class implementing {@code iface} with its 26.3 method, which notes what it received. */
    private static byte[] implementor(String className, String iface, String sam, String desc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object",
                new String[]{iface});
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        LoaderApiFixtures.end(init, Opcodes.RETURN);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, sam, desc, null, null);
        mv.visitCode();
        note(mv, className, Type.getArgumentTypes(desc), 1, iface.startsWith(LEVEL));
        LoaderApiFixtures.end(mv, Opcodes.RETURN);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A static {@code call(receiver, args...)} making one call of {@code iface.sam(desc)}. */
    private static byte[] typedCall(String className, String iface, String sam, String desc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object", null);
        Type[] args = Type.getArgumentTypes(desc);
        List<Type> own = new ArrayList<>(List.of(Type.getObjectType(iface)));
        own.addAll(List.of(args));
        MethodVisitor mv = LoaderApiFixtures.method(cw, "call", Type.getMethodDescriptor(Type.VOID_TYPE,
                own.toArray(Type[]::new)));
        int slot = 0;
        for (Type type : own) {
            mv.visitVarInsn(type.getOpcode(Opcodes.ILOAD), slot);
            slot += type.getSize();
        }
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, iface, sam, desc, true);
        LoaderApiFixtures.end(mv, Opcodes.RETURN);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * {@code Recorder.note(className + each primitive argument)}. A level body also reads the 26.3 context's
     * sections, and its pose stack where that context had one, and notes each it got.
     */
    private static void note(MethodVisitor mv, String className, Type[] args, int firstSlot, boolean readsContext) {
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn(className);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false);
        int slot = firstSlot;
        for (Type arg : args) {
            if (arg.getSort() != Type.OBJECT) {
                mv.visitLdcInsn(" ");
                append(mv, "Ljava/lang/String;");
                mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD), slot);
                append(mv, arg.getDescriptor());
            }
            slot += arg.getSize();
        }
        if (readsContext) {
            String context = args[0].getInternalName();
            boolean levelContext = context.endsWith("/LevelRenderContext");
            mv.visitLdcInsn(" ");
            append(mv, "Ljava/lang/String;");
            mv.visitVarInsn(Opcodes.ALOAD, firstSlot);
            mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, context, "sectionsToRender",
                    "()Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;", true);
            append(mv, "Ljava/lang/Object;");
            if (levelContext) {
                mv.visitLdcInsn(" ");
                append(mv, "Ljava/lang/String;");
                mv.visitVarInsn(Opcodes.ALOAD, firstSlot);
                mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, context, "poseStack", "()Lcom/mojang/blaze3d/vertex/PoseStack;",
                        true);
                // A pose stack that arrives is noted by name, so a null fails the check.
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Objects", "requireNonNull",
                        "(Ljava/lang/Object;)Ljava/lang/Object;", false);
                mv.visitInsn(Opcodes.POP);
                mv.visitLdcInsn("pose");
                append(mv, "Ljava/lang/String;");
            }
        }
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, RECORDER, "note", "(Ljava/lang/String;)V", false);
    }

    private static void append(MethodVisitor mv, String desc) {
        String param = desc.length() == 1 ? desc : desc.equals("Ljava/lang/String;") ? desc : "Ljava/lang/Object;";
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                "(" + param + ")Ljava/lang/StringBuilder;", false);
    }
}
