/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.loaderapi.LoaderApiContext;
import com.retromod.loaderapi.LoaderApiRuntime;
import com.retromod.loaderapi.LoaderApiTestSupport;
import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old sleep callbacks that answer with an InteractionResult run on 26.x hosts, whose Fabric API wants an EventResult, with or without the loader API runtime. */
class SleepEventsBridgeTest {

    private static final String EVENTS = "net/fabricmc/fabric/api/entity/event/v1/EntitySleepEvents";
    private static final String ALLOW_BED = EVENTS + "$AllowBed";
    private static final String NEARBY_MONSTERS = EVENTS + "$AllowNearbyMonsters";
    private static final String SLEEP_TIME = EVENTS + "$AllowSleepTime";
    private static final String SLEEP_TIME_EVENTS = "com/retromod/legacyapi/fabric/entity/LegacySleepTimeEvents";
    private static final String EVENT = "net/fabricmc/fabric/api/event/Event";
    private static final String OLD_RESULT = "Lnet/minecraft/class_1269;";
    private static final String BED_DESC = "(Lnet/minecraft/class_1309;Lnet/minecraft/class_2338;Lnet/minecraft/class_2680;Z)"
            + OLD_RESULT;
    private static final String MONSTER_DESC = "(Lnet/minecraft/class_1657;Lnet/minecraft/class_2338;Z)" + OLD_RESULT;
    private static final String MOD = "fixture/sleep/OldSleepMod";
    private static final String HANDLER = "fixture/sleep/OldBedHandler";

    /** Each old answer and the host answer it must become. */
    private static final Map<String, String> ANSWERS = new LinkedHashMap<>();

    static {
        ANSWERS.put("SUCCESS", "ALLOW");
        ANSWERS.put("CONSUME", "ALLOW");
        ANSWERS.put("FAIL", "DENY");
        ANSWERS.put("PASS", "PASS");
        ANSWERS.put("TRY_WITH_EMPTY_HAND", "PASS");
    }

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private AutoCloseable runtime;
    private String savedHost;

