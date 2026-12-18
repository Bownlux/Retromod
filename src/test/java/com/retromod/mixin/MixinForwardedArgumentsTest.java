/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A wrapped or redirected call that gained parameters hands them on through the old handler, or the handler stays as it was. */
class MixinForwardedArgumentsTest {

    private static final String FOG = "net/minecraft/test/Fog";
    private static final String LEAD = "net/minecraft/test/Lead";
    private static final String PASS = "net/minecraft/test/Pass";
    private static final String DRAW = "net/minecraft/test/Draw";
    private static final String DROPS = "net/minecraft/test/Drops";
    private static final String OUTER = "net/minecraft/test/Outer";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String OPERATION_DESC = "L" + OPERATION + ";";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String AT = "Lorg/spongepowered/asm/mixin/injection/At;";
    private static final String WRAP_OPERATION = "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;";
    private static final String WRAP_WITH_CONDITION = "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;";
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";

    // 26.3's setupFog took no boss flag; 26.4's takes it last (Bobby's sky fog hook).
    private static final String OLD_FOG = "(Ljava/lang/String;IF)Ljava/lang/Object;";
    private static final String NEW_FOG = "(Ljava/lang/String;IFZ)Ljava/lang/Object;";

    @TempDir
    Path tempDir;

    private AutomaticMixinTranslator translator;

