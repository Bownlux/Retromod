/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import java.util.List;
import java.util.Locale;

import static org.objectweb.asm.Opcodes.*;

/** NeoForge 26.3's HUD layer events, scroll panels, creative pages, section geometry and enum argument, on NeoForge 26.4. */
public final class LegacyNeoForgeGui264 {

    static final String LAYER_EVENT = "net/neoforged/neoforge/client/event/RenderGuiLayerEvent";
    static final String HELPER = "com/retromod/generated/LegacyGuiLayerEvents264";
    static final String LAYER_ARGS = "Lnet/minecraft/resources/Identifier;Lnet/neoforged/neoforge/client/gui/GuiLayer;";
    static final String GRAPHICS = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    static final String TRACKER = "Lnet/minecraft/client/DeltaTracker;";
    static final String OLD_LAYER_DESC = "(" + GRAPHICS + TRACKER + LAYER_ARGS + ")V";
    static final String NEW_LAYER_DESC = "(" + GRAPHICS + LAYER_ARGS + ")V";
    static final List<String> LAYER_KINDS = List.of("Pre", "Post");
    static final String OLD_PAGE = "net/neoforged/neoforge/client/gui/CreativeTabsScreenPage";
    static final String PAGE = RebuiltApiClasses.ROOT + "neoforge/client/gui/LegacyCreativeTabsScreenPage";
    static final String CREATIVE_PAGES = RebuiltApiClasses.ROOT + "neoforge/client/gui/LegacyCreativePages";
    static final String SECTION_CONTEXT = "net/neoforged/neoforge/client/event/AddSectionGeometryEvent$SectionRenderingContext";
    static final String SECTION_BUFFERS = RebuiltApiClasses.ROOT + "neoforge/client/event/LegacySectionBuffers";
    static final String ENUM_ARGUMENT = "net/neoforged/neoforge/server/command/EnumArgument";
    static final String REBUILT_ENUM_ARGUMENT = RebuiltApiClasses.ROOT + "neoforge/server/command/LegacyEnumArgument";

    private LegacyNeoForgeGui264() {}

    /** The NeoForge 26.4 shim calls this. */
    public static void register(RetromodTransformer t) {
        // A layer event an old mod posts itself, as a HUD cache does, is built without the tracker 26.4's events dropped.
        t.registerSyntheticClass(HELPER, generateHelper());
        for (String kind : LAYER_KINDS) {
            String event = LAYER_EVENT + "$" + kind;
            t.registerConstructorRedirect(event, OLD_LAYER_DESC, HELPER, kind.toLowerCase(Locale.ROOT),
                    "(" + GRAPHICS + TRACKER + LAYER_ARGS + ")L" + event + ";");
        }
        // A mixin handler on the layer manager that captured the tracker reads the frame's tracker instead.
        t.enablePostProcess(LegacyLayerMixinHandlers264.FLAG);
        // A scroll panel subclass's old draw overrides get the forms 26.4's panel calls.
        t.enablePostProcess(LegacyScrollPanelAdapter.FLAG);
        registerCreativePages(t);
        // 26.4's section geometry takes whole quads; an old renderer writes vertices into a consumer that builds them.
        RebuiltApiClasses.registerTree(t, SECTION_BUFFERS);
        String layer = "Lnet/minecraft/client/renderer/chunk/ChunkSectionLayer;";
        t.registerMethodRedirect(SECTION_CONTEXT, "getOrCreateChunkBuffer", "(" + layer + ")Lcom/mojang/blaze3d/vertex/VertexConsumer;",
                SECTION_BUFFERS, "getOrCreateChunkBuffer", "(L" + SECTION_CONTEXT + ";" + layer + ")Lcom/mojang/blaze3d/vertex/VertexConsumer;",
                true);
        // 26.4 removed the enum argument; the rebuilt one parses and suggests the same constant names.
        RebuiltApiClasses.registerTree(t, REBUILT_ENUM_ARGUMENT);
        t.registerClassRedirect(ENUM_ARGUMENT, REBUILT_ENUM_ARGUMENT);
    }

    // 26.4 keeps the creative screen's pages in a page manager; old page calls read it through the rebuilt pages.
    private static void registerCreativePages(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, CREATIVE_PAGES);
        t.registerClassRedirect(OLD_PAGE, PAGE);
        String screen = LegacyCreativePagesAdapter.SCREEN;
        // A call compiled against 26.3 names NeoForge's page until the class redirect rewrites it, so both spellings register.
        for (String page : new String[] {"L" + OLD_PAGE + ";", "L" + PAGE + ";"}) {
            t.registerMethodRedirect(screen, "setCurrentPage", "(" + page + ")V", CREATIVE_PAGES, "setCurrentPage",
                    "(Ljava/lang/Object;L" + PAGE + ";)V", true);
            t.registerMethodRedirect(screen, "getCurrentPage", "()" + page, CREATIVE_PAGES, "getCurrentPage",
                    "(Ljava/lang/Object;)L" + PAGE + ";", true);
        }
        // An accessor of the screen's page list is replaced by the rebuilt pages.
        t.enablePostProcess(LegacyCreativePagesAdapter.FLAG);
    }

    /** {@code pre(...)} and {@code post(...)}: the 26.4 layer event from the graphics, name and layer. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (String kind : LAYER_KINDS) {
            String event = LAYER_EVENT + "$" + kind;
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, kind.toLowerCase(Locale.ROOT),
                    "(" + GRAPHICS + TRACKER + LAYER_ARGS + ")L" + event + ";", null, null);
            mv.visitCode();
            mv.visitTypeInsn(NEW, event);
            mv.visitInsn(DUP);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 2);
            mv.visitVarInsn(ALOAD, 3);
            mv.visitMethodInsn(INVOKESPECIAL, event, "<init>", NEW_LAYER_DESC, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