    @AfterEach
    void tearDown() throws Exception {
        if (runtime != null) runtime.close();
        transformer.clearRedirectsForTesting();
        if (savedHost != null) RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @ParameterizedTest(name = "on {0}, runtime {1}")
    @CsvSource({"26.1, false", "26.3, false", "26.3, true"})
    @DisplayName("An old ALLOW_BED lambda answers the host: PASS passes, FAIL denies, and a consumed action allows")
    void oldBedLambdaAnswersTheHost(String host, boolean runtimeOn) throws Exception {
        // Release builds run with the loader API runtime off, and a sleeping villager asks this callback every tick.
        Map<String, byte[]> mod = translate(host, runtimeOn);
        try (FakeHost fake = FakeHost.start()) {
            Class<?> type = Class.forName(MOD.replace('/', '.'), true, fake.defineMod(mod));
            type.getMethod("registerLambdas").invoke(null);
            for (Map.Entry<String, String> answer : ANSWERS.entrySet()) {
                type.getField("answer").set(null, fake.type("net.minecraft.world.InteractionResult")
                        .getField(answer.getKey()).get(null));
                assertEquals(answer.getValue(), hostBed(fake), answer.getKey() + " from an old bed lambda on " + host);
                assertEquals(answer.getValue(), hostMonsters(fake), answer.getKey() + " from an old monster lambda on " + host);
                assertEquals(answer.getValue(), rebuiltSleepTime(fake, type), answer.getKey() + " from an old sleep time lambda on " + host);
            }
        }
    }

    @ParameterizedTest(name = "on {0}, runtime {1}")
    @CsvSource({"26.1, false", "26.4, false", "26.4, true"})
    @DisplayName("An old sleep time callback refuses sleep through the host's ALLOW_SLEEPING, and cannot allow what the bed rule refuses")
    void oldSleepTimeCallbackRefusesThroughTheHost(String host, boolean runtimeOn) throws Exception {
        Map<String, byte[]> mod = translate(host, runtimeOn);
        assertTrue(mod.containsKey(SLEEP_TIME_EVENTS), "the rebuilt event ships on " + host);
        try (FakeHost fake = FakeHost.start()) {
            Class<?> type = Class.forName(MOD.replace('/', '.'), true, fake.defineMod(mod));
            type.getMethod("registerLambdas").invoke(null);
            Class<?> results = fake.type("net.minecraft.world.InteractionResult");
            Object player = entity(fake, "net.minecraft.world.entity.player.Player");

            type.getField("answer").set(null, results.getField("FAIL").get(null));
            assertEquals("block.minecraft.bed.no_sleep", String.valueOf(sleepProblemMessage(fake, player)),
                    "FAIL refuses with vanilla's sleep time message on " + host);
            type.getField("answer").set(null, results.getField("PASS").get(null));
            assertEquals(null, sleepProblemMessage(fake, player), "PASS leaves the decision to the bed rule");
            // The bed rule refuses now; an old SUCCESS cannot change that, and the host keeps its own answer.
            Object level = player.getClass().getMethod("level").invoke(player);
            level.getClass().getField("sleepTime").setBoolean(level, false);
            type.getField("answer").set(null, results.getField("SUCCESS").get(null));
            assertEquals(null, sleepProblemMessage(fake, player), "SUCCESS adds no problem of its own");
        }
    }

    @Test
    @DisplayName("A sleep time callback is told what the bed block's own rule says, as a 26.3 straw bed has one, else the rule at the position")
    void theBedBlocksOwnRuleDecides() throws Exception {
        try (FakeHost fake = FakeHost.start()) {
            Class<?> levelType = fake.type("net.minecraft.world.level.Level");
            Method bedRule = fake.type(SLEEP_TIME_EVENTS.replace('/', '.')).getDeclaredMethod("bedRule", levelType,
                    fake.type("net.minecraft.core.BlockPos"));
            bedRule.setAccessible(true);
            Object level = levelType.getConstructor().newInstance();
            assertSame(levelType.getField("BED_RULE").get(null), bedRule.invoke(null, level, pos(fake)),
                    "a block with no rule of its own, as every bed before 26.3, reads the rule at the position");

            Class<?> ruleType = fake.type("net.minecraft.world.attribute.BedRule");
            Object strawRule = ruleType.getConstructor().newInstance();
            Object strawBed = fake.type("net.minecraft.world.level.block.AbstractBedBlock").getConstructor(String.class, ruleType)
                    .newInstance("straw_bed", strawRule);
            levelType.getField("block").set(level, strawBed);
            assertSame(strawRule, bedRule.invoke(null, level, pos(fake)), "a 26.3 bed block's own rule wins");
        }
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3"})
    @DisplayName("A class that implements the old AllowBed answers the host too")
    void oldBedClassAnswersTheHost(String host) throws Exception {
        Map<String, byte[]> mod = translate(host, false);
        try (FakeHost fake = FakeHost.start()) {
            Class<?> type = Class.forName(MOD.replace('/', '.'), true, fake.defineMod(mod));
            type.getMethod("registerHandler").invoke(null);
            type.getField("answer").set(null, fake.type("net.minecraft.world.InteractionResult").getField("FAIL").get(null));
            assertEquals("DENY", hostBed(fake), "an old bed class on " + host);
        }
    }

    @ParameterizedTest(name = "on {0}")
    @ValueSource(strings = {"26.1", "26.3"})
    @DisplayName("An old call to the invoker gets the old result shape back")
    void oldCallGetsTheOldResult(String host) throws Exception {
        Map<String, byte[]> mod = translate(host, false);
        try (FakeHost fake = FakeHost.start()) {
            Class<?> type = Class.forName(MOD.replace('/', '.'), true, fake.defineMod(mod));
            type.getMethod("registerLambdas").invoke(null);
            Class<?> results = fake.type("net.minecraft.world.InteractionResult");
            Map<String, String> back = Map.of("SUCCESS", "Success", "FAIL", "Fail", "PASS", "Pass");
            for (Map.Entry<String, String> answer : back.entrySet()) {
                type.getField("answer").set(null, results.getField(answer.getKey()).get(null));
                Object bed = type.getMethod("callBed", Object.class, Object.class, Object.class, boolean.class)
                        .invoke(null, entity(fake, "net.minecraft.world.entity.LivingEntity"), pos(fake), null, true);
                Object monsters = type.getMethod("callMonsters", Object.class, Object.class, boolean.class)
                        .invoke(null, entity(fake, "net.minecraft.world.entity.player.Player"), pos(fake), true);
                assertEquals(answer.getValue(), bed.getClass().getSimpleName(), answer.getKey() + " back from the bed call on " + host);
                assertEquals(answer.getValue(), monsters.getClass().getSimpleName(),
                        answer.getKey() + " back from the monster call on " + host);
                Object sleepTime = type.getMethod("callSleepTime", Object.class, Object.class, boolean.class)
                        .invoke(null, entity(fake, "net.minecraft.world.entity.player.Player"), pos(fake), true);
                assertEquals(answer.getValue(), sleepTime.getClass().getSimpleName(),
                        answer.getKey() + " back from the sleep time call on " + host);
            }
        }
    }

    // ---- Setup ------------------------------------------------------------------------------

    /** The fixture mod, translated for {@code host} by the shims, and by the loader API runtime too when it is on. */
    private Map<String, byte[]> translate(String host, boolean runtimeOn) {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = host;
        transformer.clearRedirectsForTesting();
        RetromodPreLaunch.registerShimsForTransform(host);
        if (runtimeOn) {
            // The runtime registers after the shims, as at pre-launch; its claims must leave the sleep bridges alone.
            runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider());
            LoaderApiRuntime.prepare(transformer, new LoaderApiContext("fabric", host, LoaderApiContext.TransformPath.TEST, null));
        }

        Map<String, byte[]> classes = Map.of(MOD, oldMod(), HANDLER, oldHandler());
        Map<String, byte[]> all = new HashMap<>(transformer.getSyntheticClasses());
        try (var jar = transformer.pushJarClassBytesProvider(classes::get)) {
            for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
                all.put(entry.getKey(), transformer.transformClass(entry.getValue(), entry.getKey()));
            }
        }
        assertTrue(all.containsKey("com/retromod/legacyapi/fabric/entity/LegacyEventResults"),
                "the result helper ships on " + host);
        return all;
    }

