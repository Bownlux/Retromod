/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.util.McReflect;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

import static org.objectweb.asm.Opcodes.*;

/** GUI drawing that Forge mods for 1.19.4 and older did with a pose stack, on Forge and NeoForge 1.20 to 1.21.1. */
public final class LegacyPoseGraphicsBridge {

    /** Turns on {@link LegacyPoseGraphicsAdapter} for mods known to be from before 1.20. */
    public static final String FLAG = "legacy-pose-graphics";
    static final String HELPER = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyPoseGraphics";
    static final String BASE = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyGuiComponentBase";
    static final String BACKGROUNDS_120 = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyPoseBackgrounds120";
    static final String BACKGROUNDS_1202 = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyPoseBackgrounds1202";
    /**
     * The failure guards: the shared builder's open batch up to 1.20.6, the shared tesselator's memory on 1.21 and 1.21.1.
     * The 1.20 one is generated, since its builder calls clash with the 1.21 builder the legacyapi stubs describe.
     */
    static final String GUARD_120 = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyPoseGuard120";
    static final String GUARD_121 = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyPoseGuard121";
    static final String EVENTS = "com/retromod/generated/LegacyPoseGuiEvents";

    static final String FIRST_HOST = "1.20";
    /** The first host this bridge leaves alone: 1.21.2 changed how GuiGraphics draws textures. */
    static final String END_HOST = "1.21.2";
    /** The first version whose mods use GuiGraphics; only mods known to be older take the screen bridges. */
    static final String FIRST_GRAPHICS_MOD = "1.20";
    /** The first host whose screens draw their own background in render. */
    static final String BACKGROUND_IN_RENDER_HOST = "1.20.2";
    /** The first host without the tesselator's shared builder: 1.21 builds each batch from the tesselator's own memory. */
    static final String TESSELATOR_MEMORY_HOST = "1.21";

    static final String POSE = "Lcom/mojang/blaze3d/vertex/PoseStack;";
    static final String FONT = "Lnet/minecraft/client/gui/Font;";
    static final String OBJECT = "Ljava/lang/Object;";
    static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    static final String SPRITE = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;";
    static final String ID = "Lnet/minecraft/resources/ResourceLocation;";
    static final String GUI_COMPONENT = "net/minecraft/client/gui/GuiComponent";
    static final String ABSTRACT_GUI = "net/minecraft/client/gui/AbstractGui";
    static final String GUI_GRAPHICS = "net/minecraft/client/gui/GuiGraphics";
    static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    static final String ITEM_RENDERER = "net/minecraft/client/renderer/entity/ItemRenderer";
    static final String TEXTURE_MANAGER = "net/minecraft/client/renderer/texture/TextureManager";
    static final String RENDER_SYSTEM = "com/mojang/blaze3d/systems/RenderSystem";
    static final String[] TEXTS = {"Ljava/lang/String;", "Lnet/minecraft/network/chat/Component;",
            "Lnet/minecraft/util/FormattedCharSequence;"};

    /** Classes old code called the GuiComponent helpers through: the removed bases, the host's GuiGraphics, and host subclasses. */
    static final String[] DRAW_OWNERS = {GUI_COMPONENT, ABSTRACT_GUI, GUI_GRAPHICS, "net/minecraft/client/gui/Gui", SCREEN,
            "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen",
            "net/minecraft/client/gui/components/AbstractWidget", "net/minecraftforge/client/gui/overlay/ForgeGui"};

    /** Host types with an old {@code render(pose, x, y, delta)} that old code called on a screen or widget it held. */
    static final String[] RENDERABLES = {SCREEN, "net/minecraft/client/gui/components/Renderable",
            "net/minecraft/client/gui/components/AbstractWidget", "net/minecraft/client/gui/components/AbstractButton",
            "net/minecraft/client/gui/components/Button", "net/minecraft/client/gui/components/ImageButton",
            "net/minecraft/client/gui/components/Checkbox", "net/minecraft/client/gui/components/CycleButton",
            "net/minecraft/client/gui/components/EditBox", "net/minecraft/client/gui/components/AbstractSliderButton",
            "net/minecraft/client/gui/components/AbstractSelectionList", "net/minecraft/client/gui/components/ObjectSelectionList",
            "net/minecraft/client/gui/components/ContainerObjectSelectionList", "net/minecraft/client/gui/components/OptionsList",
            "net/minecraft/client/gui/screens/controls/KeyBindsList", "net/minecraft/client/gui/screens/options/controls/KeyBindsList",
            "net/minecraft/client/gui/screens/recipebook/RecipeBookComponent"};

