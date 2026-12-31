/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodTransformer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** 26.4's HUD stopped passing the frame's DeltaTracker; an old handler that reads it gets Minecraft's own timer instead. */
class MixinSuppliedArgumentsTest {

    private static final String HUD = "net/minecraft/client/gui/Hud";
    private static final String MINECRAFT = "net/minecraft/client/Minecraft";
    private static final String GUI = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String DELTA = "Lnet/minecraft/client/DeltaTracker;";
    private static final String PLAYER = "Lnet/minecraft/world/entity/player/Player;";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String OPERATION = "com/llamalad7/mixinextras/injector/wrapoperation/Operation";
    private static final String HUD_MIXIN = "com/example/mixin/HudMixin";
    private static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    private static final String GUI_OWNER = "net/minecraft/client/gui/Gui";
    private static final String BIOME_SOURCE = "net/minecraft/world/level/biome/MultiNoiseBiomeSource";
    private static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    // 26.4's ServerLevel constructor dropped the debug flag and the seed that sat before the spawner list.
    private static final String OLD_LEVEL = "(Lnet/minecraft/server/MinecraftServer;ZJLjava/util/List;Z)V";
    private static final String NEW_LEVEL = "(Lnet/minecraft/server/MinecraftServer;Ljava/util/List;Z)V";
    private static final String BLOCK_POS = "Lnet/minecraft/core/BlockPos;";
    private static final String SAMPLER = "Lnet/minecraft/world/level/biome/Climate$Sampler;";
    // 26.3's tooltip took a flag for the gap after the first line; 26.4 takes how many lines come before the gap.
    private static final String TOOLTIP_ARGS = "Lnet/minecraft/client/gui/Font;Ljava/util/List;II"
            + "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;Lnet/minecraft/resources/Identifier;";
    private static final String PIPELINE = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
    private static final String CACHE_KEY = "com/mojang/blaze3d/pipeline/PipelineCache$Key";
    private static final String COMPILED = "Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;";
    // 26.1's renderLevel took the frame's timer, a matrix, a vector and the sections; 26.4's render takes none of them.
    private static final String LEVEL_RENDERER = "net/minecraft/client/renderer/LevelRenderer";
    private static final String ALLOCATOR = "Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;";
    private static final String CAMERA_STATE = "Lnet/minecraft/client/renderer/state/level/CameraRenderState;";
    private static final String SLICE = "Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;";
    private static final String LIVE_RENDER = "(" + ALLOCATOR + "Z" + CAMERA_STATE + SLICE + "Z)V";
    private static final String OLD_RENDER_ARGS = ALLOCATOR + DELTA + "Z" + CAMERA_STATE + "Lorg/joml/Matrix4fc;" + SLICE
            + "Lorg/joml/Vector4f;Z" + "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;";
    // 26.4's furnace asks its server level for a burn time where 26.1 passed the fuel table, which Fabric mods see as Retromod's stand-in.
    private static final String FURNACE = "net/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity";
    private static final String FUEL_TABLE = "Lcom/retromod/loaderapi/fabric/v26/content/shared/LegacyFuelValues;";
    private static final String FUEL_READS = "com/retromod/legacyapi/minecraft/world/level/block/entity/LegacyFuelValueReads";
    private static final String CALLBACK_RETURNABLE = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";

    @TempDir
    Path dir;