    private static String hostBed(FakeHost fake) throws Exception {
        Object invoker = invoker(fake, "ALLOW_BED");
        Class<?> callback = fake.type(ALLOW_BED.replace('/', '.'));
        Method allowBed = callback.getMethod("allowBed", fake.type("net.minecraft.world.entity.LivingEntity"),
                fake.type("net.minecraft.core.BlockPos"), fake.type("net.minecraft.world.level.block.state.BlockState"),
                boolean.class);
        return allowBed.invoke(invoker, entity(fake, "net.minecraft.world.entity.LivingEntity"), pos(fake), null, true).toString();
    }

    private static String hostMonsters(FakeHost fake) throws Exception {
        Object invoker = invoker(fake, "ALLOW_NEARBY_MONSTERS");
        Class<?> callback = fake.type(NEARBY_MONSTERS.replace('/', '.'));
        Method allow = callback.getMethod("allowNearbyMonsters", fake.type("net.minecraft.world.entity.player.Player"),
                fake.type("net.minecraft.core.BlockPos"), boolean.class);
        return allow.invoke(invoker, entity(fake, "net.minecraft.world.entity.player.Player"), pos(fake), false).toString();
    }

    /** The answer of the rebuilt ALLOW_SLEEP_TIME the mod's copy holds, since 26.x Fabric API has no such event. */
    private static String rebuiltSleepTime(FakeHost fake, Class<?> mod) throws Exception {
        Object holder = Class.forName(SLEEP_TIME_EVENTS.replace('/', '.'), true, mod.getClassLoader())
                .getField("ALLOW_SLEEP_TIME").get(null);
        Object invoker = holder.getClass().getMethod("invoker").invoke(holder);
        Class<?> callback = fake.type(SLEEP_TIME.replace('/', '.'));
        Method allow = callback.getMethod("allowSleepTime", fake.type("net.minecraft.world.entity.player.Player"),
                fake.type("net.minecraft.core.BlockPos"), boolean.class);
        return allow.invoke(invoker, entity(fake, "net.minecraft.world.entity.player.Player"), pos(fake), false).toString();
    }

    /** The message of the problem the host's ALLOW_SLEEPING names for a sleep attempt, or null when it names none. */
    private static Object sleepProblemMessage(FakeHost fake, Object player) throws Exception {
        Object invoker = invoker(fake, "ALLOW_SLEEPING");
        Method allow = fake.type(EVENTS.replace('/', '.') + "$AllowSleeping").getMethod("allowSleep",
                fake.type("net.minecraft.world.entity.player.Player"), fake.type("net.minecraft.core.BlockPos"));
        Object problem = allow.invoke(invoker, player, pos(fake));
        return problem == null ? null : problem.getClass().getMethod("message").invoke(problem);
    }

    private static Object invoker(FakeHost fake, String event) throws Exception {
        Object holder = fake.type(EVENTS.replace('/', '.')).getField(event).get(null);
        return holder.getClass().getMethod("invoker").invoke(holder);
    }

    private static Object entity(FakeHost fake, String type) throws Exception {
        return fake.type(type).getConstructor().newInstance();
    }