    /** GUI events, each with the getter for its GuiGraphics and the subclasses old code named it through. */
    static final String[][] GUI_EVENTS = {
            {"getGuiGraphics", "client/event/RenderGuiEvent", "client/event/RenderGuiEvent$Pre", "client/event/RenderGuiEvent$Post"},
            {"getGuiGraphics", "client/event/RenderGuiOverlayEvent", "client/event/RenderGuiOverlayEvent$Pre",
                    "client/event/RenderGuiOverlayEvent$Post"},
            {"getGuiGraphics", "client/event/RenderGuiLayerEvent", "client/event/RenderGuiLayerEvent$Pre",
                    "client/event/RenderGuiLayerEvent$Post"},
            {"getGuiGraphics", "client/event/ScreenEvent$Render", "client/event/ScreenEvent$Render$Pre",
                    "client/event/ScreenEvent$Render$Post"},
            {"getGuiGraphics", "client/event/ScreenEvent$BackgroundRendered"},
            {"getGuiGraphics", "client/event/ContainerScreenEvent$Render", "client/event/ContainerScreenEvent$Render$Foreground",
                    "client/event/ContainerScreenEvent$Render$Background"},
            {"getGuiGraphics", "client/event/CustomizeGuiOverlayEvent", "client/event/CustomizeGuiOverlayEvent$BossEventProgress",
                    "client/event/CustomizeGuiOverlayEvent$DebugText", "client/event/CustomizeGuiOverlayEvent$Chat"},
            {"getGraphics", "client/event/RenderTooltipEvent", "client/event/RenderTooltipEvent$Pre",
                    "client/event/RenderTooltipEvent$Color"}};

    /** Events that still hand out a pose stack, which 1.17 renamed from {@code getMatrixStack}. */
    static final String[] WORLD_POSE_EVENTS = {"client/event/RenderHandEvent", "client/event/RenderArmEvent",
            "client/event/RenderPlayerEvent", "client/event/RenderPlayerEvent$Pre", "client/event/RenderPlayerEvent$Post",
            "client/event/RenderLivingEvent", "client/event/RenderLivingEvent$Pre", "client/event/RenderLivingEvent$Post",
            "client/event/RenderItemInFrameEvent"};

    static final String[] LOADER_PACKAGES = {"net/minecraftforge/", "net/neoforged/neoforge/"};

    private LegacyPoseGraphicsBridge() {}

    /** Whether this bridge, not the 1.20 quad bridge or the reflective GuiComponent shim, owns old pose-stack GUI calls here. */
    public static boolean covers(String host) {
        return covers(host, McReflect.isNeoForge() || McReflect.isForgeTarget());
    }

    static boolean covers(String host, boolean forgeFamily) {
        return forgeFamily && host != null
                && RetromodVersion.compareMcVersions(host, FIRST_HOST) >= 0
                && RetromodVersion.compareMcVersions(host, END_HOST) < 0;
    }

    /** Whether a mod of this version takes the screen bridges: only one known to be from before 1.20. */
    public static boolean oldMod(String modVersion) {
        return modVersion != null && RetromodVersion.compareMcVersions(modVersion, FIRST_GRAPHICS_MOD) < 0;
    }

    /** Whether the host's screens draw their background in render, as from 1.20.2. */
    static boolean backgroundInRender(String host) {
        return RetromodVersion.compareMcVersions(host, BACKGROUND_IN_RENDER_HOST) >= 0;
    }

    /** The guard whose mark and oldFailed the adapter calls around an old method on this host. */
    static String guardClass(String host) {
        return host != null && RetromodVersion.compareMcVersions(host, TESSELATOR_MEMORY_HOST) >= 0 ? GUARD_121 : GUARD_120;
    }

