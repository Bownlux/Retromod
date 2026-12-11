/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.loaderapi.LoaderApiTestSupport;
import com.retromod.loaderapi.coverage.LoaderApiCoverage;
import com.retromod.loaderapi.coverage.LoaderApiCoverage.StatusRow;
import com.retromod.loaderapi.fabric.v26.HostSurface;
import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.util.CheckClassAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Batches S2, M1 and W1, written as old mods compiled them, link on each 26.x host and run on the fake one. */
class ScreenWorldRowsTest {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String SCREEN = "net/minecraft/class_437";
    private static final String RECORDER = "fixture/Recorder";
    private static final Pattern INTERMEDIARY = Pattern.compile("(class|method|field)_\\d+");
    private static final Set<String> BATCHES = Set.of("S2", "M1", "W1");
    /** Old members called with INVOKESTATIC; every other method row is an instance call. */
    private static final Set<String> STATIC_MEMBERS = Set.of(API + "client/screenhandler/v1/ScreenRegistry.register",
            API + "screenhandler/v1/ScreenHandlerRegistry.registerSimple",
            API + "screenhandler/v1/ScreenHandlerRegistry.registerExtended",
            API + "client/rendering/v1/SpecialGuiElementRegistry.register",
            API + "client/rendering/v1/PictureInPictureRendererRegistry.register",
            API + "client/rendering/v1/WorldRenderContext.getInstance");
    /** Old owners that are classes; every other old owner is an interface. */
    private static final Set<String> CLASS_OWNERS = Set.of(API + "client/screenhandler/v1/ScreenRegistry",
            API + "screenhandler/v1/ScreenHandlerRegistry", API + "screenhandler/v1/ExtendedScreenHandlerType",
            API + "client/rendering/v1/SpecialGuiElementRegistry", API + "client/rendering/v1/PictureInPictureRendererRegistry",
            API + "client/rendering/v1/WorldRenderEvents", API + "client/rendering/v1/world/WorldRenderEvents",
            API + "client/rendering/v1/DimensionRenderingRegistry");

    /** How the host passes an old callback's arguments, and what the old body must see. */
    enum Reading {
        CLICK("DDI", "1.5 2.5 1"),
        DRAG("DDIDD", "1.5 2.5 1 3.0 4.0"),
        SCROLL("DDDD", "1.5 2.5 3.0 4.0"),
        KEY("III", "65 30 2");

        final String oldArgs;
        final String seen;

        Reading(String oldArgs, String seen) {
            this.oldArgs = oldArgs;
            this.seen = seen;
        }
    }

    /** One old screen input callback: its type, method, reading, result, and whether the host passes a consumed flag. */
    record Callback(String type, String sam, Reading reading, char result, boolean consumedFlag) {
        String iface() {
            return API + "client/screen/v1/" + type;
        }

        String oldDesc() {
            return "(L" + SCREEN + ";" + reading.oldArgs + ")" + result;
        }
    }

    static final List<Callback> CALLBACKS = List.of(
            new Callback("ScreenMouseEvents$AllowMouseClick", "allowMouseClick", Reading.CLICK, 'Z', false),
            new Callback("ScreenMouseEvents$BeforeMouseClick", "beforeMouseClick", Reading.CLICK, 'V', false),
            new Callback("ScreenMouseEvents$AfterMouseClick", "afterMouseClick", Reading.CLICK, 'V', true),
            new Callback("ScreenMouseEvents$AllowMouseRelease", "allowMouseRelease", Reading.CLICK, 'Z', false),
            new Callback("ScreenMouseEvents$BeforeMouseRelease", "beforeMouseRelease", Reading.CLICK, 'V', false),
            new Callback("ScreenMouseEvents$AfterMouseRelease", "afterMouseRelease", Reading.CLICK, 'V', true),
            new Callback("ScreenMouseEvents$AllowMouseDrag", "allowMouseDrag", Reading.DRAG, 'Z', false),
            new Callback("ScreenMouseEvents$BeforeMouseDrag", "beforeMouseDrag", Reading.DRAG, 'V', false),
            new Callback("ScreenMouseEvents$AfterMouseDrag", "afterMouseDrag", Reading.DRAG, 'V', true),
            new Callback("ScreenMouseEvents$AfterMouseScroll", "afterMouseScroll", Reading.SCROLL, 'V', true),
            new Callback("ScreenKeyboardEvents$AllowKeyPress", "allowKeyPress", Reading.KEY, 'Z', false),
            new Callback("ScreenKeyboardEvents$BeforeKeyPress", "beforeKeyPress", Reading.KEY, 'V', false),
            new Callback("ScreenKeyboardEvents$AfterKeyPress", "afterKeyPress", Reading.KEY, 'V', false),
            new Callback("ScreenKeyboardEvents$AllowKeyRelease", "allowKeyRelease", Reading.KEY, 'Z', false),
            new Callback("ScreenKeyboardEvents$BeforeKeyRelease", "beforeKeyRelease", Reading.KEY, 'V', false),
            new Callback("ScreenKeyboardEvents$AfterKeyRelease", "afterKeyRelease", Reading.KEY, 'V', false));

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private AutoCloseable runtime;
    private String savedHost;

