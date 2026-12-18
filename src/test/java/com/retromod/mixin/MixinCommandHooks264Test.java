/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.FuzzyMethodResolver;
import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.RebuiltApiClasses;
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
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** An old hook on a command method 26.4 replaced, as Balm, CraterLib, Architectury and the locate mixins have, is rebuilt on 26.4. */
class MixinCommandHooks264Test {

    private static final String COMMANDS = MixinCommandHooks264.COMMANDS;
    private static final String RESULTS = MixinCommandHooks264.PARSE_RESULTS;
    private static final String SOURCE = MixinCommandHooks264.SOURCE;
    private static final String RESULT = MixinCommandHooks264.RESULT;
    private static final String STRING = "Ljava/lang/String;";
    private static final String CHAIN = "Lcom/mojang/brigadier/context/ContextChain;";
    private static final String CI = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String CIR = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";
    private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
    private static final String HELPER = MixinCommandHooks264.PARSE_HELPER;
    private static final String OLD_PERFORM = "performCommand(" + RESULTS + STRING + ")V";
    private static final String NEW_PERFORM = "performCommand(" + SOURCE + RESULT + STRING + ")V";
    private static final String OLD_FINISH_POINT = "L" + COMMANDS + ";finishParsing(" + RESULTS + STRING + SOURCE + ")" + CHAIN;
    private static final String NEW_FINISH_POINT = "L" + COMMANDS + ";finishParsing(" + RESULT + SOURCE + ")" + CHAIN;
    private static final String EXECUTE_POINT = "L" + COMMANDS
            + ";executeCommandInContext(" + SOURCE + "Ljava/util/function/Consumer;)V";
    private static final String VALIDATE_POINT = "L" + COMMANDS + ";validateParseResults(" + RESULTS + ")V";
    private static final String LOCATE = MixinCommandHooks264.LOCATE;
    private static final String KEY_RESULT_263 = "Lnet/minecraft/commands/arguments/ResourceOrTagKeyArgument$Result;";
    private static final String HOLDER_RESULT = "Lnet/minecraft/commands/arguments/ResourceOrTagArgument$Result;";
    private static final String KEY_RESULT = MixinCommandHooks264.KEY_RESULT;
    private static final String CAPTURED = "Lnet/minecraft/core/HolderSet;Lnet/minecraft/core/BlockPos;Lnet/minecraft/server/level/ServerLevel;";
    private static final String NEAREST_POINT = "Lnet/minecraft/world/level/chunk/ChunkGenerator;findNearestMapStructure("
            + "Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/HolderSet;Lnet/minecraft/core/BlockPos;IZ)"
            + "Lcom/mojang/datafixers/util/Pair;";
    private static final String EVENTS = "mod/Events";
    private static final String MIXIN = "mod/mixin/CommandsMixin";

    private static final Path WORK = Path.of(System.getProperty("user.home"), "Development/Minecraft/RetroMod/.retromod-work");
    private static final Path HOST_FABRIC_264 = WORK.resolve("issuetest/v264/h264fab");
    private static final Path HOST_NEO_264 = WORK.resolve("issuetest/v264/h264neo");

    private static final java.util.function.Predicate<String> ALL = name -> true;
    private static final java.util.function.Predicate<String> NONE = name -> false;

    @TempDir Path tempDir;

    // ---- shapes of the corpus hooks, on a 26.4-shaped and a 26.3-shaped host ----