    public static void register(RetromodTransformer transformer) {
        String host = RetromodVersion.TARGET_MC_VERSION;
        if (!covers(host)) return;
        String backgrounds = backgroundInRender(host) ? BACKGROUNDS_1202 : BACKGROUNDS_120;
        RebuiltApiClasses.registerTree(transformer, HELPER);
        RebuiltApiClasses.registerTree(transformer, BASE);
        RebuiltApiClasses.registerTree(transformer, backgrounds);
        if (guardClass(host).equals(GUARD_120)) {
            transformer.registerSyntheticClass(GUARD_120, generateGuard120());
        } else {
            RebuiltApiClasses.registerTree(transformer, GUARD_121);
        }
        transformer.enablePostProcess(FLAG);

        registerBases(transformer);
        registerDraws(transformer);
        registerFonts(transformer);
        registerTextures(transformer);
        registerItems(transformer);
        registerScreens(transformer, backgrounds);
        // NeoForge 1.20.1 is a Forge fork and keeps Forge's packages.
        boolean neoPackages = McReflect.isNeoForge() && RetromodVersion.compareMcVersions(host, "1.20.2") >= 0;
        registerEvents(transformer, neoPackages ? "net/neoforged/neoforge/" : "net/minecraftforge/", ClassResourceInspector::read);
    }

    /** Old classes that extended GuiComponent, or AbstractGui before 1.17, extend the rebuilt base instead. */
    static void registerBases(RetromodTransformer t) {
        // Mixins keep their written superclass: Mixin checks it against the target's own hierarchy.
        t.registerSuperclassRebaseSkippingMixins(GUI_COMPONENT, BASE);
        // The MCP name table moves AbstractGui onto GuiGraphics, so only a class written as extending AbstractGui moves.
        t.registerRedirectedSubclassRebase(ABSTRACT_GUI, GUI_GRAPHICS, BASE);
        t.registerSuperclassRebaseSkippingMixins(ABSTRACT_GUI, BASE);
        // This adds only the mixin skip: the redirected-subclass entry above still decides which GuiGraphics subclasses move.
        t.registerSuperclassRebaseSkippingMixins(GUI_GRAPHICS, BASE);
        String[] constants = {"BACKGROUND_LOCATION", "STATS_ICON_LOCATION", "GUI_ICONS_LOCATION"};
        for (String owner : new String[] {GUI_COMPONENT, ABSTRACT_GUI, GUI_GRAPHICS}) {
            for (String constant : constants) {
                t.registerFieldRedirect(owner, constant, ID, BASE, constant, ID);
            }
        }
    }

    /** The GuiComponent helpers, static and instance, through every class old code named them with. */
    static void registerDraws(RetromodTransformer t) {
        String ints6 = "IIIIII";
        for (String owner : DRAW_OWNERS) {
            // Statics keep their descriptor, so a static call that names a mod subclass still matches.
            for (String desc : new String[] {"(" + POSE + "IIIFFIIII)V", "(" + POSE + "IIIIFFIIII)V", "(" + POSE + "IIFFIIII)V",
                    "(" + POSE + "IIIII" + SPRITE + ")V"}) {
                t.registerInheritedMethodRedirect(owner, "blit", desc, HELPER, "blit", desc);
            }
            t.registerInheritedMethodRedirect(owner, "fill", "(" + POSE + "IIIII)V", HELPER, "fill", "(" + POSE + "IIIII)V");
            for (String text : TEXTS) {
                for (String name : new String[] {"drawString", "drawCenteredString"}) {
                    String desc = "(" + POSE + FONT + text + "III)V";
                    t.registerInheritedMethodRedirect(owner, name, desc, HELPER, name, desc);
                }
            }
            // The instance helpers take the receiver first, for its blit offset.
            t.registerInheritedMethodRedirect(owner, "blit", "(" + POSE + ints6 + ")V",
                    HELPER, "blitInstance", "(" + OBJECT + POSE + ints6 + ")V");
            t.registerInheritedMethodRedirect(owner, "fillGradient", "(" + POSE + ints6 + ")V",
                    HELPER, "fillGradient", "(" + OBJECT + POSE + ints6 + ")V");
            for (String line : new String[] {"hLine", "vLine"}) {
                t.registerInheritedMethodRedirect(owner, line, "(" + POSE + "IIII)V", HELPER, line, "(" + OBJECT + POSE + "IIII)V");
            }
            t.registerInheritedMethodRedirect(owner, "getBlitOffset", "()I", HELPER, "getBlitOffset", "(" + OBJECT + ")I");
            t.registerInheritedMethodRedirect(owner, "setBlitOffset", "(I)V", HELPER, "setBlitOffset", "(" + OBJECT + "I)V");
        }
    }