    @AfterEach
    void tearDown() throws Exception {
        if (runtime != null) runtime.close();
        transformer.clearRedirectsForTesting();
        if (savedHost != null) RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Every old screen mouse and keyboard callback, as a lambda, a class, a sub-interface or a typed call, sees its old arguments")
    void everyCallbackShapeLinksAndRuns(String host) throws Exception {
        prepare(host);
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        Map<String, Callback> implementations = new LinkedHashMap<>();
        Map<String, String> typedCalls = new LinkedHashMap<>();
        int n = 0;
        for (Callback callback : CALLBACKS) {
            String name = "fixture/s2/Callback" + (n++);
            fixtures.put(name + "Override", override(name + "Override", callback.iface(), callback.sam(), callback.oldDesc()));
            fixtures.put(name + "Lambda", lambda(name + "Lambda", callback.iface(), callback.sam(), callback.oldDesc()));
            fixtures.put(name + "Sub", subInterface(name + "Sub", callback.iface()));
            fixtures.put(name + "SubLambda", lambda(name + "SubLambda", name + "Sub", callback.sam(), callback.oldDesc()));
            fixtures.put(name + "Call", invoke(name + "Call", callback.iface(), callback.sam(), callback.oldDesc(),
                    Opcodes.INVOKEINTERFACE, true));
            for (String kind : List.of("Override", "Lambda", "SubLambda")) {
                implementations.put(name + kind, callback);
                typedCalls.put(name + kind, name + "Call");
            }
        }
        Map<String, byte[]> translated = translate(fixtures);
        List<String> problems = new ArrayList<>();
        HostSurface surface = HostSurface.forHost(host);
        translated.forEach((name, bytes) -> problems.addAll(check(name, bytes, surface)));

        Map<String, byte[]> all = new HashMap<>(transformer.getSyntheticClasses());
        all.putAll(translated);
        try (FakeHost fake = FakeHost.start(host)) {
            ClassLoader mod = fake.defineMod(all);
            List<?> events = (List<?>) fake.type("fixture.Recorder").getField("EVENTS").get(null);
            Object screen = fake.type("net.minecraft.client.gui.screens.Screen").getConstructor(String.class)
                    .newInstance("title");
            for (Map.Entry<String, Callback> entry : implementations.entrySet()) {
                String name = entry.getKey();
                Callback callback = entry.getValue();
                try {
                    Object instance = instanceOf(Class.forName(name.replace('/', '.'), true, mod));
                    // The host calls its own method with its event objects; the old body must see the old arguments.
                    events.clear();
                    callHost(fake, instance, callback, screen);
                    String expected = name + " " + callback.reading().seen;
                    if (!events.contains(expected)) problems.add(name + ": the host call ran " + events + ", not " + expected);
                    // A mod's own typed call goes through the helper and back through the host method.
                    String call = typedCalls.get(name);
                    events.clear();
                    callTyped(Class.forName(call.replace('/', '.'), true, mod), instance, screen, callback);
                    if (!events.contains(expected)) problems.add(call + " on " + name + ": the typed call ran " + events);
                } catch (InvocationTargetException e) {
                    problems.add(name + ": " + e.getCause());
                } catch (ReflectiveOperationException | LinkageError e) {
                    problems.add(name + ": " + e);
                }
            }
        }
        assertEquals(List.of(), problems, "on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3", "26.4"})
    @DisplayName("Every S2, M1 and W1 row the runtime declares translates to verifiable code that links on the host")
    void everyRowLinksOnTheHost(String host) throws Exception {
        prepare(host);
        Set<RedirectKey> declared = new HashSet<>();
        LoaderApiRuntime.ledgers(transformer).forEach(ledger -> declared.addAll(ledger.declared()));
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        int n = 0;
        int owned = 0;
        for (StatusRow row : rows()) {
            if (!owns(declared, row) || "<init>".equals(row.name())) continue;
            if (row.marks().getOrDefault("26.3", "").equals("impossible")) continue;
            owned++;
            String name = "fixture/rows/Row" + (n++);
            switch (row.kind()) {
                case "C" -> fixtures.put(name, typeUse(name, row.owner()));
                case "F" -> fixtures.put(name, fieldRead(name, row.owner(), row.name(), row.oldDescriptor()));
                default -> {
                    boolean isStatic = STATIC_MEMBERS.contains(row.owner() + "." + row.name());
                    fixtures.put(name, invoke(name, row.owner(), row.name(), row.oldDescriptor(),
                            isStatic ? Opcodes.INVOKESTATIC : CLASS_OWNERS.contains(row.owner())
                                    ? Opcodes.INVOKEVIRTUAL : Opcodes.INVOKEINTERFACE,
                            !CLASS_OWNERS.contains(row.owner())));
                }
            }
        }
        List<String> problems = new ArrayList<>();
        HostSurface surface = HostSurface.forHost(host);
        translate(fixtures).forEach((name, bytes) -> problems.addAll(check(name, bytes, surface)));
        assertEquals(List.of(), problems, "on " + host);
        assertEquals(true, owned >= 40, "the runtime lost most of its S2, M1 and W1 rows on " + host + ": " + owned);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.3", "26.4"})
    @DisplayName("The shapes Retromod's Minecraft side serves for M1 and W1 still link: the buffer menu type, its provider, the old outline and last events and the context getters")
    void shimServedShapesLink(String host) throws Exception {
        prepare(host);
        String type = API + "screenhandler/v1/ExtendedScreenHandlerType";
        String factory = type + "$ExtendedFactory";
        String buffer = "(ILnet/minecraft/class_1661;Lnet/minecraft/class_2540;)Lnet/minecraft/class_1703;";
        String events = API + "client/rendering/v1/WorldRenderEvents";
        String context = "L" + API + "client/rendering/v1/WorldRenderContext;";
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        fixtures.put("fixture/shim/NewMenuType", construct("fixture/shim/NewMenuType", type, "(L" + factory + ";)V"));
        fixtures.put("fixture/shim/BufferFactory", lambda("fixture/shim/BufferFactory", factory, "create", buffer));
        fixtures.put("fixture/shim/Provider", override("fixture/shim/Provider", API + "screenhandler/v1/ExtendedScreenHandlerFactory",
                "writeScreenOpeningData", "(Lnet/minecraft/class_3222;Lnet/minecraft/class_2540;)V"));
        fixtures.put("fixture/shim/Outline", fieldRead("fixture/shim/Outline", events, "BEFORE_BLOCK_OUTLINE",
                "Lnet/fabricmc/fabric/api/event/Event;"));
        fixtures.put("fixture/shim/OutlineLambda", lambda("fixture/shim/OutlineLambda", events + "$BeforeBlockOutline",
                "beforeBlockOutline", "(" + context + "Lnet/minecraft/class_239;)Z"));
        fixtures.put("fixture/shim/Last", fieldRead("fixture/shim/Last", events, "LAST", "Lnet/fabricmc/fabric/api/event/Event;"));
        fixtures.put("fixture/shim/LastLambda", lambda("fixture/shim/LastLambda", events + "$Last", "onLast", "(" + context + ")V"));
        fixtures.put("fixture/shim/Consumers", invoke("fixture/shim/Consumers", API + "client/rendering/v1/WorldRenderContext",
                "consumers", "()Lnet/minecraft/class_4597;", Opcodes.INVOKEINTERFACE, true));
        // 26.4 removed LevelRenderContext, so the old pose stack and level renderer getters reach the submit context.
        fixtures.put("fixture/shim/MatrixStack", invoke("fixture/shim/MatrixStack", API + "client/rendering/v1/WorldRenderContext",
                "matrixStack", "()Lnet/minecraft/class_4587;", Opcodes.INVOKEINTERFACE, true));
        fixtures.put("fixture/shim/WorldRenderer", invoke("fixture/shim/WorldRenderer", API + "client/rendering/v1/WorldRenderContext",
                "worldRenderer", "()Lnet/minecraft/class_761;", Opcodes.INVOKEINTERFACE, true));
        List<String> problems = new ArrayList<>();
        HostSurface surface = HostSurface.forHost(host);
        Map<String, byte[]> translated = translate(fixtures);
        translated.forEach((name, bytes) -> problems.addAll(check(name, bytes, surface)));
        // The old constructor goes to the generated factory that adds the buffer codec.
        if (!calls(translated.get("fixture/shim/NewMenuType")).contains("com/retromod/generated/LegacyMenuTypes.create")) {
            problems.add("new ExtendedScreenHandlerType(factory) did not reach the generated menu type factory");
        }
        String levelContext = API + "client/rendering/v1/level/" + (host.equals("26.4") ? "LevelSubmitContext" : "LevelRenderContext");
        if (!calls(translated.get("fixture/shim/MatrixStack")).contains(levelContext + ".poseStack")) {
            problems.add("matrixStack() did not reach " + levelContext + ".poseStack: " + calls(translated.get("fixture/shim/MatrixStack")));
        }
        if (!calls(translated.get("fixture/shim/WorldRenderer")).contains(levelContext + ".levelRenderer")) {
            problems.add("worldRenderer() did not reach " + levelContext + ".levelRenderer: "
                    + calls(translated.get("fixture/shim/WorldRenderer")));
        }
        assertEquals(List.of(), problems, "on " + host);
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.4"})
    @DisplayName("A 1.21.6 HUD element, as a lambda or a class, draws when 26.4 calls its one-argument extract")
    void oldHudElementDrawsOn264(String host) throws Exception {
        prepare(host);
        String element = API + "client/rendering/v1/hud/HudElement";
        String render = "(Lnet/minecraft/class_332;Lnet/minecraft/class_9779;)V";
        Map<String, byte[]> fixtures = new LinkedHashMap<>();
        fixtures.put("fixture/hud/Lambda", lambda("fixture/hud/Lambda", element, "render", render));
        fixtures.put("fixture/hud/Override", override("fixture/hud/Override", element, "render", render));
        fixtures.put("fixture/hud/Call", invoke("fixture/hud/Call", element, "render", render, Opcodes.INVOKEINTERFACE, true));
        Map<String, byte[]> translated = translate(fixtures);
        List<String> problems = new ArrayList<>();
        HostSurface surface = HostSurface.forHost(host);
        translated.forEach((name, bytes) -> problems.addAll(check(name, bytes, surface)));

        Map<String, byte[]> all = new HashMap<>(transformer.getSyntheticClasses());
        all.putAll(translated);
        try (FakeHost fake = FakeHost.start(host)) {
            ClassLoader mod = fake.defineMod(all);
            List<?> events = (List<?>) fake.type("fixture.Recorder").getField("EVENTS").get(null);
            Object graphics = fake.type("net.minecraft.client.gui.GuiGraphicsExtractor").getConstructor(String.class)
                    .newInstance("frame");
            for (String name : List.of("fixture/hud/Lambda", "fixture/hud/Override")) {
                Object instance = instanceOf(Class.forName(name.replace('/', '.'), true, mod));
                events.clear();
                // 26.4 calls the element with the graphics alone; the old method gets the graphics' delta tracker.
                instance.getClass().getMethod("extractRenderState", graphics.getClass()).invoke(instance, graphics);
                if (!events.contains(name)) problems.add(name + ": did not draw when 26.4 called it, saw " + events);
            }
        }
        assertEquals(List.of(), problems, "on " + host);
    }

    // ---- Setup ------------------------------------------------------------------------------

    private void prepare(String host) {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = host;
        transformer.clearRedirectsForTesting();
        runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
        RetromodPreLaunch.registerShimsForTransform(host);
        LoaderApiRuntime.prepare(transformer, new LoaderApiContext("fabric", host,
                LoaderApiContext.TransformPath.TEST, null));
    }

    private Map<String, byte[]> translate(Map<String, byte[]> fixtures) {
        Map<String, byte[]> translated = new LinkedHashMap<>();
        // Every transform path reads the jar's own classes, so a subtype's hierarchy is known.
        try (var jar = transformer.pushJarClassBytesProvider(fixtures::get)) {
            fixtures.forEach((name, bytes) -> translated.put(name, transformer.transformClass(bytes, name)));
        }
        return translated;
    }

    private static List<StatusRow> rows() throws IOException {
        List<StatusRow> rows = new ArrayList<>();
        for (StatusRow row : LoaderApiCoverage.readStatus(Path.of("docs-dev/loader-api/fabric-26x-status.tsv"))) {
            if (BATCHES.contains(row.batch())) rows.add(row);
        }
        return rows;
    }

    private static boolean owns(Set<RedirectKey> declared, StatusRow row) {
        return declared.contains(RedirectKey.type(row.owner()))
                || declared.contains(RedirectKey.field(row.owner(), row.name()))
                || declared.stream().anyMatch(key -> key.kind() == RedirectKey.Kind.METHOD
                        && key.owner().equals(row.owner()) && key.name().equals(row.name()));
    }

    // ---- Calling on the fake host ------------------------------------------------------------

    private static Object instanceOf(Class<?> type) throws ReflectiveOperationException {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals("make") && method.getParameterCount() == 0) return method.invoke(null);
        }
        return type.getConstructor().newInstance();
    }

    /** Calls the host's own method of {@code callback} on {@code instance}, with the host's event objects. */
    private static void callHost(FakeHost fake, Object instance, Callback callback, Object screen) throws Exception {
        Class<?> host = fake.type(callback.iface().replace('/', '.'));
        List<Object> args = new ArrayList<>(List.of(screen));
        switch (callback.reading()) {
            case CLICK -> args.add(mouseEvent(fake));
            case DRAG -> args.addAll(List.of(mouseEvent(fake), 3.0, 4.0));
            case SCROLL -> args.addAll(List.of(1.5, 2.5, 3.0, 4.0));
            case KEY -> args.add(keyEvent(fake));
        }
        if (callback.consumedFlag()) args.add(false);
        for (Method method : host.getMethods()) {
            if (method.getName().equals(callback.sam()) && method.getParameterCount() == args.size()) {
                method.invoke(instance, args.toArray());
                return;
            }
        }
        throw new NoSuchMethodException(callback.iface() + "." + callback.sam());
    }

    private static Object keyEvent(FakeHost fake) throws Exception {
        Class<?> type = fake.type("net.minecraft.client.input.KeyEvent");
        // 26.4 key events also say whether the press repeats.
        if (type.getConstructors()[0].getParameterCount() == 4) {
            return type.getConstructor(int.class, int.class, int.class, boolean.class).newInstance(65, 30, 2, false);
        }
        return type.getConstructor(int.class, int.class, int.class).newInstance(65, 30, 2);
    }

    private static Object mouseEvent(FakeHost fake) throws Exception {
        Class<?> info = fake.type("net.minecraft.client.input.MouseButtonInfo");
        Object button = info.getConstructor(int.class, int.class).newInstance(1, 0);
        return fake.type("net.minecraft.client.input.MouseButtonEvent").getConstructor(double.class, double.class, info)
                .newInstance(1.5, 2.5, button);
    }

    /** Runs the fixture's typed call of the old method on {@code instance}, with the old arguments. */
    private static void callTyped(Class<?> call, Object instance, Object screen, Callback callback) throws Exception {
        Method method = call.getDeclaredMethods()[0];
        List<Object> args = new ArrayList<>(List.of(instance, screen));
        switch (callback.reading()) {
            case CLICK -> args.addAll(List.of(1.5, 2.5, 1));
            case DRAG -> args.addAll(List.of(1.5, 2.5, 1, 3.0, 4.0));
            case SCROLL -> args.addAll(List.of(1.5, 2.5, 3.0, 4.0));
            case KEY -> args.addAll(List.of(65, 30, 2));
        }
        method.invoke(null, args.toArray());
    }

    // ---- Fixtures -----------------------------------------------------------------------------

    /** A class implementing {@code iface} whose old method notes its class name and primitive arguments. */
    private static byte[] override(String className, String iface, String sam, String desc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object",
                new String[]{iface});
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, sam, desc, null, null);
        mv.visitCode();
        noteArguments(mv, className, Type.getArgumentTypes(desc), 1);
        returnZero(mv, Type.getReturnType(desc));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A static {@code make()} returning a lambda of {@code iface} whose body notes its class name and arguments. */
    private static byte[] lambda(String className, String iface, String sam, String samDesc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "()L" + iface + ";",
                null, null);
        mv.visitCode();
        Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory",
                "metafactory", "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;"
                + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;"
                + "Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;", false);
        mv.visitInvokeDynamicInsn(sam, "()L" + iface + ";", metafactory, Type.getType(samDesc),
                new Handle(Opcodes.H_INVOKESTATIC, className, "body", samDesc, false), Type.getType(samDesc));
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        MethodVisitor body = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC,
                "body", samDesc, null, null);
        body.visitCode();
        noteArguments(body, className, Type.getArgumentTypes(samDesc), 0);
        returnZero(body, Type.getReturnType(samDesc));
        body.visitMaxs(0, 0);
        body.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code Recorder.note(className + " " + each primitive argument)}; references are left out. */
    private static void noteArguments(MethodVisitor mv, String className, Type[] args, int firstSlot) {
        mv.visitTypeInsn(Opcodes.NEW, "java/lang/StringBuilder");
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn(className);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/StringBuilder", "<init>", "(Ljava/lang/String;)V", false);
        int slot = firstSlot;
        for (Type arg : args) {
            if (arg.getSort() != Type.OBJECT && arg.getSort() != Type.ARRAY) {
                mv.visitLdcInsn(" ");
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(Ljava/lang/String;)Ljava/lang/StringBuilder;", false);
                mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD), slot);
                String appended = arg.getSort() == Type.BOOLEAN ? "Z" : arg.getSort() == Type.DOUBLE ? "D"
                        : arg.getSort() == Type.FLOAT ? "F" : arg.getSort() == Type.LONG ? "J" : "I";
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "append",
                        "(" + appended + ")Ljava/lang/StringBuilder;", false);
            }
            slot += arg.getSize();
        }
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StringBuilder", "toString", "()Ljava/lang/String;", false);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, RECORDER, "note", "(Ljava/lang/String;)V", false);
    }

    private static byte[] subInterface(String className, String iface) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, className, null,
                "java/lang/Object", new String[]{iface});
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A static {@code call} whose parameters feed one call to {@code owner.name(desc)}. */
    private static byte[] invoke(String className, String owner, String name, String desc, int opcode,
            boolean isInterface) {
        List<Type> own = new ArrayList<>();
        if (opcode != Opcodes.INVOKESTATIC) own.add(Type.getObjectType(owner));
        own.addAll(List.of(Type.getArgumentTypes(desc)));
        Type result = Type.getReturnType(desc);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "call",
                Type.getMethodDescriptor(result, own.toArray(Type[]::new)), null, null);
        mv.visitCode();
        int slot = 0;
        for (Type type : own) {
            mv.visitVarInsn(type.getOpcode(Opcodes.ILOAD), slot);
            slot += type.getSize();
        }
        mv.visitMethodInsn(opcode, owner, name, desc, isInterface);
        mv.visitInsn(result.getOpcode(Opcodes.IRETURN));
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A static {@code make(arg)} that builds {@code new type(arg)}. */
    private static byte[] construct(String className, String type, String ctorDesc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object", null);
        Type arg = Type.getArgumentTypes(ctorDesc)[0];
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make",
                "(" + arg.getDescriptor() + ")L" + type + ";", null, null);
        mv.visitCode();
        mv.visitTypeInsn(Opcodes.NEW, type);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, type, "<init>", ctorDesc, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] fieldRead(String className, String owner, String name, String desc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "read", "()" + desc, null, null);
        mv.visitCode();
        mv.visitFieldInsn(Opcodes.GETSTATIC, owner, name, desc);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A field, a parameter and a checkcast of {@code type}. */
    private static byte[] typeUse(String className, String type) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, className, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "value", "L" + type + ";", null, null).visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "cast",
                "(Ljava/lang/Object;)L" + type + ";", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitTypeInsn(Opcodes.CHECKCAST, type);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void returnZero(MethodVisitor mv, Type type) {
        switch (type.getSort()) {
            case Type.VOID -> mv.visitInsn(Opcodes.RETURN);
            case Type.OBJECT, Type.ARRAY -> {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ARETURN);
            }
            default -> {
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitInsn(Opcodes.IRETURN);
            }
        }
    }

    // ---- Checks -------------------------------------------------------------------------------

    private static Set<String> calls(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        Set<String> calls = new HashSet<>();
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) calls.add(call.owner + "." + call.name);
            }
        }
        return calls;
    }

    /** Problems with one translated class: verifier errors, stale names and members the host or Retromod lacks. */
    private List<String> check(String name, byte[] out, HostSurface surface) {
        List<String> problems = new ArrayList<>();
        try {
            new ClassReader(out).accept(new CheckClassAdapter(new ClassWriter(0), true), 0);
        } catch (RuntimeException e) {
            problems.add(name + ": does not verify: " + e.getMessage());
            return problems;
        }
        ClassNode node = new ClassNode();
        new ClassReader(out).accept(node, 0);
        Set<String> types = new HashSet<>(node.interfaces);
        for (MethodNode method : node.methods) {
            types.addAll(typesOf(Type.getMethodType(method.desc)));
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    types.add(call.owner);
                    String missing = missingMember(call.owner, call.name, call.desc, surface);
                    if (missing != null) problems.add(name + ": " + missing);
                } else if (insn instanceof FieldInsnNode field) {
                    types.add(field.owner);
                    if (field.owner.startsWith("net/fabricmc/fabric/")
                            && surface.member(field.owner, field.name, field.desc) == HostSurface.Presence.MISSING) {
                        problems.add(name + ": reads " + field.owner + "." + field.name + ", which the host lacks");
                    }
                } else if (insn instanceof TypeInsnNode type) {
                    types.addAll(typesOf(Type.getObjectType(type.desc)));
                } else if (insn instanceof InvokeDynamicInsnNode indy) {
                    types.addAll(typesOf(Type.getMethodType(indy.desc)));
                }
            }
        }
        for (String type : types) {
            if (INTERMEDIARY.matcher(type).find()) problems.add(name + ": keeps intermediary " + type);
            if (type.startsWith("net/fabricmc/fabric/") && !surface.hasClass(type)) {
                problems.add(name + ": names " + type + ", which the host lacks");
            }
            if (type.startsWith("com/retromod/") && classNode(type) == null) {
                problems.add(name + ": names " + type + ", which Retromod does not ship");
            }
        }
        return problems;
    }

    private static Set<String> typesOf(Type type) {
        Set<String> types = new HashSet<>();
        switch (type.getSort()) {
            case Type.OBJECT -> types.add(type.getInternalName());
            case Type.ARRAY -> types.addAll(typesOf(type.getElementType()));
            case Type.METHOD -> {
                types.addAll(typesOf(type.getReturnType()));
                for (Type arg : type.getArgumentTypes()) types.addAll(typesOf(arg));
            }
            default -> { }
        }
        return types;
    }

    private String missingMember(String owner, String name, String desc, HostSurface surface) {
        if (owner.startsWith("net/fabricmc/fabric/")) {
            return surface.member(owner, name, desc) == HostSurface.Presence.MISSING
                    ? "calls " + owner + "." + name + desc + ", which the host lacks" : null;
        }
        if (owner.startsWith("com/retromod/")) {
            ClassNode node = classNode(owner);
            boolean found = node != null && node.methods.stream()
                    .anyMatch(method -> method.name.equals(name) && method.desc.equals(desc));
            return found ? null : "calls " + owner + "." + name + desc + ", which Retromod does not ship";
        }
        return null;
    }

    private ClassNode classNode(String type) {
        byte[] synthetic = transformer.getSyntheticClasses().get(type);
        try (InputStream in = synthetic != null ? new java.io.ByteArrayInputStream(synthetic)
                : getClass().getClassLoader().getResourceAsStream(type + ".class")) {
            if (in == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
            return node;
        } catch (IOException e) {
            return null;
        }
    }
}