    @Test
    @DisplayName("Item Borders' slot handler and a crosshair handler on 26.4: the timer comes from Minecraft, the rest stays in place")
    void readDeltaTrackerComesFromMinecraft() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));

        ClassNode out = read(mixins.applyPostRemapRepairs(hudMixin()));

        MethodNode crosshair = method(out, "mod$crosshair");
        assertEquals("(" + GUI + CALLBACK + ")V", crosshair.desc, "26.4's extractCrosshair takes only the extractor");
        assertEquals(List.of("extractCrosshair(" + GUI + ")V"), selector(crosshair));
        assertTimerFromMinecraft(crosshair);

        MethodNode slot = method(out, "mod$slot");
        assertEquals("(" + GUI + "II" + PLAYER + STACK + "I" + CALLBACK + ")V", slot.desc,
                "the timer sat between the position and the player, which keep their order");
        assertTimerFromMinecraft(slot);
        // The stack was slot 6 (this, extractor, x, y, timer, player) and is slot 5 once the timer is gone.
        assertTrue(loads(slot, 5), "the handler still reads the stack it was given");
        verify(out);
    }

    @Test
    @DisplayName("A screen handler on 26.4 reads the mouse position and partial tick from the extractor it still gets")
    void mouseAndTickComeFromTheExtractor() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter(SCREEN);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$render", "(" + GUI + "IIF" + CALLBACK + ")V", null, null);
        inject(mv, "extractRenderState");
        mv.visitCode();
        // Reads mouseX (slot 2) and the partial tick (slot 4), as a tooltip handler does.
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.FLOAD, 4);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode render = method(out, "mod$render");
        assertEquals("(" + GUI + CALLBACK + ")V", render.desc, "26.4's extractRenderState takes only the extractor");
        List<String> calls = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : render.instructions) {
            if (insn instanceof MethodInsnNode call) calls.add(call.name);
        }
        assertTrue(calls.contains("mouseX") && calls.contains("partialTicks"), "the read values come from the extractor: " + calls);
        assertFalse(calls.contains("mouseY"), "mouseY is never read, so nothing fills it");
        verify(out);
    }

    @Test
    @DisplayName("Points on the screen draw 26.4 called without the mouse follow the call, and a condition reads the mouse from the extractor")
    void pointsOnACallFollowIt() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        String oldCall = "L" + SCREEN + ";extractRenderStateWithTooltipAndSubtitles(" + GUI + "IIF)V";
        ClassWriter cw = mixinWriter(GUI_OWNER);
        MethodVisitor before = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$before", "(" + CALLBACK + ")V", null, null);
        point(before, INJECT, oldCall);
        before.visitCode();
        before.visitInsn(Opcodes.RETURN);
        before.visitMaxs(0, 0);
        before.visitEnd();
        MethodVisitor condition = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$condition", "(L" + SCREEN + ";" + GUI + "IIF)Z", null, null);
        point(condition, "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;", oldCall);
        condition.visitCode();
        // Reads the mouse x, slot 3 after this, the screen and the extractor.
        condition.visitVarInsn(Opcodes.ILOAD, 3);
        condition.visitInsn(Opcodes.IRETURN);
        condition.visitMaxs(0, 0);
        condition.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        String newCall = "L" + SCREEN + ";extractRenderStateWithTooltipAndSubtitles(" + GUI + ")V";
        assertEquals(newCall, atTarget(method(out, "mod$before")));
        assertEquals("(" + CALLBACK + ")V", method(out, "mod$before").desc, "an Inject handler never sees the call's arguments");
        MethodNode wrapped = method(out, "mod$condition");
        assertEquals(newCall, atTarget(wrapped));
        assertEquals("(L" + SCREEN + ";" + GUI + ")Z", wrapped.desc);
        AbstractInsnNode first = wrapped.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        assertEquals(2, ((VarInsnNode) first).var, "the extractor, which the call still passes, gives the mouse position");
        assertEquals("mouseX", ((MethodInsnNode) first.getNext()).name);
        verify(out);
    }

    @Test
    @DisplayName("On 26.3, where the HUD still passes the timer, the handlers stay exactly as written")
    void hostThatStillPassesTheTimerIsLeftAlone() throws Exception {
        byte[] original = hudMixin();
        assertSame(original, MixinSuppliedArguments.apply(original, transformer(false).getFuzzyResolver()));
    }

    @Test
    @DisplayName("A handler that drops a parameter the game cannot supply is left to the drift repair")
    void otherDroppedTypesAreDeclined() throws Exception {
        ClassWriter cw = mixinWriter();
        handler(cw, "mod$other", "(" + GUI + "Ljava/lang/String;" + CALLBACK + ")V", "extractCrosshair", 2);
        byte[] bytes = finish(cw);

        assertSame(bytes, MixinSuppliedArguments.apply(bytes, transformer(true).getFuzzyResolver()));
    }

    @Test
    @DisplayName("A wrap of the whole HUD on 26.4 drops the timer from its parameters and from what it passes to the original")
    void wrappedHudLeavesTheTimerOut() throws Exception {
        byte[] bytes = hudWrap();

        ClassNode out = read(MixinSuppliedArguments.apply(bytes, transformer(true).getFuzzyResolver()));

        MethodNode wrap = method(out, "mod$wrap");
        assertEquals("(" + GUI + "L" + OPERATION + ";)V", wrap.desc, "26.4's Hud.extractRenderState takes the extractor alone");
        List<AbstractInsnNode> code = new java.util.ArrayList<>();
        for (AbstractInsnNode insn : wrap.instructions) if (insn.getOpcode() >= 0) code.add(insn);
        // original.call(new Object[] {graphics}): the operation, size 1, the array, then the extractor at index 0.
        assertEquals(List.of(Opcodes.ALOAD, Opcodes.ICONST_1, Opcodes.ANEWARRAY, Opcodes.DUP, Opcodes.ICONST_0, Opcodes.ALOAD,
                Opcodes.AASTORE, Opcodes.INVOKEINTERFACE, Opcodes.POP, Opcodes.RETURN),
                code.stream().map(AbstractInsnNode::getOpcode).toList(), "only the extractor is passed on");
        assertEquals(1, ((VarInsnNode) code.get(5)).var, "and it is the handler's first parameter");
        verify(out);
    }

    @Test
    @DisplayName("On 26.3, where the HUD still takes the timer, a wrap of it stays exactly as written")
    void wrappedHudOn263IsLeftAlone() throws Exception {
        byte[] bytes = hudWrap();
        assertSame(bytes, MixinSuppliedArguments.apply(bytes, transformer(false).getFuzzyResolver()));
    }

    /** A 26.3 HUD mixin that wraps extractRenderState and passes the extractor and the timer on to the original. */
    private static byte[] hudWrap() {
        ClassWriter cw = mixinWriter();
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$wrap", "(" + GUI + DELTA + "L" + OPERATION + ";)V", null, null);
        AnnotationVisitor wrap = mv.visitAnnotation("Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;", true);
        AnnotationVisitor method = wrap.visitArray("method");
        method.visit(null, "extractRenderState");
        method.visitEnd();
        wrap.visitEnd();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 3);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object");
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.AASTORE);
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitInsn(Opcodes.AASTORE);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, OPERATION, "call", "([Ljava/lang/Object;)Ljava/lang/Object;", true);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        return finish(cw);
    }

    private static void assertTimerFromMinecraft(MethodNode handler) {
        AbstractInsnNode first = handler.instructions.getFirst();
        while (first != null && first.getOpcode() < 0) first = first.getNext();
        assertTrue(first instanceof MethodInsnNode call && call.owner.equals(MINECRAFT) && call.name.equals("getInstance"));
        MethodInsnNode timer = (MethodInsnNode) first.getNext();
        assertEquals("getDeltaTracker", timer.name);
        VarInsnNode store = (VarInsnNode) timer.getNext();
        assertEquals(Opcodes.ASTORE, store.getOpcode());
        assertTrue(loads(handler, store.var), "the handler reads the timer from the new local");
    }

    private RetromodTransformer transformer(boolean host264) throws Exception {
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer transformer = constructor.newInstance();
        transformer.initFuzzyResolver(hostJar(host264));
        return transformer;
    }

    private Path hostJar(boolean host264) throws Exception {
        Path jar = dir.resolve(host264 ? "client-26.4.jar" : "client-26.3.jar");
        ClassWriter hud = new ClassWriter(0);
        hud.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, HUD, null, "java/lang/Object", null);
        String timer = host264 ? "" : DELTA;
        hud.visitMethod(Opcodes.ACC_PRIVATE, "extractCrosshair", "(" + GUI + timer + ")V", null, null).visitEnd();
        hud.visitMethod(Opcodes.ACC_PRIVATE, "extractSlot", "(" + GUI + "II" + timer + PLAYER + STACK + "I)V", null, null).visitEnd();
        hud.visitMethod(Opcodes.ACC_PUBLIC, "extractRenderState", "(" + GUI + timer + ")V", null, null).visitEnd();
        ClassWriter screen = new ClassWriter(0);
        screen.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SCREEN, null, "java/lang/Object", null);
        screen.visitMethod(Opcodes.ACC_PUBLIC, "extractRenderState", "(" + GUI + (host264 ? "" : "IIF") + ")V", null, null).visitEnd();
        screen.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "extractRenderStateWithTooltipAndSubtitles",
                "(" + GUI + (host264 ? "" : "IIF") + ")V", null, null).visitEnd();
        screen.visitMethod(Opcodes.ACC_PROTECTED, "extractPanorama", "(" + GUI + (host264 ? "" : "F") + ")V", null, null).visitEnd();
        ClassWriter biomes = new ClassWriter(0);
        biomes.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, BIOME_SOURCE, null, "java/lang/Object", null);
        biomes.visitMethod(Opcodes.ACC_PUBLIC, "addDebugInfo", "(" + (host264 ? "Ljava/util/function/BiConsumer;" : "Ljava/util/List;")
                + BLOCK_POS + SAMPLER + ")V", null, null).visitEnd();
        ClassWriter gui = new ClassWriter(0);
        gui.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, GUI_OWNER, null, "java/lang/Object", null);
        gui.visitMethod(Opcodes.ACC_PUBLIC, "extractRenderState", "(" + DELTA + "ZZ)V", null, null).visitEnd();
        ClassWriter extractor = new ClassWriter(0);
        extractor.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, GUI.substring(1, GUI.length() - 1), null, "java/lang/Object", null);
        extractor.visitMethod(Opcodes.ACC_PUBLIC, "tooltip", "(" + TOOLTIP_ARGS + (host264 ? "I" : "Z") + ")V", null, null).visitEnd();
        ClassWriter cache = new ClassWriter(0);
        cache.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "com/mojang/blaze3d/pipeline/PipelineCache", null, "java/lang/Object", null);
        cache.visitMethod(Opcodes.ACC_PUBLIC, "insert", "(" + (host264 ? "L" + CACHE_KEY + ";" : PIPELINE) + COMPILED + ")V", null, null)
                .visitEnd();
        ClassWriter key = new ClassWriter(0);
        key.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, CACHE_KEY, null, "java/lang/Record", null);
        key.visitMethod(Opcodes.ACC_PUBLIC, "pipeline", "()" + PIPELINE, null, null).visitEnd();
        if (host264) {
            extractor.visitMethod(Opcodes.ACC_PUBLIC, "mouseX", "()I", null, null).visitEnd();
            extractor.visitMethod(Opcodes.ACC_PUBLIC, "mouseY", "()I", null, null).visitEnd();
            extractor.visitMethod(Opcodes.ACC_PUBLIC, "partialTicks", "()F", null, null).visitEnd();
        }
        ClassWriter levelRenderer = new ClassWriter(0);
        levelRenderer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, LEVEL_RENDERER, null, "java/lang/Object", null);
        levelRenderer.visitMethod(Opcodes.ACC_PUBLIC, "render", LIVE_RENDER, null, null).visitEnd();
        ClassWriter furnace = new ClassWriter(0);
        furnace.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, FURNACE, null, "java/lang/Object", null);
        furnace.visitMethod(Opcodes.ACC_PROTECTED, "getBurnDuration", "(L" + SERVER_LEVEL + ";" + STACK + ")I", null, null).visitEnd();
        ClassWriter minecraft = new ClassWriter(0);
        minecraft.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MINECRAFT, null, "java/lang/Object", null);
        minecraft.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "getInstance", "()L" + MINECRAFT + ";", null, null).visitEnd();
        minecraft.visitMethod(Opcodes.ACC_PUBLIC, "getDeltaTracker", "()" + DELTA, null, null).visitEnd();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
        ClassWriter level = new ClassWriter(0);
        level.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SERVER_LEVEL, null, "java/lang/Object", null);
        level.visitMethod(Opcodes.ACC_PUBLIC, "<init>", host264 ? NEW_LEVEL : OLD_LEVEL, null, null).visitEnd();
            for (ClassWriter cw : List.of(hud, minecraft, screen, extractor, gui, biomes, level, cache, key, levelRenderer, furnace)) {
                byte[] bytes = finish(cw);
                out.putNextEntry(new JarEntry(new ClassReader(bytes).getClassName() + ".class"));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return jar;
    }

    /** A 26.3 HUD mixin: a crosshair handler and a slot handler, each reading the timer and one more argument. */
    private static byte[] hudMixin() {
        ClassWriter cw = mixinWriter();
        handler(cw, "mod$crosshair", "(" + GUI + DELTA + CALLBACK + ")V", "extractCrosshair", 2);
        handler(cw, "mod$slot", "(" + GUI + "II" + DELTA + PLAYER + STACK + "I" + CALLBACK + ")V", "extractSlot", 4);
        return finish(cw);
    }

    private static ClassWriter mixinWriter() {
        return mixinWriter(HUD);
    }

    private static ClassWriter mixinWriter(String target) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, HUD_MIXIN, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, Type.getObjectType(target));
        value.visitEnd();
        mixin.visitEnd();
        return cw;
    }

    /** A HEAD handler on {@code target} that passes its parameter at {@code timerSlot}, and its last capture, to toString. */
    @Test
    @DisplayName("FancyMenu's panorama handler on 26.4 reads the partial tick from the extractor")
    void panoramaTickComesFromTheExtractor() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter(SCREEN);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$panorama", "(" + GUI + "F" + CALLBACK + ")V", null, null);
        inject(mv, "extractPanorama");
        mv.visitCode();
        mv.visitVarInsn(Opcodes.FLOAD, 2);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode panorama = method(out, "mod$panorama");
        assertEquals("(" + GUI + CALLBACK + ")V", panorama.desc, "26.4's extractPanorama takes only the extractor");
        AbstractInsnNode first = panorama.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        assertEquals(1, ((VarInsnNode) first).var, "the extractor gives the tick");
        assertEquals("partialTicks", ((MethodInsnNode) first.getNext()).name);
        verify(out);
    }

    @Test
    @DisplayName("TerraBlender's biome debug handler on 26.4 takes the name and value callback and appends to a list that forwards to it")
    void debugLinesForwardToTheCallback() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter(BIOME_SOURCE);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "addDebugInfo", "(Ljava/util/List;" + BLOCK_POS + SAMPLER + CALLBACK + ")V",
                null, null);
        inject(mv, "addDebugInfo");
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitLdcInsn("Region: terrablender:vanilla");
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/util/List", "add", "(Ljava/lang/Object;)Z", true);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode debug = method(out, "addDebugInfo");
        assertEquals("(Ljava/util/function/BiConsumer;" + BLOCK_POS + SAMPLER + CALLBACK + ")V", debug.desc,
                "the handler takes the callback 26.4 passes");
        AbstractInsnNode first = debug.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        assertEquals(1, ((VarInsnNode) first).var);
        MethodInsnNode wrap = (MethodInsnNode) first.getNext();
        assertEquals("com/retromod/legacyapi/minecraft/world/level/biome/LegacyBiomeDebugLines.of", wrap.owner + "." + wrap.name);
        int list = ((VarInsnNode) wrap.getNext()).var;
        assertTrue(loads(debug, list), "the handler appends to the forwarding list");
        verify(out);
    }

    @Test
    @DisplayName("Iceberg's tooltip handler on 26.4 takes the line count and reads whether any line has a gap after it")
    void tooltipFlagComesFromTheLineCount() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter(GUI.substring(1, GUI.length() - 1));
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$tooltip", "(" + TOOLTIP_ARGS + "Z" + CALLBACK + ")V", null, null);
        inject(mv, "tooltip");
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 7);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode tooltip = method(out, "mod$tooltip");
        assertEquals("(" + TOOLTIP_ARGS + "I" + CALLBACK + ")V", tooltip.desc, "the handler takes 26.4's line count");
        AbstractInsnNode first = tooltip.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        assertEquals(Opcodes.ILOAD, first.getOpcode());
        assertEquals(7, ((VarInsnNode) first).var, "the count comes from its own parameter");
        MethodInsnNode sign = (MethodInsnNode) first.getNext();
        assertEquals("java/lang/Integer.signum(I)I", sign.owner + "." + sign.name + sign.desc, "a count above zero is the old flag");
        int flag = ((VarInsnNode) sign.getNext()).var;
        assertTrue(readsInt(tooltip, flag), "the handler reads the flag from the new local");
        verify(out);
    }

    @Test
    @DisplayName("Polytone's pipeline cache handler on 26.4 takes the cache key and reads its pipeline")
    void pipelineComesFromTheCacheKey() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter("com/mojang/blaze3d/pipeline/PipelineCache");
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "poly$recordInserted", "(" + PIPELINE + COMPILED + CALLBACK + ")V",
                null, null);
        inject(mv, "insert");
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Objects", "requireNonNull", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode insert = method(out, "poly$recordInserted");
        assertEquals("(L" + CACHE_KEY + ";" + COMPILED + CALLBACK + ")V", insert.desc, "the handler takes 26.4's key");
        AbstractInsnNode first = insert.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        assertEquals(1, ((VarInsnNode) first).var);
        MethodInsnNode pipeline = (MethodInsnNode) first.getNext();
        assertEquals(CACHE_KEY + ".pipeline", pipeline.owner + "." + pipeline.name, "the key's pipeline is what 26.3 passed");
        assertTrue(loads(insert, ((VarInsnNode) pipeline.getNext()).var), "the handler reads the pipeline from the new local");
        verify(out);
    }

    @Test
    @DisplayName("Not Enough Animations' level render handler on 26.4 reads Minecraft's timer and drops what it never read")
    void levelRenderTimerComesFromMinecraft() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter(LEVEL_RENDERER);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "mod$render", "(" + OLD_RENDER_ARGS + CALLBACK + ")V", null, null);
        inject(mv, "render");
        mv.visitCode();
        // Reads the timer (slot 2) and the camera state (slot 4).
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ALOAD, 4);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode render = method(out, "mod$render");
        assertEquals("(" + ALLOCATOR + "Z" + CAMERA_STATE + SLICE + "Z" + CALLBACK + ")V", render.desc,
                "the timer is filled in, and the unread matrix, vector and sections are dropped");
        assertEquals(List.of("render" + LIVE_RENDER), selector(render));
        assertTimerFromMinecraft(render);
        assertTrue(loads(render, 3), "the camera state moves from slot 4 to slot 3");
        verify(out);
    }

    @Test
    @DisplayName("Collective's furnace fuel hook on 26.4 takes the server level and reads a fuel table bound to its own furnace")
    void furnaceFuelTableIsBoundToTheFurnace() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter(FURNACE);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "mod$burnDuration", "(" + FUEL_TABLE + STACK + CALLBACK_RETURNABLE + ")V",
                null, null);
        inject(mv, "getBurnDuration");
        mv.visitCode();
        // Reads the table's burn time for the stack, as the old hook did before handing it to its event.
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, FUEL_READS, "burnDuration", "(Ljava/lang/Object;" + STACK + ")I", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode hook = method(out, "mod$burnDuration");
        String live = "(L" + SERVER_LEVEL + ";" + STACK + ")I";
        assertEquals("(L" + SERVER_LEVEL + ";" + STACK + CALLBACK_RETURNABLE + ")V", hook.desc, "the hook takes 26.4's server level");
        assertEquals(List.of("getBurnDuration" + live), selector(hook));
        AbstractInsnNode first = hook.instructions.getFirst();
        while (first.getOpcode() < 0) first = first.getNext();
        assertEquals(0, ((VarInsnNode) first).var, "the table is bound to the furnace the hook runs in");
        assertEquals(1, ((VarInsnNode) first.getNext()).var, "and to the level the host passed");
        MethodInsnNode bind = (MethodInsnNode) first.getNext().getNext();
        assertEquals("com/retromod/loaderapi/fabric/v26/content/LegacyFuelTables.furnaceFuelValues(Ljava/lang/Object;Ljava/lang/Object;)"
                + FUEL_TABLE, bind.owner + "." + bind.name + bind.desc);
        assertTrue(loads(hook, ((VarInsnNode) bind.getNext()).var), "the hook reads its burn time from the bound table");
        verify(out);
    }

    private static boolean readsInt(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ILOAD && var.var == slot) return true;
        }
        return false;
    }

    @Test
    @DisplayName("Alternate Current's ServerLevel constructor hook on 26.4 loses the flag and seed it never read")
    void constructorHookLosesUnreadArguments() throws Exception {
        MixinCompatibilityTransformer mixins = new MixinCompatibilityTransformer(transformer(true));
        ClassWriter cw = mixinWriter(SERVER_LEVEL);
        String old = OLD_LEVEL.substring(0, OLD_LEVEL.indexOf(')'));
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "mod$init", old + CALLBACK + ")V", null, null);
        AnnotationVisitor inject = mv.visitAnnotation(INJECT, true);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, "<init>");
        method.visitEnd();
        AnnotationVisitor at = inject.visitArray("at");
        AnnotationVisitor tail = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        tail.visit("value", "TAIL");
        tail.visitEnd();
        at.visitEnd();
        inject.visitEnd();
        mv.visitCode();
        // Reads the server, slot 1, and the last flag, slot 6 (this, server, flag, seed in two slots, list).
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.ILOAD, 6);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();

        ClassNode out = read(mixins.applyPostRemapRepairs(finish(cw)));

        MethodNode hook = method(out, "mod$init");
        assertEquals(NEW_LEVEL.substring(0, NEW_LEVEL.indexOf(')')) + CALLBACK + ")V", hook.desc);
        assertTrue(loads(hook, 1), "the server keeps its slot");
        boolean flag = false;
        for (AbstractInsnNode insn : hook.instructions) {
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ILOAD) flag = var.var == 3;
        }
        assertTrue(flag, "the last flag moves from slot 6 to slot 3");
        verify(out);
    }

    @Test
    @DisplayName("The forwarding list hands each 26.3 line to the callback as a name and a value")
    void debugLineSplitsAtItsSeparator() {
        List<String> seen = new java.util.ArrayList<>();
        List<String> lines = com.retromod.legacyapi.minecraft.world.level.biome.LegacyBiomeDebugLines.of(
                (name, value) -> seen.add(name + "=" + value));
        lines.add("Region: terrablender:vanilla");
        lines.add("Uniqueness 3");
        assertEquals(List.of("Region=terrablender:vanilla", "Uniqueness 3="), seen);
    }

    private static void handler(ClassWriter cw, String name, String desc, String target, int timerSlot) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PRIVATE, name, desc, null, null);
        inject(mv, target);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, timerSlot);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "toString", "()Ljava/lang/String;", false);
        mv.visitInsn(Opcodes.POP);
        Type[] args = Type.getArgumentTypes(desc);
        int slot = 1;
        int lastObject = -1;
        for (int i = 0; i < args.length - 1; i++) {
            if (args[i].getSort() == Type.OBJECT && i != 0) lastObject = slot;
            slot += args[i].getSize();
        }
        if (lastObject != timerSlot && lastObject > 0) {
            mv.visitVarInsn(Opcodes.ALOAD, lastObject);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "toString", "()Ljava/lang/String;", false);
            mv.visitInsn(Opcodes.POP);
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** An injector on Gui's extractRenderState at a call to {@code call}, its point written as a list. */
    private static void point(MethodVisitor mv, String injector, String call) {
        AnnotationVisitor annotation = mv.visitAnnotation(injector, false);
        AnnotationVisitor method = annotation.visitArray("method");
        method.visit(null, "extractRenderState");
        method.visitEnd();
        AnnotationVisitor ats = annotation.visitArray("at");
        AnnotationVisitor at = ats.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "INVOKE");
        at.visit("target", call);
        at.visitEnd();
        ats.visitEnd();
        annotation.visitEnd();
    }

    private static String atTarget(MethodNode handler) {
        for (AnnotationNode annotation : handler.invisibleAnnotations) {
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (!"at".equals(annotation.values.get(i))) continue;
                AnnotationNode at = (AnnotationNode) ((List<?>) annotation.values.get(i + 1)).get(0);
                for (int j = 0; j < at.values.size(); j += 2) {
                    if ("target".equals(at.values.get(j))) return (String) at.values.get(j + 1);
                }
            }
        }
        return null;
    }

    /** A HEAD {@code @Inject} on {@code target}. */
    private static void inject(MethodVisitor mv, String target) {
        AnnotationVisitor inject = mv.visitAnnotation(INJECT, false);
        AnnotationVisitor method = inject.visitArray("method");
        method.visit(null, target);
        method.visitEnd();
        AnnotationVisitor at = inject.visitArray("at");
        AnnotationVisitor head = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        head.visit("value", "HEAD");
        head.visitEnd();
        at.visitEnd();
        inject.visitEnd();
    }

    private static byte[] finish(ClassWriter cw) {
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    private static boolean loads(MethodNode method, int slot) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof VarInsnNode var && var.getOpcode() == Opcodes.ALOAD && var.var == slot) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<String> selector(MethodNode handler) {
        for (AnnotationNode annotation : handler.invisibleAnnotations) {
            if (!annotation.desc.equals(INJECT)) continue;
            for (int i = 0; i < annotation.values.size(); i += 2) {
                if (annotation.values.get(i).equals("method")) return (List<String>) annotation.values.get(i + 1);
            }
        }
        return null;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_ABSTRACT) == 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
    }
}