    /** {@code Font.draw} and {@code drawShadow} with a pose stack. */
    static void registerFonts(RetromodTransformer t) {
        String font = "net/minecraft/client/gui/Font";
        for (String text : TEXTS) {
            t.registerMethodRedirect(font, "draw", "(" + POSE + text + "FFI)I", HELPER, "fontDraw", "(" + FONT + POSE + text + "FFI)I", true);
            t.registerMethodRedirect(font, "drawShadow", "(" + POSE + text + "FFI)I",
                    HELPER, "fontDrawShadow", "(" + FONT + POSE + text + "FFI)I", true);
        }
        t.registerMethodRedirect(font, "drawShadow", "(" + POSE + TEXTS[0] + "FFIZ)I",
                HELPER, "fontDrawShadow", "(" + FONT + POSE + TEXTS[0] + "FFIZ)I", true);
    }

    /** The texture binds and tint old GUI code set before a blit, remembered for the next one. */
    static void registerTextures(RetromodTransformer t) {
        // Gone from the host, so every mod's call takes it.
        t.registerMethodRedirect(TEXTURE_MANAGER, "bind", "(" + ID + ")V", HELPER, "bindTexture", "(" + OBJECT + ID + ")V", true);
        t.registerMethodRedirect(RENDER_SYSTEM, "color4f", "(FFFF)V", HELPER, "color4f", "(FFFF)V");
        for (String name : new String[] {"color4f", "_color4f"}) {
            t.registerMethodRedirect("com/mojang/blaze3d/platform/GlStateManager", name, "(FFFF)V", HELPER, "color4f", "(FFFF)V");
        }
        // Still on the host, so only an old mod's call is watched; the helper makes the same call.
        t.registerMethodRedirect(TEXTURE_MANAGER, "bindForSetup", "(" + ID + ")V",
                HELPER, "bindForSetup", "(L" + TEXTURE_MANAGER + ";" + ID + ")V", true);
        t.limitRedirectToModsBefore(TEXTURE_MANAGER, "bindForSetup", "(" + ID + ")V", FIRST_GRAPHICS_MOD);
        t.registerMethodRedirect(RENDER_SYSTEM, "setShaderTexture", "(I" + ID + ")V", HELPER, "setShaderTexture", "(I" + ID + ")V");
        t.limitRedirectToModsBefore(RENDER_SYSTEM, "setShaderTexture", "(I" + ID + ")V", FIRST_GRAPHICS_MOD);
    }

    /** The item draws 1.20 moved from ItemRenderer to GuiGraphics, and the item z offset field. */
    static void registerItems(RetromodTransformer t) {
        String entity = "Lnet/minecraft/world/entity/LivingEntity;";
        String[][] draws = {
                {"renderGuiItem", "(" + STACK + "II)V"},
                {"renderAndDecorateFakeItem", "(" + STACK + "II)V"},
                {"renderAndDecorateItem", "(" + STACK + "II)V"},
                {"renderAndDecorateItem", "(" + STACK + "III)V"},
                {"renderAndDecorateItem", "(" + STACK + "IIII)V"},
                {"renderAndDecorateItem", "(" + entity + STACK + "III)V"},
                {"renderAndDecorateItem", "(" + entity + STACK + "II)V"},
                {"renderGuiItemDecorations", "(" + FONT + STACK + "II)V"},
                {"renderGuiItemDecorations", "(" + FONT + STACK + "IILjava/lang/String;)V"}};
        for (String[] draw : draws) {
            t.registerMethodRedirect(ITEM_RENDERER, draw[0], draw[1], HELPER, draw[0], "(" + OBJECT + draw[1].substring(1), true);
        }
        t.registerFieldStaticBridge(ITEM_RENDERER, "blitOffset", HELPER,
                "itemBlitOffset", "(" + OBJECT + ")F", "setItemBlitOffset", "(" + OBJECT + "F)V");
    }