    @Test
    @DisplayName("Balm's instance hook on 26.3's performCommand becomes a static hook on 26.4's, rebuilding the parse results it reads")
    void balmShapedHookIsRebuilt() throws Exception {
        byte[] rebuilt = MixinCommandHooks264.apply(balmMixin(), host264(), null, ALL);
        MethodNode handler = method(rebuilt, "onCommandExecuted");
        assertEquals("(" + SOURCE + RESULT + STRING + CI + ")V", handler.desc);
        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, handler.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC));
        AnnotationNode inject = annotation(handler, INJECTION + "Inject;");
        assertEquals(List.of(NEW_PERFORM), value(inject, "method"));
        assertEquals(EXECUTE_POINT, value(points(inject).get(0), "target"), "26.4 still calls executeCommandInContext there");
        // The prologue rebuilds the old results from the source and 26.4's parse result, then the event reads them.
        List<AbstractInsnNode> code = code(handler);
        assertLoad(code.get(0), 0);
        assertLoad(code.get(1), 1);
        assertCall(code.get(2), HELPER, "of");
        int parse = ((VarInsnNode) code.get(3)).var;
        assertTrue(parse >= 4, "the old results get a local of their own after the four arguments");
        MethodInsnNode event = calls(handler, EVENTS).get(0);
        assertLoad(event.getPrevious(), parse);
        verify(rebuilt);
    }

    @Test
    @DisplayName("CraterLib's hook and the helpers it calls on this become static, and its point follows finishParsing to 26.4")
    void craterShapedHookAndHelpersBecomeStatic() throws Exception {
        byte[] rebuilt = MixinCommandHooks264.apply(craterMixin(false, false), host264(), null, ALL);
        MethodNode handler = method(rebuilt, "injectCommandEvent");
        assertEquals("(" + SOURCE + RESULT + STRING + CI + ")V", handler.desc);
        assertTrue((handler.access & Opcodes.ACC_STATIC) != 0);
        AnnotationNode inject = annotation(handler, INJECTION + "Inject;");
        assertEquals(List.of(NEW_PERFORM), value(inject, "method"), "a bare name becomes 26.4's full selector");
        assertEquals(NEW_FINISH_POINT, value(points(inject).get(0), "target"));
        MethodNode helper = method(rebuilt, "getCommandString");
        assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, helper.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC),
                "Mixin refuses a static mixin method that is not private");
        MethodInsnNode call = calls(handler, MIXIN).get(0);
        assertEquals(Opcodes.INVOKESTATIC, call.getOpcode());
        for (AbstractInsnNode insn : handler.instructions) {
            assertFalse(insn instanceof VarInsnNode var && var.var == 0 && var.getOpcode() == Opcodes.ALOAD
                    && var.getNext() instanceof MethodInsnNode next && next.owner.equals(MIXIN), "no receiver is left");
        }
        verify(rebuilt);
    }

    @Test
    @DisplayName("Architectury's variable modifier and cancel hook on finishParsing follow 26.4's parse result")
    void architecturyShapedHooksAreRebuilt() throws Exception {
        byte[] rebuilt = MixinCommandHooks264.apply(architecturyMixin(), host264(), null, ALL);
        ClassNode node = node(rebuilt);
        MethodNode modifier = node.methods.stream().filter(m -> annotation(m, INJECTION + "ModifyVariable;") != null).findFirst().orElseThrow();
        assertEquals("(" + RESULT + RESULT + SOURCE + ")" + RESULT, modifier.desc,
                "it takes 26.4's parse result and captures the target's arguments, which hold the source");
        AnnotationNode modify = annotation(modifier, INJECTION + "ModifyVariable;");
        assertEquals(List.of("finishParsing(" + RESULT + SOURCE + ")" + CHAIN), value(modify, "method"));
        assertEquals("Lnet/minecraft/commands/ParseBox$Result;unpack()" + CHAIN, value(points(modify).get(0), "target"));
        // What the hook returns goes back as 26.4's parse result.
        AbstractInsnNode returned = null;
        for (AbstractInsnNode insn : modifier.instructions) if (insn.getOpcode() == Opcodes.ARETURN) returned = insn;
        assertCall(returned.getPrevious(), HELPER, "resultFor");

        MethodNode cancel = node.methods.stream().filter(m -> annotation(m, INJECTION + "Inject;") != null).findFirst().orElseThrow();
        assertEquals("(" + RESULT + SOURCE + CIR + ")V", cancel.desc);
        List<String> helpers = calls(cancel, HELPER).stream().map(c -> c.name).toList();
        assertEquals(List.of("of", "commandString"), helpers, "the old results and command text are rebuilt in order");
        verify(rebuilt);
    }

    @Test
    @DisplayName("Repurposed Structures' locate hook takes 26.4's holder result, rebuilds the key result, and keeps its captured locals")
    void locateHookTakesTheHolderResult() throws Exception {
        byte[] rebuilt = MixinCommandHooks264.apply(locateMixin(), host264(), null, ALL);
        MethodNode handler = method(rebuilt, "increaseLocateRadius");
        assertEquals("(" + SOURCE + HOLDER_RESULT + CIR + CAPTURED + ")V", handler.desc,
                "26.4's locateStructure keeps its locals in the same slots, so the captured ones stay");
        AnnotationNode inject = annotation(handler, INJECTION + "Inject;");
        assertEquals(List.of("locateStructure(" + SOURCE + HOLDER_RESULT + ")I"), value(inject, "method"));
        assertEquals(NEAREST_POINT, value(points(inject).get(0), "target"));
        List<AbstractInsnNode> code = code(handler);
        assertLoad(code.get(0), 1);
        assertCall(code.get(1), MixinCommandHooks264.KEYS, "fromHolders");
        int key = ((VarInsnNode) code.get(2)).var;
        assertTrue(key >= 6, "the key result gets a local of its own after the captured locals");
        assertLoad(calls(handler, KEY_RESULT.substring(1, KEY_RESULT.length() - 1)).get(0).getPrevious(), key);
        assertLoad(calls(handler, "net/minecraft/core/HolderSet").get(0).getPrevious(), 3);
        verify(rebuilt);
        assertArrayEquals(locateMixin(), MixinCommandHooks264.apply(locateMixin(), host263(), null, ALL));
    }

    @Test
    @DisplayName("A hook that takes only its callback keeps it and becomes static")
    void callbackOnlyHookBecomesStatic() throws Exception {
        byte[] mixin = mixin(cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "onPerform", "(" + CI + ")V", null, null);
            inject(handler, "performCommand", "HEAD", null, false);
            handler.visitCode();
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, EVENTS, "ping", "()V", false);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(0, 0);
            handler.visitEnd();
        });
        MethodNode handler = method(MixinCommandHooks264.apply(mixin, host264(), null, ALL), "onPerform");
        assertEquals("(" + CI + ")V", handler.desc);
        assertTrue((handler.access & Opcodes.ACC_STATIC) != 0);
    }

    @Test
    @DisplayName("A 26.3 host, a missing helper or another host shape leaves every hook exactly as it was")
    void olderHostsAreUntouched() throws Exception {
        for (byte[] mixin : List.of(balmMixin(), craterMixin(false, false), architecturyMixin())) {
            assertArrayEquals(mixin, MixinCommandHooks264.apply(mixin, host263(), null, ALL));
            assertArrayEquals(mixin, MixinCommandHooks264.apply(mixin, host264(), null, NONE),
                    "without the helper registered by the 26.4 step there is nothing to call");
        }
    }

    @Test
    @DisplayName("Hooks that would not mean the same on 26.4 stay as Mixin skips them")
    void declinedShapesStayAsTheyWere() throws Exception {
        FuzzyMethodResolver host = host264();
        // Reads a field of its mixin, which a static hook cannot.
        byte[] readsField = craterMixin(true, false);
        assertArrayEquals(readsField, MixinCommandHooks264.apply(readsField, host, null, ALL));
        // Its helper has another caller, which would still call it on an instance.
        byte[] sharedHelper = craterMixin(false, true);
        assertArrayEquals(sharedHelper, MixinCommandHooks264.apply(sharedHelper, host, null, ALL));
        // A point on the source read 26.4's body no longer makes.
        byte[] lostPoint = mixin(cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "onSource", "(" + RESULTS + STRING + CI + ")V", null, null);
            inject(handler, OLD_PERFORM, "INVOKE",
                    "Lcom/mojang/brigadier/ParseResults;getContext()Lcom/mojang/brigadier/context/CommandContextBuilder;",
                    false);
            returnVoid(handler);
        });
        assertArrayEquals(lostPoint, MixinCommandHooks264.apply(lostPoint, host, null, ALL));
        // Captured locals name 26.3's slots.
        byte[] locals = mixin(cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "onLocals", "(" + RESULTS + STRING + CI + ")V", null, null);
            AnnotationVisitor inject = inject(handler, OLD_PERFORM, "HEAD", null, true);
            inject.visitEnum("locals", "Lorg/spongepowered/asm/mixin/injection/callback/LocalCapture;", "CAPTURE_FAILHARD");
            inject.visitEnd();
            returnVoid(handler);
        });
        assertArrayEquals(locals, MixinCommandHooks264.apply(locals, host, null, ALL));
    }

    @Test
    @DisplayName("A rebuilt hook whose code names something the host lacks keeps the whole mixin as it was")
    void linkGuardKeepsTheMixin() throws Exception {
        FuzzyMethodResolver host = host264();
        MixinLinkCheck links = new MixinLinkCheck(host, Map.of(), Map.of(EVENTS, eventsClass())::get);
        byte[] balm = balmMixin(cw -> { });
        assertTrue(MixinCommandHooks264.apply(balm, host, links, ALL) != balm, "the hook is rebuilt when its code links");
        // Another method of the mixin calls a Commands method this host lacks, which would fail once the mixin applies.
        byte[] stale = balmMixin(cw -> {
            MethodVisitor other = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "other", "()V", null, null);
            other.visitCode();
            other.visitMethodInsn(Opcodes.INVOKESTATIC, COMMANDS, "removedHelper", "()V", false);
            other.visitInsn(Opcodes.RETURN);
            other.visitMaxs(0, 0);
            other.visitEnd();
        });
        assertArrayEquals(stale, MixinCommandHooks264.apply(stale, host, links, ALL));
    }

    @Test
    @DisplayName("Through the post-remap repairs every path runs, CraterLib's hook is rebuilt rather than removed by the drift repair")
    void postRemapRepairsRebuildTheHook() throws Exception {
        RetromodTransformer transformer = transformerOn(host264Jar());
        RebuiltApiClasses.registerTree(transformer, HELPER);
        assertTrue(transformer.getSyntheticClasses().containsKey(HELPER), "the helper comes from the built legacy API classes");
        byte[] repaired;
        try (var jar = RetromodTransformer.getInstance().pushJarClassBytesProvider(Map.of(EVENTS, eventsClass())::get)) {
            repaired = new MixinCompatibilityTransformer(transformer).applyPostRemapRepairs(craterMixin(false, false));
        }
        MethodNode handler = method(repaired, "injectCommandEvent");
        assertNotNull(handler, "the drift repair used to remove this hook, which reads its instance");
        assertEquals("(" + SOURCE + RESULT + STRING + CI + ")V", handler.desc);
        // Without the helper, the same pipeline still removes it, as it did before.
        RetromodTransformer bare = transformerOn(host264Jar());
        try (var jar = RetromodTransformer.getInstance().pushJarClassBytesProvider(Map.of(EVENTS, eventsClass())::get)) {
            repaired = new MixinCompatibilityTransformer(bare).applyPostRemapRepairs(craterMixin(false, false));
        }
        assertTrue(node(repaired).methods.stream().noneMatch(m -> m.name.equals("injectCommandEvent")));
    }

    // ---- the real 26.3 mixin classes through the 26.3 to 26.4 repairs, linked against the 26.4 hosts ----

    @Test
    @DisplayName("Balm's real Fabric CommandsMixin is rebuilt on Fabric 26.4 and links there")
    void realBalmMixin() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/balm-fabric-26.3-26.3.0.4.jar");
        byte[] repaired = realRepair(jar, HOST_FABRIC_264, "net/blay09/mods/balm/fabric/internal/mixin/CommandsMixin");
        MethodNode handler = method(repaired, "onCommandExecuted");
        assertEquals("(" + SOURCE + RESULT + STRING + CI + ")V", handler.desc);
        assertTrue((handler.access & Opcodes.ACC_STATIC) != 0);
        assertEquals(List.of(NEW_PERFORM), value(annotation(handler, INJECTION + "Inject;"), "method"));
        // allowCommand reads the rebuilt results; false still cancels through the callback in slot 3.
        MethodInsnNode allow = calls(handler, "net/blay09/mods/balm/platform/event/callback/CommandCallback$Before").get(0);
        assertLoad(allow.getPrevious(), ((VarInsnNode) code(handler).get(3)).var);
        MethodInsnNode cancel = calls(handler, "org/spongepowered/asm/mixin/injection/callback/CallbackInfo").get(0);
        assertLoad(cancel.getPrevious(), 3);
        assertArgumentsNamedFromTheStart(handler, 4);
        link(repaired, "net/blay09/mods/balm/fabric/internal/mixin/CommandsMixin", HOST_FABRIC_264, jar);
    }

    @Test
    @DisplayName("CraterLib's real NeoForge CommandMixin is rebuilt on NeoForge 26.4, with its helpers static, and links there")
    void realCraterLibMixin() throws Exception {
        Path jar = WORK.resolve("survey/dl-neoforge263x/CraterLib-Neoforge-26.3-3.1.3.jar");
        String name = "com/hypherionmc/craterlib/mixin/events/CommandMixin";
        byte[] repaired = realRepair(jar, HOST_NEO_264, name);
        MethodNode handler = method(repaired, "injectCommandEvent");
        assertNotNull(handler, "before this repair the drift repair removed the hook");
        assertEquals("(" + SOURCE + RESULT + STRING + CI + ")V", handler.desc);
        assertEquals(NEW_FINISH_POINT, value(points(annotation(handler, INJECTION + "Inject;")).get(0), "target"));
        for (String helper : List.of("getCommandString", "getPlayer", "getTarget", "getMessage")) {
            assertEquals(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                    method(repaired, helper).access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC), helper);
        }
        // CraterLib wraps the whole hook in try/catch (Exception), which covers the rebuild of its results too.
        int rebuild = handler.instructions.indexOf(calls(handler, HELPER).get(0));
        assertTrue(handler.tryCatchBlocks.stream().anyMatch(block -> handler.instructions.indexOf(block.start) < rebuild),
                "the mod's own catch covers the rebuild, as it covered all of its code on 26.3");
        link(repaired, name, HOST_NEO_264, jar);
    }

    @Test
    @DisplayName("Architectury's real Fabric MixinCommands is rebuilt on Fabric 26.4 and links there")
    void realArchitecturyMixin() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/architectury-fabric-22.1.7.jar");
        if (!Files.isRegularFile(jar)) jar = WORK.resolve("survey/dl-fabric263/architectury-fabric-22.1.7.jar");
        String name = "dev/architectury/mixin/fabric/MixinCommands";
        byte[] repaired = realRepair(jar, HOST_FABRIC_264, name);
        ClassNode node = node(repaired);
        List<String> descs = node.methods.stream().filter(m -> m.name.equals("finishParsing")).map(m -> m.desc).toList();
        assertEquals(List.of("(" + RESULT + RESULT + SOURCE + ")" + RESULT, "(" + RESULT + SOURCE + CIR + ")V"), descs);
        link(repaired, name, HOST_FABRIC_264, jar);
    }

    @Test
    @DisplayName("Repurposed Structures' real Fabric locate hook is rebuilt on Fabric 26.4 and links there")
    void realRepurposedStructuresMixin() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric263x/repurposed_structures-7.8.5+26.3-fabric.jar");
        String name = "com/telepathicgrunt/repurposedstructures/mixins/structures/LocateCommandMixin";
        byte[] repaired = realRepair(jar, HOST_FABRIC_264, name);
        MethodNode handler = method(repaired, "repurposedstructures_increaseLocateRadius");
        assertEquals("(" + SOURCE + HOLDER_RESULT + CIR + CAPTURED + ")V", handler.desc);
        assertEquals(List.of("locateStructure(" + SOURCE + HOLDER_RESULT + ")I"), value(annotation(handler, INJECTION + "Inject;"), "method"));
        link(repaired, name, HOST_FABRIC_264, jar);
    }

    @Test
    @DisplayName("Moogs' real NeoForge locate hooks are rebuilt on NeoForge 26.4 and link there")
    void realMoogsMixin() throws Exception {
        Path jar = WORK.resolve("survey/dl-neoforge263x/MoogsStructureLib-neoforge-26.3-4.1.1.jar");
        String name = "com/finndog/moogs_structures/mixins/structures/LocateCommandMixin";
        byte[] repaired = realRepair(jar, HOST_NEO_264, name);
        assertEquals("(" + SOURCE + HOLDER_RESULT + CIR + ")V", method(repaired, "moogs_structures_interceptReplacedLocate").desc);
        assertEquals("(" + SOURCE + HOLDER_RESULT + CIR + "Lnet/minecraft/core/Registry;" + CAPTURED + ")V",
                method(repaired, "moogs_structures_increaseLocateRadius").desc, "Moogs captures the registry too");
        link(repaired, name, HOST_NEO_264, jar);
    }

    // ---- mods from before 26.3 take the same repair at the end of their chain ----

    @Test
    @DisplayName("YUNG's Better Strongholds for NeoForge 1.21.1 gets its /locate hook rebuilt through its whole chain, and it links on 26.4")
    void olderNeoForgeLocateHook() throws Exception {
        Path jar = WORK.resolve("survey/dl-neoforge1211/YungsBetterStrongholds-1.21.1-NeoForge-5.1.3.jar");
        String name = "com/yungnickyoung/minecraft/betterstrongholds/mixin/LocateStrongholdCommandMixin";
        byte[] repaired = realRepair(jar, HOST_NEO_264, name, "1.21.1");
        MethodNode handler = method(repaired, "overrideLocateVanillaStronghold");
        assertEquals("(" + SOURCE + HOLDER_RESULT + CIR + ")V", handler.desc);
        assertEquals(List.of("locateStructure(" + SOURCE + HOLDER_RESULT + ")I"), value(annotation(handler, INJECTION + "Inject;"), "method"),
                "the bare name of 1.21.1 becomes 26.4's full selector");
        // The hook reads only the key of the structure typed, which the rebuilt key result holds.
        List<AbstractInsnNode> code = code(handler);
        assertLoad(code.get(0), 1);
        assertCall(code.get(1), MixinCommandHooks264.KEYS, "fromHolders");
        assertArgumentsNamedFromTheStart(handler, 3);
        link(repaired, name, HOST_NEO_264, jar);
    }

    @Test
    @DisplayName("Balm for Fabric 1.21.1 gets its intermediary-named command hook rebuilt through its whole chain, and it links on 26.4")
    void olderFabricCommandHook() throws Exception {
        Path jar = WORK.resolve("survey/dl-fabric1211/balm-fabric-1.21.1-21.0.66.jar");
        String name = "net/blay09/mods/balm/mixin/CommandsMixin";
        byte[] repaired = realRepair(jar, HOST_FABRIC_264, name, "1.21.1");
        MethodNode handler = method(repaired, "onCommandExecuted");
        assertEquals("(" + SOURCE + RESULT + STRING + CI + ")V", handler.desc);
        AnnotationNode inject = annotation(handler, INJECTION + "Inject;");
        assertEquals(List.of(NEW_PERFORM), value(inject, "method"));
        assertEquals(EXECUTE_POINT, value(points(inject).get(0), "target"), "the intermediary point is remapped and kept");
        // Balm 1.21.1 hands the rebuilt results to its CommandEvent, whose listeners can cancel the command.
        MethodInsnNode event = calls(handler, "net/blay09/mods/balm/api/event/CommandEvent").get(0);
        assertLoad(event.getPrevious(), ((VarInsnNode) code(handler).get(3)).var);
        link(repaired, name, HOST_FABRIC_264, jar);
    }

    // ---- shapes Mixin would refuse on 26.4, and try blocks ----

    @Test
    @DisplayName("A hook whose callback type does not fit what 26.4's method returns stays as it was")
    void wrongCallbackTypeIsDeclined() throws Exception {
        // A bare performCommand hook from when it returned int: Mixin refuses CallbackInfoReturnable on 26.4's void method.
        byte[] returnable = mixin(cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "onPerform", "(" + RESULTS + STRING + CIR + ")V", null, null);
            inject(handler, "performCommand", "HEAD", null, false);
            returnVoid(handler);
        });
        assertArrayEquals(returnable, MixinCommandHooks264.apply(returnable, host264(), null, ALL));
        // finishParsing returns a chain, so Mixin refuses a plain CallbackInfo there.
        byte[] plain = mixin(cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "onFinish",
                    "(" + RESULTS + STRING + SOURCE + CI + ")V", null, null);
            inject(handler, "finishParsing", "HEAD", null, false);
            returnVoid(handler);
        });
        assertArrayEquals(plain, MixinCommandHooks264.apply(plain, host264(), null, ALL));
    }

    @Test
    @DisplayName("A try block that opened at the hook's first instruction covers the rebuild, and its catch can still read the results")
    void openingTryBlockCoversTheRebuild() throws Exception {
        byte[] rebuilt = MixinCommandHooks264.apply(guardedMixin(), host264(), null, ALL);
        MethodNode handler = method(rebuilt, "onGuarded");
        assertEquals("(" + SOURCE + RESULT + STRING + CI + ")V", handler.desc);
        int rebuild = handler.instructions.indexOf(calls(handler, HELPER).get(0));
        assertTrue(handler.instructions.indexOf(handler.tryCatchBlocks.get(0).start) < rebuild,
                "a failure while rebuilding the results reaches the mod's catch, as a failure in its own code did");
        // The catch reads the rebuilt results, which hold null until the rebuild stores them, so every path verifies.
        verify(rebuilt);
    }

    // ---- fixtures ----

    /** The real path a 26.3 mod's mixin takes on a 26.4 host: the 26.3 to 26.4 step, the mixin pass, the remap, the repairs. */
    private static byte[] realRepair(Path jar, Path hostDir, String mixin) throws Exception {
        return realRepair(jar, hostDir, mixin, "26.3");
    }

    /** The real path a mod's mixin takes from its own version to a 26.4 host: its whole chain, the mixin pass, the remap, the repairs. */
    private static byte[] realRepair(Path jar, Path hostDir, String mixin, String source) throws Exception {
        Path client = hostDir.resolve("client-26.4.jar");
        assumeTrue(Files.isRegularFile(jar) && Files.isRegularFile(client), jar + " and the 26.4 host are local test material");
        Map<String, byte[]> classes = classesOf(jar);
        String loader = hostDir.equals(HOST_NEO_264) ? "neoforge" : "fabric";
        String target = com.retromod.core.RetromodVersion.TARGET_MC_VERSION;
        // A transformer of its own, so no other test sees its registrations; the jar's classes go through the shared one too.
        RetromodTransformer t = transformerOn(client);
        try {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = "26.4";
            // A Fabric mod from before 26.1 names Minecraft in intermediary, so it takes the full map to Mojang names first.
            if (loader.equals("fabric") && !com.retromod.core.RetromodVersion.isUnobfuscatedTarget(source)) {
                com.retromod.mapping.IntermediaryToMojangMapper.applyTo(t);
            }
            com.retromod.shim.ShimRegistry registry = new com.retromod.shim.ShimRegistry();
            java.util.ServiceLoader.load(com.retromod.core.VersionShim.class).forEach(registry::register);
            List<com.retromod.core.VersionShim> chain = registry.findShimChain(loader, source, "26.4");
            if (source.equals("26.3")) assertEquals(1, chain.size(), "a 26.3 mod takes only the 26.3 to 26.4 step");
            else assertTrue(chain.size() > 1, "a mod from " + source + " takes every step up to 26.4");
            for (com.retromod.core.VersionShim shim : chain) shim.registerRedirects(t);
            t.setModSourceVersion(source);
            MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(t);
            try (var scope = t.pushJarClassBytesProvider(classes::get);
                    var shared = RetromodTransformer.getInstance().pushJarClassBytesProvider(classes::get)) {
                byte[] data = mixins.transformMixinClass(classes.get(mixin));
                data = t.transformClass(data, mixin + ".class");
                return mixins.applyPostRemapRepairs(data);
            }
        } finally {
            com.retromod.core.RetromodVersion.TARGET_MC_VERSION = target;
        }
    }

    /** Loads the repaired mixin over the host's jars and the mod's jar, and links it, which runs the JVM's verifier. */
    private static void link(byte[] repaired, String name, Path hostDir, Path modJar) throws Exception {
        List<URL> urls = new ArrayList<>();
        try (var files = Files.list(hostDir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".jar")).toList()) urls.add(file.toUri().toURL());
        }
        urls.add(modJar.toUri().toURL());
        urls.add(org.spongepowered.asm.mixin.injection.callback.CallbackInfo.class.getProtectionDomain().getCodeSource().getLocation());
        try (URLClassLoader host = new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
            String binary = name.replace('/', '.');
            ClassLoader child = new ClassLoader(host) {
                @Override protected Class<?> loadClass(String className, boolean resolve) throws ClassNotFoundException {
                    if (!className.equals(binary)) return super.loadClass(className, resolve);
                    synchronized (getClassLoadingLock(className)) {
                        Class<?> loaded = findLoadedClass(className);
                        return loaded != null ? loaded : defineClass(className, repaired, 0, repaired.length);
                    }
                }
            };
            assertTrue(Class.forName(binary, false, child).getDeclaredMethods().length > 0);
        }
    }

    private static Map<String, byte[]> classesOf(Path jar) throws IOException {
        Map<String, byte[]> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (var entry : java.util.Collections.list(zip.entries())) {
                if (!entry.getName().endsWith(".class")) continue;
                classes.put(entry.getName().substring(0, entry.getName().length() - 6), zip.getInputStream(entry).readAllBytes());
            }
        }
        return classes;
    }

    private FuzzyMethodResolver host264() throws IOException {
        FuzzyMethodResolver host = new FuzzyMethodResolver();
        host.indexJar(host264Jar());
        return host;
    }

    private FuzzyMethodResolver host263() throws IOException {
        FuzzyMethodResolver host = new FuzzyMethodResolver();
        host.indexJar(hostJar("host263.jar", false));
        return host;
    }

    private Path host264Jar() throws IOException {
        return hostJar("host264.jar", true);
    }

    // Commands as each host has it: 26.4's static performCommand and finishParsing take a parse result.
    private Path hostJar(String file, boolean v264) throws IOException {
        Path jar = tempDir.resolve(file);
        if (Files.exists(jar)) return jar;
        ClassWriter commands = new ClassWriter(0);
        commands.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, COMMANDS, null, "java/lang/Object", null);
        int abstractStatic = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT;
        if (v264) {
            commands.visitMethod(abstractStatic, "performCommand", "(" + SOURCE + RESULT + STRING + ")V", null, null).visitEnd();
            commands.visitMethod(abstractStatic, "finishParsing", "(" + RESULT + SOURCE + ")" + CHAIN, null, null).visitEnd();
        } else {
            commands.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "performCommand", "(" + RESULTS + STRING + ")V", null, null).visitEnd();
            commands.visitMethod(abstractStatic, "finishParsing", "(" + RESULTS + STRING + SOURCE + ")" + CHAIN, null, null).visitEnd();
        }
        commands.visitMethod(abstractStatic, "executeCommandInContext", "(" + SOURCE + "Ljava/util/function/Consumer;)V", null, null).visitEnd();
        commands.visitEnd();
        // LocateCommand's structure lookup took the key result on 26.3 and takes the holder result on 26.4.
        ClassWriter locate = new ClassWriter(0);
        locate.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, LOCATE, null, "java/lang/Object", null);
        locate.visitMethod(abstractStatic, "locateStructure", "(" + SOURCE + (v264 ? HOLDER_RESULT : KEY_RESULT_263) + ")I", null, null).visitEnd();
        locate.visitEnd();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(COMMANDS + ".class"));
            out.write(commands.toByteArray());
            out.closeEntry();
            out.putNextEntry(new JarEntry(LOCATE + ".class"));
            out.write(locate.toByteArray());
            out.closeEntry();
        }
        return jar;
    }

    private static RetromodTransformer transformerOn(Path jar) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(jar);
        return transformer;
    }

    // Balm's CommandsMixin: if (!COMMAND.invoker().allowCommand(parseResults)) ci.cancel(), before executeCommandInContext.
    private static byte[] balmMixin() {
        return balmMixin(cw -> { });
    }

    private static byte[] balmMixin(Consumer<ClassWriter> more) {
        return mixin(cw -> {
            more.accept(cw);
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "onCommandExecuted", "(" + RESULTS + STRING + CI + ")V", null, null);
            AnnotationVisitor inject = inject(handler, OLD_PERFORM, "INVOKE", EXECUTE_POINT, true);
            inject.visit("cancellable", true);
            inject.visitEnd();
            Label allowed = new Label();
            handler.visitCode();
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, EVENTS, "allowCommand", "(" + RESULTS + ")Z", false);
            handler.visitJumpInsn(Opcodes.IFNE, allowed);
            handler.visitVarInsn(Opcodes.ALOAD, 3);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CI.substring(1, CI.length() - 1), "cancel", "()V", false);
            handler.visitLabel(allowed);
            handler.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 4);
            handler.visitEnd();
        });
    }

    // A hook whose code runs inside try/catch (Exception), as CraterLib's does; the catch hands the results on too.
    private static byte[] guardedMixin() {
        return mixin(cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "onGuarded", "(" + RESULTS + STRING + CI + ")V", null, null);
            inject(handler, OLD_PERFORM, "INVOKE", EXECUTE_POINT, false);
            Label start = new Label();
            Label end = new Label();
            Label caught = new Label();
            Label done = new Label();
            handler.visitCode();
            handler.visitTryCatchBlock(start, end, caught, "java/lang/Exception");
            handler.visitLabel(start);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, EVENTS, "allowCommand", "(" + RESULTS + ")Z", false);
            handler.visitInsn(Opcodes.POP);
            handler.visitLabel(end);
            handler.visitJumpInsn(Opcodes.GOTO, done);
            handler.visitLabel(caught);
            handler.visitFrame(Opcodes.F_SAME1, 0, null, 1, new Object[] {"java/lang/Exception"});
            handler.visitInsn(Opcodes.POP);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, EVENTS, "allowCommand", "(" + RESULTS + ")Z", false);
            handler.visitInsn(Opcodes.POP);
            handler.visitLabel(done);
            handler.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 4);
            handler.visitEnd();
        });
    }

    // CraterLib's CommandMixin: the hook reads the command and player through its own helpers on this, then posts the event.
    private static byte[] craterMixin(boolean readsField, boolean sharedHelper) {
        return mixin(cw -> {
            cw.visitField(Opcodes.ACC_PRIVATE, "seen", "Z", null, null).visitEnd();
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE, "injectCommandEvent", "(" + RESULTS + STRING + CI + ")V", null, null);
            AnnotationVisitor inject = inject(handler, "performCommand", "INVOKE", OLD_FINISH_POINT, true);
            inject.visit("cancellable", true);
            inject.visitEnd();
            Label posted = new Label();
            handler.visitCode();
            handler.visitVarInsn(Opcodes.ALOAD, 2);
            handler.visitVarInsn(Opcodes.ALOAD, 0);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MIXIN, "getCommandString", "(" + RESULTS + ")" + STRING, false);
            handler.visitMethodInsn(Opcodes.INVOKESTATIC, EVENTS, "post", "(" + STRING + STRING + ")Z", false);
            handler.visitJumpInsn(Opcodes.IFEQ, posted);
            handler.visitVarInsn(Opcodes.ALOAD, 3);
            handler.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CI.substring(1, CI.length() - 1), "cancel", "()V", false);
            handler.visitLabel(posted);
            handler.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
            if (readsField) {
                handler.visitVarInsn(Opcodes.ALOAD, 0);
                handler.visitInsn(Opcodes.ICONST_1);
                handler.visitFieldInsn(Opcodes.PUTFIELD, MIXIN, "seen", "Z");
            }
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(3, 4);
            handler.visitEnd();

            MethodVisitor helper = cw.visitMethod(Opcodes.ACC_PUBLIC, "getCommandString", "(" + RESULTS + ")" + STRING, null, null);
            helper.visitCode();
            helper.visitVarInsn(Opcodes.ALOAD, 1);
            helper.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "com/mojang/brigadier/ParseResults", "getReader",
                    "()Lcom/mojang/brigadier/ImmutableStringReader;", false);
            helper.visitMethodInsn(Opcodes.INVOKEINTERFACE, "com/mojang/brigadier/ImmutableStringReader", "getString", "()" + STRING, true);
            helper.visitInsn(Opcodes.ARETURN);
            helper.visitMaxs(1, 2);
            helper.visitEnd();

            if (sharedHelper) {
                MethodVisitor other = cw.visitMethod(Opcodes.ACC_PUBLIC, "describe", "(" + RESULTS + ")" + STRING, null, null);
                other.visitCode();
                other.visitVarInsn(Opcodes.ALOAD, 0);
                other.visitVarInsn(Opcodes.ALOAD, 1);
                other.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MIXIN, "getCommandString", "(" + RESULTS + ")" + STRING, false);
                other.visitInsn(Opcodes.ARETURN);
                other.visitMaxs(2, 2);
                other.visitEnd();
            }
        });
    }

    // Architectury's MixinCommands: a variable modifier fires the event and may replace or drop the results; a cancel hook follows.
    private static byte[] architecturyMixin() {
        return mixin(cw -> {
            MethodVisitor modifier = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "finishParsing",
                    "(" + RESULTS + ")" + RESULTS, null, null);
            AnnotationVisitor modify = modifier.visitAnnotation(INJECTION + "ModifyVariable;", true);
            selectors(modify, "finishParsing");
            at(modify, "INVOKE", VALIDATE_POINT);
            modify.visit("argsOnly", true);
            modify.visitEnd();
            modifier.visitCode();
            modifier.visitVarInsn(Opcodes.ALOAD, 0);
            modifier.visitMethodInsn(Opcodes.INVOKESTATIC, EVENTS, "perform", "(" + RESULTS + ")" + RESULTS, false);
            modifier.visitInsn(Opcodes.ARETURN);
            modifier.visitMaxs(1, 1);
            modifier.visitEnd();

            MethodVisitor cancel = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "finishParsing",
                    "(" + RESULTS + STRING + SOURCE + CIR + ")V", null, null);
            AnnotationVisitor inject = cancel.visitAnnotation(INJECTION + "Inject;", true);
            selectors(inject, "finishParsing");
            at(inject, "INVOKE", VALIDATE_POINT);
            inject.visit("cancellable", true);
            inject.visitEnd();
            Label kept = new Label();
            cancel.visitCode();
            cancel.visitVarInsn(Opcodes.ALOAD, 0);
            cancel.visitJumpInsn(Opcodes.IFNONNULL, kept);
            cancel.visitVarInsn(Opcodes.ALOAD, 3);
            cancel.visitInsn(Opcodes.ACONST_NULL);
            cancel.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CIR.substring(1, CIR.length() - 1), "setReturnValue", "(Ljava/lang/Object;)V", false);
            cancel.visitLabel(kept);
            cancel.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
            cancel.visitInsn(Opcodes.RETURN);
            cancel.visitMaxs(2, 4);
            cancel.visitEnd();
        });
    }

    // Repurposed Structures' LocateCommandMixin, as the 26.4 step leaves it: the key result is Retromod's rebuilt one.
    private static byte[] locateMixin() {
        return mixin(LOCATE, cw -> {
            MethodVisitor handler = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "increaseLocateRadius",
                    "(" + SOURCE + KEY_RESULT + CIR + CAPTURED + ")V", null, null);
            AnnotationVisitor inject = inject(handler, "locateStructure(" + SOURCE + KEY_RESULT_263 + ")I", "INVOKE", NEAREST_POINT, true);
            inject.visitEnum("locals", "Lorg/spongepowered/asm/mixin/injection/callback/LocalCapture;", "CAPTURE_FAILSOFT");
            inject.visit("require", 0);
            inject.visitEnd();
            handler.visitCode();
            handler.visitVarInsn(Opcodes.ALOAD, 3);
            handler.visitMethodInsn(Opcodes.INVOKEINTERFACE, "net/minecraft/core/HolderSet", "size", "()I", true);
            handler.visitInsn(Opcodes.POP);
            handler.visitVarInsn(Opcodes.ALOAD, 1);
            handler.visitMethodInsn(Opcodes.INVOKEINTERFACE, KEY_RESULT.substring(1, KEY_RESULT.length() - 1), "asPrintable", "()" + STRING, true);
            handler.visitInsn(Opcodes.POP);
            handler.visitInsn(Opcodes.RETURN);
            handler.visitMaxs(1, 6);
            handler.visitEnd();
        });
    }

    private static byte[] mixin(Consumer<ClassWriter> members) {
        return mixin(COMMANDS, members);
    }

    private static byte[] mixin(String target, Consumer<ClassWriter> members) {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(target));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();
        members.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** An {@code @Inject} on {@code selector} at one point; left open when {@code open}, so the caller can add values. */
    private static AnnotationVisitor inject(MethodVisitor handler, String selector, String point, String target, boolean open) {
        AnnotationVisitor inject = handler.visitAnnotation(INJECTION + "Inject;", true);
        selectors(inject, selector);
        at(inject, point, target);
        if (!open) inject.visitEnd();
        return inject;
    }

    private static void selectors(AnnotationVisitor annotation, String selector) {
        AnnotationVisitor method = annotation.visitArray("method");
        method.visit(null, selector);
        method.visitEnd();
    }

    // The list form, as a compiled mod and the Fabric path both write it.
    private static void at(AnnotationVisitor annotation, String point, String target) {
        AnnotationVisitor list = annotation.visitArray("at");
        AnnotationVisitor at = list.visitAnnotation(null, INJECTION + "At;");
        at.visit("value", point);
        if (target != null) at.visit("target", target);
        at.visitEnd();
        list.visitEnd();
    }

    private static void returnVoid(MethodVisitor handler) {
        handler.visitCode();
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(0, 4);
        handler.visitEnd();
    }

    // The mod's event class the hooks call.
    private static byte[] eventsClass() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, EVENTS, null, "java/lang/Object", null);
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT, "allowCommand", "(" + RESULTS + ")Z", null, null).visitEnd();
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT, "post", "(" + STRING + STRING + ")Z", null, null).visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Runs ASM's basic verifier over every method, which checks the stack and every local each instruction reads. */
    private static void verify(byte[] bytes) throws Exception {
        ClassNode node = node(bytes);
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_ABSTRACT) != 0) continue;
            new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
    }

    /** Every local variable entry of the first {@code arguments} arguments starts before the first instruction. */
    private static void assertArgumentsNamedFromTheStart(MethodNode handler, int arguments) {
        int first = handler.instructions.indexOf(code(handler).get(0));
        int slots = 0;
        for (Type type : java.util.Arrays.copyOf(Type.getArgumentTypes(handler.desc), arguments)) slots += type.getSize();
        for (var local : handler.localVariables) {
            if (local.index < slots) {
                assertTrue(handler.instructions.indexOf(local.start) < first, local.name + " is named from the first instruction");
            }
        }
    }

    private static List<AbstractInsnNode> code(MethodNode method) {
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) if (insn.getOpcode() >= 0) code.add(insn);
        return code;
    }

    private static List<MethodInsnNode> calls(MethodNode method, String owner) {
        List<MethodInsnNode> found = new ArrayList<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner)) found.add(call);
        }
        return found;
    }

    private static void assertLoad(AbstractInsnNode insn, int slot) {
        while (insn != null && insn.getOpcode() < 0) insn = insn.getPrevious();
        assertTrue(insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == slot, "expected aload " + slot);
    }

    private static void assertCall(AbstractInsnNode insn, String owner, String name) {
        while (insn != null && insn.getOpcode() < 0) insn = insn.getPrevious();
        assertTrue(insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name), "expected " + owner + "." + name);
    }

    private static List<AnnotationNode> points(AnnotationNode injector) {
        Object at = value(injector, "at");
        assertTrue(at instanceof List<?>, "the point keeps its list form");
        List<AnnotationNode> points = new ArrayList<>();
        for (Object point : (List<?>) at) points.add((AnnotationNode) point);
        return points;
    }

    private static AnnotationNode annotation(MethodNode method, String desc) {
        for (List<AnnotationNode> list : java.util.Arrays.asList(method.visibleAnnotations, method.invisibleAnnotations)) {
            if (list == null) continue;
            for (AnnotationNode annotation : list) if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    private static Object value(AnnotationNode annotation, String key) {
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (key.equals(annotation.values.get(i))) return annotation.values.get(i + 1);
        }
        return null;
    }

    private static MethodNode method(byte[] bytes, String name) {
        return node(bytes).methods.stream().filter(m -> m.name.equals(name)).findFirst().orElse(null);
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