    private static Object pos(FakeHost fake) throws Exception {
        return fake.type("net.minecraft.core.BlockPos").getConstructor(int.class).newInstance(1);
    }

    // ---- Fixtures, as an old mod compiled them -----------------------------------------------

    /** Registers old-shaped lambdas and a handler, and calls the old invoker methods. */
    private static byte[] oldMod() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, MOD, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "answer", OLD_RESULT, null, null).visitEnd();

        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "registerLambdas", "()V", null, null);
        mv.visitCode();
        registerLambda(mv, "ALLOW_BED", ALLOW_BED, "allowBed", BED_DESC, "bed");
        registerLambda(mv, "ALLOW_NEARBY_MONSTERS", NEARBY_MONSTERS, "allowNearbyMonsters", MONSTER_DESC, "monsters");
        registerLambda(mv, "ALLOW_SLEEP_TIME", SLEEP_TIME, "allowSleepTime", MONSTER_DESC, "sleepTime");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "registerHandler", "()V", null, null);
        mv.visitCode();
        mv.visitFieldInsn(Opcodes.GETSTATIC, EVENTS, "ALLOW_BED", "L" + EVENT + ";");
        mv.visitTypeInsn(Opcodes.NEW, HANDLER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, HANDLER, "<init>", "()V", false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT, "register", "(Ljava/lang/Object;)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        for (String lambda : new String[]{"bed", "monsters", "sleepTime"}) {
            String desc = lambda.equals("bed") ? BED_DESC : MONSTER_DESC;
            mv = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC, "lambda$" + lambda, desc, null, null);
            mv.visitCode();
            mv.visitFieldInsn(Opcodes.GETSTATIC, MOD, "answer", OLD_RESULT);
            mv.visitInsn(Opcodes.ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        invokerCall(cw, "callBed", "ALLOW_BED", ALLOW_BED, "allowBed", BED_DESC);
        invokerCall(cw, "callMonsters", "ALLOW_NEARBY_MONSTERS", NEARBY_MONSTERS, "allowNearbyMonsters", MONSTER_DESC);
        invokerCall(cw, "callSleepTime", "ALLOW_SLEEP_TIME", SLEEP_TIME, "allowSleepTime", MONSTER_DESC);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code EVENT.register((...) -> answer)}, as javac writes it. */
    private static void registerLambda(MethodVisitor mv, String event, String callback, String sam, String desc, String lambda) {
        mv.visitFieldInsn(Opcodes.GETSTATIC, EVENTS, event, "L" + EVENT + ";");
        Handle metafactory = new Handle(Opcodes.H_INVOKESTATIC, "java/lang/invoke/LambdaMetafactory", "metafactory",
                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                        + "Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodHandle;Ljava/lang/invoke/MethodType;)"
                        + "Ljava/lang/invoke/CallSite;", false);
        mv.visitInvokeDynamicInsn(sam, "()L" + callback + ";", metafactory, Type.getMethodType(desc),
                new Handle(Opcodes.H_INVOKESTATIC, MOD, "lambda$" + lambda, desc, false), Type.getMethodType(desc));
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT, "register", "(Ljava/lang/Object;)V", false);
    }

    /** {@code ((Callback) EVENT.invoker()).sam(...)} with each argument cast from Object, returning the old result. */
    private static void invokerCall(ClassWriter cw, String name, String event, String callback, String sam, String desc) {
        Type[] args = Type.getArgumentTypes(desc);
        Type[] own = new Type[args.length];
        for (int i = 0; i < args.length; i++) own[i] = args[i].getSort() == Type.OBJECT ? Type.getType(Object.class) : args[i];
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name,
                Type.getMethodDescriptor(Type.getType(Object.class), own), null, null);
        mv.visitCode();
        mv.visitFieldInsn(Opcodes.GETSTATIC, EVENTS, event, "L" + EVENT + ";");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, EVENT, "invoker", "()Ljava/lang/Object;", false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, callback);
        int slot = 0;
        for (Type arg : args) {
            mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD), slot);
            if (arg.getSort() == Type.OBJECT) mv.visitTypeInsn(Opcodes.CHECKCAST, arg.getInternalName());
            slot += arg.getSize();
        }
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, callback, sam, desc, true);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** A named class that implements the old AllowBed and answers with the mod's answer. */
    private static byte[] oldHandler() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, HANDLER, null, "java/lang/Object", new String[]{ALLOW_BED});
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "allowBed", BED_DESC, null, null);
        mv.visitCode();
        mv.visitFieldInsn(Opcodes.GETSTATIC, MOD, "answer", OLD_RESULT);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