    /** Calls old code made on a screen or widget it held; its own overrides are {@link LegacyPoseGraphicsAdapter}'s. */
    static void registerScreens(RetromodTransformer t, String backgrounds) {
        // A super call stays for the adapter, which turns it into the host's own method.
        String render = "(" + POSE + "IIF)V";
        for (String owner : RENDERABLES) {
            t.registerWrappingMethodRedirect(owner, "render", render, HELPER, "render",
                    "(Lnet/minecraft/client/gui/components/Renderable;" + render.substring(1));
        }
        // The recipe book's other draws, and a tooltip image another component draws.
        String book = "net/minecraft/client/gui/screens/recipebook/RecipeBookComponent";
        t.registerWrappingMethodRedirect(book, "renderGhostRecipe", "(" + POSE + "IIZF)V", HELPER, "renderGhostRecipe",
                "(L" + book + ";" + POSE + "IIZF)V");
        t.registerWrappingMethodRedirect(book, "renderTooltip", "(" + POSE + "IIII)V", HELPER, "renderTooltip",
                "(L" + book + ";" + POSE + "IIII)V");
        String component = "net/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent";
        String image = "(" + FONT + "II" + POSE + "L" + ITEM_RENDERER + ";I)V";
        t.registerWrappingMethodRedirect(component, "renderImage", image, HELPER, "renderImage", "(L" + component + ";" + image.substring(1));
        // The background helpers call the screen back, so only a call on a screen it holds is taken here.
        for (String desc : new String[] {"(" + POSE + ")V", "(" + POSE + "I)V"}) {
            t.registerWrappingMethodRedirect(SCREEN, "renderBackground", desc, backgrounds, "renderBackground",
                    "(" + OBJECT + desc.substring(1));
        }
        t.registerInheritedMethodRedirect(SCREEN, "renderDirtBackground", "(I)V", backgrounds, "renderDirtBackground",
                "(" + OBJECT + "I)V");
        String text = "Lnet/minecraft/network/chat/Component;";
        String list = "Ljava/util/List;";
        String optional = "Ljava/util/Optional;";
        String[][] tooltips = {
                {"renderTooltip", text + "II"},
                {"renderTooltip", list + "II"},
                {"renderTooltip", list + optional + "II"},
                {"renderTooltip", list + optional + "II" + FONT + STACK},
                {"renderTooltip", STACK + "II"},
                {"renderComponentTooltip", list + "II"},
                {"renderComponentHoverEffect", "Lnet/minecraft/network/chat/Style;II"}};
        for (String[] tooltip : tooltips) {
            t.registerInheritedMethodRedirect(SCREEN, tooltip[0], "(" + POSE + tooltip[1] + ")V",
                    HELPER, tooltip[0], "(" + OBJECT + POSE + tooltip[1] + ")V");
        }
    }

    /** The old pose stack getters of GUI events, and the 1.16 name of the ones that still have one. */
    static void registerEvents(RetromodTransformer t, String hostPackage, java.util.function.Function<String, ClassNode> host) {
        List<String[]> generated = new ArrayList<>();
        String pose = "()" + POSE;
        for (String[] family : GUI_EVENTS) {
            String declared = hostPackage + family[1];
            // A readable host without the event or its getter gets none; an unreadable one, offline, takes the list.
            if (!hostHas(host, declared, family[0])) continue;
            generated.add(new String[] {declared, family[0]});
            for (String loader : LOADER_PACKAGES) {
                for (int i = 1; i < family.length; i++) {
                    for (String getter : new String[] {"getPoseStack", "getMatrixStack"}) {
                        t.registerMethodRedirect(loader + family[i], getter, pose, EVENTS, "pose", "(L" + declared + ";)" + POSE, true);
                    }
                }
            }
        }
        for (String event : WORLD_POSE_EVENTS) {
            if (!hostHas(host, hostPackage + event, "getPoseStack")) continue;
            for (String loader : LOADER_PACKAGES) {
                t.registerMethodRedirect(loader + event, "getMatrixStack", pose, hostPackage + event, "getPoseStack", pose);
            }
        }
        t.registerSyntheticClass(EVENTS, generateEvents(generated));
    }

    private static boolean hostHas(java.util.function.Function<String, ClassNode> host, String owner, String getter) {
        ClassNode anchor = host.apply(SCREEN);
        if (anchor == null) return true;
        for (ClassNode type = host.apply(owner); type != null; type = type.superName == null ? null : host.apply(type.superName)) {
            for (MethodNode method : type.methods) {
                if (method.name.equals(getter) && method.desc.startsWith("()")) return true;
            }
        }
        return false;
    }