    @BeforeEach
    void indexHost() throws Exception {
        Path jar = tempDir.resolve("host.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> host : hostClasses().entrySet()) {
                out.putNextEntry(new JarEntry(host.getKey() + ".class"));
                out.write(host.getValue());
                out.closeEntry();
            }
        }
        FuzzyMethodResolver resolver = new FuzzyMethodResolver();
        resolver.indexJar(jar);
        assertTrue(resolver.isIndexed(), "the stand-in host jar must be indexed");
        translator = new AutomaticMixinTranslator(resolver, name -> null);
    }

    @Test
    @DisplayName("A @WrapOperation on a call that gained a trailing parameter passes it to Operation.call")
    void wrapOperationPassesTheAddedTrailingArgument() throws Exception {
        byte[] input = mixin("FogMixin", WRAP_OPERATION, "L" + FOG + ";setupFog" + OLD_FOG,
                "(L" + FOG + ";Ljava/lang/String;IF" + OPERATION_DESC + ")Ljava/lang/Object;", handler -> {
                    handler.visitVarInsn(Opcodes.ALOAD, 5);
                    newArray(handler, 4);
                    store(handler, 0, Opcodes.ALOAD, 1, null);
                    store(handler, 1, Opcodes.ALOAD, 2, null);
                    store(handler, 2, Opcodes.ILOAD, 3, "java/lang/Integer");
                    store(handler, 3, Opcodes.FLOAD, 4, "java/lang/Float");
                    callOperation(handler);
                    handler.visitInsn(Opcodes.ARETURN);
                });

        byte[] output = translator.translate(input);

        MethodNode handler = handler(output);
        assertEquals("L" + FOG + ";setupFog" + NEW_FOG, atTarget(handler, WRAP_OPERATION));
        assertEquals("(L" + FOG + ";Ljava/lang/String;IFZ" + OPERATION_DESC + ")Ljava/lang/Object;", handler.desc,
                "the boss flag lands after the call's arguments and before the Operation");
        StandIns standIns = new StandIns(Map.of("test.mixin.FogMixin", output));
        Object fog = standIns.instance(FOG);
        List<Object[]> calls = new ArrayList<>();
        Object result = standIns.invoke("test.mixin.FogMixin", fog, "sky", 32, 0.5f, true, standIns.recordingOperation(calls));
        assertEquals("called", result);
        assertEquals(1, calls.size());
        assertArrayEquals(new Object[]{fog, "sky", 32, 0.5f, true}, calls.get(0),
                "Operation.call must receive all seven of 26.4's arguments, the boss flag last");
    }

    @Test
    @DisplayName("A leading addition moves the old arguments one index along in the Operation.call array")
    void wrapOperationShiftsArgumentsAfterALeadingAddition() throws Exception {
        byte[] input = mixin("LeadMixin", WRAP_OPERATION, "L" + LEAD + ";combine(Ljava/lang/String;)Ljava/lang/String;",
                "(L" + LEAD + ";Ljava/lang/String;" + OPERATION_DESC + ")Ljava/lang/String;", handler -> {
                    handler.visitVarInsn(Opcodes.ALOAD, 3);
                    newArray(handler, 2);
                    store(handler, 0, Opcodes.ALOAD, 1, null);
                    store(handler, 1, Opcodes.ALOAD, 2, null);
                    callOperation(handler);
                    handler.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/String");
                    handler.visitInsn(Opcodes.ARETURN);
                });

        byte[] output = translator.translate(input);

        MethodNode handler = handler(output);
        assertEquals("L" + LEAD + ";combine(JLjava/lang/String;)Ljava/lang/String;", atTarget(handler, WRAP_OPERATION));
        assertEquals("(L" + LEAD + ";JLjava/lang/String;" + OPERATION_DESC + ")Ljava/lang/String;", handler.desc);
        StandIns standIns = new StandIns(Map.of("test.mixin.LeadMixin", output));
        Object lead = standIns.instance(LEAD);
        List<Object[]> calls = new ArrayList<>();
        standIns.invoke("test.mixin.LeadMixin", lead, 42L, "text", standIns.recordingOperation(calls));
        assertArrayEquals(new Object[]{lead, 42L, "text"}, calls.get(0),
                "the new long goes in at index 1 and the old String moves to index 2");
    }

    @Test
    @DisplayName("A @Redirect's own call of the old method takes the added argument between the old ones")
    void redirectPassesTheAddedArgumentToItsOwnCall() throws Exception {
        byte[] input = mixin("PassMixin", REDIRECT, "L" + PASS + ";call(ILjava/lang/String;)I",
                "(L" + PASS + ";ILjava/lang/String;)I", handler -> {
                    handler.visitVarInsn(Opcodes.ALOAD, 1);
                    handler.visitVarInsn(Opcodes.ILOAD, 2);
                    handler.visitVarInsn(Opcodes.ALOAD, 3);
                    handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PASS, "call", "(ILjava/lang/String;)I", false);
                    handler.visitInsn(Opcodes.IRETURN);
                });

        byte[] output = translator.translate(input);

        MethodNode handler = handler(output);
        assertEquals("L" + PASS + ";call(IJLjava/lang/String;)I", atTarget(handler, REDIRECT));
        assertEquals("(L" + PASS + ";IJLjava/lang/String;)I", handler.desc);
        StandIns standIns = new StandIns(Map.of("test.mixin.PassMixin", output));
        Object result = standIns.invoke("test.mixin.PassMixin", standIns.instance(PASS), 1, 2L, "abc");
        assertEquals(321, result, "the pass-through call must reach the host's new method with 1, 2 and \"abc\"");
    }

    @Test
    @DisplayName("A pass-through a class pass already moved to the new call with null takes the handler's real argument")
    void redirectPassesItsArgumentInsteadOfTheAppendedNull() throws Exception {
        // Carpet's explosion drop redirect after LegacyOverrides264Adapter: spawnAfterBreak gained the breaking entity.
        byte[] input = mixin("DropsMixin", REDIRECT, "L" + DROPS + ";spawn(Ljava/lang/String;)Ljava/lang/String;",
                "(L" + DROPS + ";Ljava/lang/String;)Ljava/lang/String;", handler -> {
                    handler.visitVarInsn(Opcodes.ALOAD, 1);
                    handler.visitVarInsn(Opcodes.ALOAD, 2);
                    handler.visitInsn(Opcodes.ACONST_NULL);
                    handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, DROPS, "spawn",
                            "(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;", false);
                    handler.visitInsn(Opcodes.ARETURN);
                });

        byte[] output = translator.translate(input);

        assertEquals("(L" + DROPS + ";Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;", handler(output).desc);
        StandIns standIns = new StandIns(Map.of("test.mixin.DropsMixin", output));
        assertEquals("xp:creeper", standIns.invoke("test.mixin.DropsMixin", standIns.instance(DROPS), "xp:", "creeper"),
                "the entity the game passed reaches the call, not null");
    }

    @Test
    @DisplayName("A @WrapOperation that hands its Operation to a helper keeps its old point and layout")
    void wrapOperationHandingItsOperationAwayIsDeclined() {
        byte[] input = mixin("EscapeMixin", WRAP_OPERATION, "L" + FOG + ";setupFog" + OLD_FOG,
                "(L" + FOG + ";Ljava/lang/String;IF" + OPERATION_DESC + ")Ljava/lang/Object;", handler -> {
                    handler.visitVarInsn(Opcodes.ALOAD, 5);
                    handler.visitMethodInsn(Opcodes.INVOKESTATIC, "test/mixin/Helper", "run",
                            "(" + OPERATION_DESC + ")Ljava/lang/Object;", false);
                    handler.visitInsn(Opcodes.ARETURN);
                });

        byte[] output = translator.translate(input);

        MethodNode handler = handler(output);
        assertEquals("L" + FOG + ";setupFog" + OLD_FOG, atTarget(handler, WRAP_OPERATION),
                "the helper would call the Operation with the old count, so the point must find nothing instead");
        assertEquals("(L" + FOG + ";Ljava/lang/String;IF" + OPERATION_DESC + ")Ljava/lang/Object;", handler.desc);
    }

    @Test
    @DisplayName("A @WrapOperation that keeps its argument array in a local keeps its old point and layout")
    void wrapOperationWithAStoredArrayIsDeclined() {
        byte[] input = mixin("StoredMixin", WRAP_OPERATION, "L" + FOG + ";setupFog" + OLD_FOG,
                "(L" + FOG + ";Ljava/lang/String;IF" + OPERATION_DESC + ")Ljava/lang/Object;", handler -> {
                    newArray(handler, 4);
                    store(handler, 0, Opcodes.ALOAD, 1, null);
                    store(handler, 1, Opcodes.ALOAD, 2, null);
                    store(handler, 2, Opcodes.ILOAD, 3, "java/lang/Integer");
                    store(handler, 3, Opcodes.FLOAD, 4, "java/lang/Float");
                    handler.visitVarInsn(Opcodes.ASTORE, 6);
                    handler.visitVarInsn(Opcodes.ALOAD, 5);
                    handler.visitVarInsn(Opcodes.ALOAD, 6);
                    callOperation(handler);
                    handler.visitInsn(Opcodes.ARETURN);
                });

        byte[] output = translator.translate(input);

        assertEquals("L" + FOG + ";setupFog" + OLD_FOG, atTarget(handler(output), WRAP_OPERATION));
    }

    @Test
    @DisplayName("A @WrapWithCondition handler gains the added argument, which MixinExtras passes on itself")
    void wrapWithConditionGainsTheAddedArgument() {
        byte[] input = mixin("DrawMixin", WRAP_WITH_CONDITION, "L" + DRAW + ";draw(Ljava/lang/String;)V",
                "(L" + DRAW + ";Ljava/lang/String;)Z", handler -> {
                    handler.visitInsn(Opcodes.ICONST_1);
                    handler.visitInsn(Opcodes.IRETURN);
                });

        byte[] output = translator.translate(input);

        MethodNode handler = handler(output);
        assertEquals("L" + DRAW + ";draw(Ljava/lang/String;Z)V", atTarget(handler, WRAP_WITH_CONDITION));
        assertEquals("(L" + DRAW + ";Ljava/lang/String;Z)Z", handler.desc);
    }

    @Test
    @DisplayName("A @WrapWithCondition handler that calls a host method by a descriptor the host lacks keeps its old point")
    void wrapWithConditionCallingAChangedHostMethodIsDeclined() {
        // Draw.width gained an int on the host; the name survives, so only a descriptor check sees the call would throw.
        byte[] input = mixin("WidthMixin", WRAP_WITH_CONDITION, "L" + DRAW + ";draw(Ljava/lang/String;)V",
                "(L" + DRAW + ";Ljava/lang/String;)Z", handler -> {
                    handler.visitVarInsn(Opcodes.ALOAD, 1);
                    handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, DRAW, "width", "()I", false);
                    handler.visitInsn(Opcodes.POP);
                    handler.visitInsn(Opcodes.ICONST_1);
                    handler.visitInsn(Opcodes.IRETURN);
                });

        byte[] output = translator.translate(input);

        MethodNode handler = handler(output);
        assertEquals("L" + DRAW + ";draw(Ljava/lang/String;)V", atTarget(handler, WRAP_WITH_CONDITION),
                "the handler found nothing before, and running it now would throw NoSuchMethodError on every draw");
        assertEquals("(L" + DRAW + ";Ljava/lang/String;)Z", handler.desc);
    }

    @Test
    @DisplayName("On a host that still has the old call, nothing changes")
    void oldCallOnTheHostLeavesTheHandlerAlone() {
        byte[] input = mixin("KeptMixin", WRAP_OPERATION, "L" + PASS + ";kept(I)I",
                "(L" + PASS + ";I" + OPERATION_DESC + ")I", handler -> {
                    handler.visitInsn(Opcodes.ICONST_0);
                    handler.visitInsn(Opcodes.IRETURN);
                });

        assertArrayEquals(input, translator.translate(input));
    }

    @Test
    @DisplayName("The curated ServerLevel addition reaches Operation.call of an old @WrapOperation too")
    void curatedWrapOperationDriftPassesTheServerLevel() throws Exception {
        String phantom = "net/minecraft/world/entity/monster/Phantom";
        String entity = "net/minecraft/world/entity/Entity";
        byte[] input = mixin("PhantomMixin", WRAP_OPERATION, "L" + phantom + ";doHurtTarget(L" + entity + ";)Z",
                "(L" + phantom + ";L" + entity + ";" + OPERATION_DESC + ")Z", handler -> {
                    handler.visitVarInsn(Opcodes.ALOAD, 3);
                    newArray(handler, 2);
                    store(handler, 0, Opcodes.ALOAD, 1, null);
                    store(handler, 1, Opcodes.ALOAD, 2, null);
                    callOperation(handler);
                    handler.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Boolean");
                    handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false);
                    handler.visitInsn(Opcodes.IRETURN);
                });
        ClassNode node = new ClassNode();
        new ClassReader(input).accept(node, 0);
        MethodNode handler = handlerOf(node);

        List<MixinHandlerResignature.RedirectDrift> drifts = MixinHandlerResignature.detectRedirectDrift(node.name, handler);
        assertEquals(1, drifts.size());
        assertTrue(drifts.get(0).apply());
        ClassWriter writer = new com.retromod.util.SafeClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(writer);

        StandIns standIns = new StandIns(Map.of("test.mixin.PhantomMixin", writer.toByteArray()));
        Object mob = standIns.instance(phantom);
        Object level = standIns.instance("net/minecraft/server/level/ServerLevel");
        Object target = standIns.instance(entity);
        List<Object[]> calls = new ArrayList<>();
        standIns.invoke("test.mixin.PhantomMixin", mob, level, target, standIns.recordingOperation(calls, Boolean.TRUE));
        assertArrayEquals(new Object[]{mob, level, target}, calls.get(0));
    }

    // ---- fixtures ----

    /** The host's methods: the new shapes only, as on 26.4. */
    private static Map<String, byte[]> hostClasses() {
        Map<String, byte[]> classes = new HashMap<>();
        classes.put(FOG, hostClass(FOG, writer -> stubMethod(writer, "setupFog", NEW_FOG)));
        classes.put(LEAD, hostClass(LEAD, writer -> stubMethod(writer, "combine", "(JLjava/lang/String;)Ljava/lang/String;")));
        classes.put(DRAW, hostClass(DRAW, writer -> {
            stubMethod(writer, "draw", "(Ljava/lang/String;Z)V");
            stubMethod(writer, "width", "(I)I");
        }));
        classes.put(OUTER, hostClass(OUTER, writer -> stubMethod(writer, "run", "()V")));
        classes.put(DROPS, hostClass(DROPS, writer -> {
            // spawn(s, o) answers s followed by o, so the test can see which value arrived.
            MethodVisitor spawn = writer.visitMethod(Opcodes.ACC_PUBLIC, "spawn", "(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/String;",
                    null, null);
            spawn.visitCode();
            spawn.visitVarInsn(Opcodes.ALOAD, 1);
            spawn.visitVarInsn(Opcodes.ALOAD, 2);
            spawn.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/String", "valueOf", "(Ljava/lang/Object;)Ljava/lang/String;", false);
            spawn.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
            spawn.visitInsn(Opcodes.ARETURN);
            spawn.visitMaxs(0, 0);
            spawn.visitEnd();
        }));
        classes.put(PASS, hostClass(PASS, writer -> {
            stubMethod(writer, "kept", "(I)I");
            // call(i, j, s) answers i + 10 * j + 100 * s.length(), so the test can see each argument arrived.
            MethodVisitor call = writer.visitMethod(Opcodes.ACC_PUBLIC, "call", "(IJLjava/lang/String;)I", null, null);
            call.visitCode();
            call.visitVarInsn(Opcodes.ILOAD, 1);
            call.visitVarInsn(Opcodes.LLOAD, 2);
            call.visitInsn(Opcodes.L2I);
            call.visitIntInsn(Opcodes.BIPUSH, 10);
            call.visitInsn(Opcodes.IMUL);
            call.visitInsn(Opcodes.IADD);
            call.visitVarInsn(Opcodes.ALOAD, 4);
            call.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "length", "()I", false);
            call.visitIntInsn(Opcodes.BIPUSH, 100);
            call.visitInsn(Opcodes.IMUL);
            call.visitInsn(Opcodes.IADD);
            call.visitInsn(Opcodes.IRETURN);
            call.visitMaxs(0, 0);
            call.visitEnd();
        }));
        return classes;
    }

    private static byte[] hostClass(String name, Consumer<ClassWriter> methods) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        constructor(writer);
        methods.accept(writer);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void stubMethod(ClassWriter writer, String name, String desc) {
        MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, name, desc, null, null);
        method.visitCode();
        method.visitTypeInsn(Opcodes.NEW, "java/lang/UnsupportedOperationException");
        method.visitInsn(Opcodes.DUP);
        method.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/UnsupportedOperationException", "<init>", "()V", false);
        method.visitInsn(Opcodes.ATHROW);
        method.visitMaxs(0, 0);
        method.visitEnd();
    }

    private static void constructor(ClassWriter writer) {
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
    }

    /** A mixin into {@code Outer.run} with one handler, named {@code handler}, at an INVOKE point. */
    private static byte[] mixin(String name, String injector, String target, String handlerDesc, Consumer<MethodVisitor> body) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "test/mixin/" + name, null, "java/lang/Object", null);
        AnnotationVisitor mixin = writer.visitAnnotation(MIXIN, false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(OUTER));
        targets.visitEnd();
        mixin.visitEnd();
        constructor(writer);
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE, "handler", handlerDesc, null, null);
        AnnotationVisitor injection = handler.visitAnnotation(injector, false);
        AnnotationVisitor methods = injection.visitArray("method");
        methods.visit(null, "run()V");
        methods.visitEnd();
        AnnotationVisitor ats = injection.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, AT);
        at.visit("value", "INVOKE");
        at.visit("target", target);
        at.visitEnd();
        ats.visitEnd();
        injection.visitEnd();
        handler.visitCode();
        body.accept(handler);
        handler.visitMaxs(0, 0);
        handler.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void newArray(MethodVisitor handler, int size) {
        handler.visitInsn(Opcodes.ICONST_0 + size);
        handler.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
    }

    /** {@code dup; index; load; [box]; aastore}, the way javac fills a varargs array. */
    private static void store(MethodVisitor handler, int index, int load, int slot, String box) {
        handler.visitInsn(Opcodes.DUP);
        handler.visitInsn(Opcodes.ICONST_0 + index);
        handler.visitVarInsn(load, slot);
        if (box != null) {
            String primitive = Type.getType(load == Opcodes.FLOAD ? "F" : "I").getDescriptor();
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, box, "valueOf", "(" + primitive + ")L" + box + ";", false);
        }
        handler.visitInsn(Opcodes.AASTORE);
    }

    private static void callOperation(MethodVisitor handler) {
        handler.visitMethodInsn(Opcodes.INVOKEINTERFACE, OPERATION, "call", "([Ljava/lang/Object;)Ljava/lang/Object;", true);
    }

    private static MethodNode handler(byte[] mixin) {
        ClassNode node = new ClassNode();
        new ClassReader(mixin).accept(node, 0);
        return handlerOf(node);
    }

    private static MethodNode handlerOf(ClassNode node) {
        return node.methods.stream().filter(method -> method.name.equals("handler")).findFirst().orElseThrow();
    }

    private static String atTarget(MethodNode handler, String injector) {
        AnnotationNode injection = handler.invisibleAnnotations.stream()
                .filter(annotation -> annotation.desc.equals(injector)).findFirst().orElseThrow();
        for (int i = 0; i + 1 < injection.values.size(); i += 2) {
            if (!"at".equals(injection.values.get(i))) continue;
            Object value = injection.values.get(i + 1);
            AnnotationNode at = value instanceof List<?> list ? (AnnotationNode) list.get(0) : (AnnotationNode) value;
            for (int j = 0; j + 1 < at.values.size(); j += 2) {
                if ("target".equals(at.values.get(j))) return (String) at.values.get(j + 1);
            }
        }
        throw new AssertionError("no @At target on " + handler.name);
    }

    /** Loads a rewritten mixin with stand-ins for the game classes it names and MixinExtras' Operation. */
    private static final class StandIns extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        StandIns(Map<String, byte[]> mixins) {
            super(MixinForwardedArgumentsTest.class.getClassLoader());
            classes.putAll(mixins);
            for (Map.Entry<String, byte[]> host : hostClasses().entrySet()) {
                classes.put(host.getKey().replace('/', '.'), host.getValue());
            }
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            byte[] bytes = classes.get(name);
            if (bytes == null && name.equals(OPERATION.replace('/', '.'))) bytes = operationInterface();
            if (bytes == null && name.startsWith("net.minecraft.")) bytes = hostClass(name.replace('.', '/'), writer -> {});
            if (bytes == null) throw new ClassNotFoundException(name);
            return defineClass(name, bytes, 0, bytes.length);
        }

        Object instance(String internalName) throws Exception {
            return loadClass(internalName.replace('/', '.')).getConstructor().newInstance();
        }

        Object recordingOperation(List<Object[]> calls) throws Exception {
            return recordingOperation(calls, "called");
        }

        Object recordingOperation(List<Object[]> calls, Object answer) throws Exception {
            Class<?> operation = loadClass(OPERATION.replace('/', '.'));
            return Proxy.newProxyInstance(this, new Class<?>[]{operation}, (proxy, method, args) -> {
                calls.add((Object[]) args[0]);
                return answer;
            });
        }

        Object invoke(String mixinClass, Object... args) throws Exception {
            Class<?> mixin = loadClass(mixinClass);
            Method handler = null;
            for (Method method : mixin.getDeclaredMethods()) if (method.getName().equals("handler")) handler = method;
            handler.setAccessible(true);
            return handler.invoke(mixin.getConstructor().newInstance(), args);
        }

        private static byte[] operationInterface() {
            ClassWriter writer = new ClassWriter(0);
            writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT, OPERATION, null,
                    "java/lang/Object", null);
            writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_VARARGS, "call",
                    "([Ljava/lang/Object;)Ljava/lang/Object;", null, null).visitEnd();
            writer.visitEnd();
            return writer.toByteArray();
        }
    }
}