    /**
     * {@code class LegacyPoseGuard120}: the failure guard of 1.20 to 1.20.6. Old code batches on the tesselator's shared
     * builder there, and only end() clears its building flag, so a batch an old method began and never ended would make
     * the game's next draw throw "Already building!". mark notes whether a batch was already open, and oldFailed ends and
     * releases one the old method left (release rewinds the builder), then hands the rest to the helper.
     */
    static byte[] generateGuard120() {
        String tesselator = "com/mojang/blaze3d/vertex/Tesselator";
        String builder = "com/mojang/blaze3d/vertex/BufferBuilder";
        String rendered = builder + "$RenderedBuffer";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
            @Override
            protected String getCommonSuperClass(String first, String second) {
                // Minecraft is not on Retromod's classpath when this class is generated.
                return "java/lang/Object";
            }
        };
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, GUARD_120, null, "java/lang/Object", null);
        // mark(pose): the helper's mark, with whether the shared builder is mid-batch now.
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "mark", "(" + POSE + ")" + OBJECT, null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        sharedBuilder(mv, tesselator, builder);
        mv.visitMethodInsn(INVOKEVIRTUAL, builder, "building", "()Z", false);
        mv.visitMethodInsn(INVOKESTATIC, HELPER, "mark", "(" + POSE + "Z)" + OBJECT, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        // oldFailed(owner, method, failure, pose, mark).
        String failed = "(" + OBJECT + "Ljava/lang/String;Ljava/lang/Throwable;" + POSE + OBJECT + ")V";
        mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "oldFailed", failed, null, null);
        mv.visitCode();
        Label tryStart = new Label();
        Label tryEnd = new Label();
        Label notEnded = new Label();
        Label done = new Label();
        mv.visitTryCatchBlock(tryStart, tryEnd, notEnded, "java/lang/RuntimeException");
        // A batch is the old method's when the builder is building now and was not at the mark.
        sharedBuilder(mv, tesselator, builder);
        mv.visitVarInsn(ASTORE, 5);
        mv.visitVarInsn(ALOAD, 5);
        mv.visitMethodInsn(INVOKEVIRTUAL, builder, "building", "()Z", false);
        mv.visitJumpInsn(IFEQ, done);
        mv.visitVarInsn(ALOAD, 4);
        mv.visitMethodInsn(INVOKESTATIC, HELPER, "wasBuilding", "(" + OBJECT + ")Z", false);
        mv.visitJumpInsn(IFNE, done);
        mv.visitLabel(tryStart);
        mv.visitVarInsn(ALOAD, 5);
        mv.visitMethodInsn(INVOKEVIRTUAL, builder, "end", "()L" + rendered + ";", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, rendered, "release", "()V", false);
        mv.visitLabel(tryEnd);
        mv.visitJumpInsn(GOTO, done);
        mv.visitLabel(notEnded);
        // The error goes to the log with the old class's name; the guard itself must not throw.
        mv.visitVarInsn(ASTORE, 6);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 6);
        mv.visitMethodInsn(INVOKESTATIC, HELPER, "batchNotEnded", "(" + OBJECT + "Ljava/lang/Throwable;)V", false);
        mv.visitLabel(done);
        for (int slot = 0; slot < 5; slot++) mv.visitVarInsn(ALOAD, slot);
        mv.visitMethodInsn(INVOKESTATIC, HELPER, "oldFailed", failed, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** {@code Tesselator.getInstance().getBuilder()}, the builder old code and the host's own GUI draws share. */
    private static void sharedBuilder(MethodVisitor mv, String tesselator, String builder) {
        mv.visitMethodInsn(INVOKESTATIC, tesselator, "getInstance", "()L" + tesselator + ";", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, tesselator, "getBuilder", "()L" + builder + ";", false);
    }

    /** {@code pose(event)}: the frame's pose stack from the event's GuiGraphics, remembered for the old draws. */
    static byte[] generateEvents(List<String[]> events) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, EVENTS, null, "java/lang/Object", null);
        for (String[] event : events) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "pose", "(L" + event[0] + ";)" + POSE, null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitMethodInsn(INVOKEVIRTUAL, event[0], event[1], "()L" + GUI_GRAPHICS + ";", false);
            mv.visitMethodInsn(INVOKESTATIC, HELPER, "poseFor", "(L" + GUI_GRAPHICS + ";)" + POSE, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitEnd();
        return cw.toByteArray();
    }
}
