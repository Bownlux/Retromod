/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** Old input and GUI calls that the 26.3 bridges leave on members 26.4 removed or reshaped, for every loader. */
public final class LegacyOldGui264 {

    static final String HELPER = "com/retromod/generated/LegacyOldGui264";
    static final String MENU_SCREENS = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/LegacyMenuScreenRegistry";
    static final String SCREEN_RENDERABLES = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/LegacyScreenRenderables";
    static final String TABS = LegacyTabTitle264Adapter.TABS;

    private static final String COMPONENTS = "net/minecraft/client/gui/components/";
    private static final String WIDGET = COMPONENTS + "AbstractWidget";
    private static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    private static final String GUI = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String NARRATABLE = "net/minecraft/client/gui/narration/NarratableEntry";
    private static final String TRIGGER = "net/minecraft/client/gui/narration/NarrationTrigger";
    private static final String PRIORITY = "L" + NARRATABLE + "$NarrationPriority;";
    private static final String SEARCH = "(Ljava/util/List;L" + NARRATABLE + ";)L" + SCREEN + "$NarratableSearchResult;";
    private static final String MOUSE_HANDLER = "net/minecraft/client/MouseHandler";
    private static final String SDL_MOUSE = "org/lwjgl/sdl/SDLMouse";
    private static final String CYCLING = "net/minecraft/client/gui/screens/inventory/CyclingSlotBackground";
    private static final String MENU = "Lnet/minecraft/world/inventory/AbstractContainerMenu;";
    private static final String SPRITE_BUILDER = COMPONENTS + "SpriteIconButton$Builder";
    private static final String BUTTON_BUILDER = COMPONENTS + "Button$Builder";

    // The buttons whose 26.3 calls name them; a call naming a mod's own widget takes the hierarchy-checked redirect.
    private static final String[] HIGHLIGHT_OWNERS = {"AbstractButton", "AbstractSliderButton", "Button", "Checkbox",
            "CycleButton", "EditBox", "ImageButton", "SpriteIconButton"};

    // SDL's button masks; 26.3 tracked the in-game left, middle and right buttons under SDL's numbering.
    private static final String[][] MOUSE_BUTTONS = {{"isLeftPressed", "1"}, {"isMiddlePressed", "2"}, {"isRightPressed", "4"}};

    private LegacyOldGui264() {}

    /** Registers the 26.4 forms; the 26.4 shim calls it, so 26.3 and older hosts never take them. */
    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        LegacyOldScreens264.register(t);
        LegacyClientGui264.register(t);
        registerMenuScreens(t);
        // The camera keeps the fog type it worked out at its last update; 26.3 worked the same value out on each call.
        String fogType = "()Lnet/minecraft/world/level/material/FogType;";
        t.registerMethodRedirect("net/minecraft/client/Camera", "getFluidInCamera", fogType,
                "net/minecraft/client/Camera", "getFogType", fogType);
        for (String[] button : MOUSE_BUTTONS) {
            t.registerMethodRedirect(MOUSE_HANDLER, button[0], "()Z", HELPER, button[0], "(Ljava/lang/Object;)Z", true);
        }
        registerHighlight(t);
        registerNarration(t);
        registerScreenParts(t);
        registerSpriteButtonBuilder(t);
    }

    // Menu screens became a client registry; an old registration files the screen under the menu type's id.
    private static void registerMenuScreens(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, MENU_SCREENS);
        String constructor = "Lnet/minecraft/client/gui/screens/MenuScreens$ScreenConstructor;";
        String register = "(Lnet/minecraft/world/inventory/MenuType;" + constructor + ")V";
        t.registerMethodRedirect("net/minecraft/client/gui/screens/MenuScreens", "register", register,
                MENU_SCREENS, "register", register);
    }

    // isHoveredOrFocused became isHighlighted, which reads only the hover or only the focus, by the last input type.
    private static void registerHighlight(RetromodTransformer t) {
        String helperDesc = "(L" + WIDGET + ";)Z";
        t.registerInheritedMethodRedirect(WIDGET, "isHoveredOrFocused", "()Z", HELPER, "isHoveredOrFocused", helperDesc);
        for (String owner : HIGHLIGHT_OWNERS) {
            t.registerMethodRedirect(COMPONENTS + owner, "isHoveredOrFocused", "()Z", HELPER, "isHoveredOrFocused", helperDesc, true);
        }
        // Retromod's rebuilt image button calls it on itself.
        t.registerMethodRedirect(LegacyGuiMembersBridge.LEGACY_IMAGE_BUTTON, "isHoveredOrFocused", "()Z", HELPER,
                "isHoveredOrFocused", helperDesc, true);
        // A mod widget's own override still answers a call through a game type, as fancymenu's and fzzy_config's do.
        t.routeOwnOverrides(HELPER, "isHoveredOrFocused", helperDesc);
    }

    // Narration takes what triggered it. 26.3's answers match 26.4's for a trigger that is not the mouse.
    private static void registerNarration(RetromodTransformer t) {
        t.registerInheritedMethodRedirect(SCREEN, "findNarratableWidget", SEARCH, HELPER, "findNarratableWidget", SEARCH);
        String priority = "(L" + NARRATABLE + ";)" + PRIORITY;
        t.registerMethodRedirect(NARRATABLE, "narrationPriority", "()" + PRIORITY, HELPER, "narrationPriority", priority, true);
        t.registerInheritedMethodRedirect(WIDGET, "narrationPriority", "()" + PRIORITY, HELPER, "narrationPriority", priority);
        // An old override gets the 26.4 form, which calls it, so its super call is turned back into one by the adapter.
        t.registerSuperCallHelper(HELPER, "narrationPriority", priority, "superNarrationPriority");
    }

    private static void registerScreenParts(RetromodTransformer t) {
        // The slot background lost its partial tick, which only timed the icon fade.
        String oldCycling = "(" + MENU + GUI + "FII)V";
        t.registerMethodRedirect(CYCLING, "extractRenderState", oldCycling, HELPER, "extractRenderState",
                "(L" + CYCLING + ";" + MENU + GUI + "FII)V", true);
        // 26.4 removed addRenderableOnly; the screen still draws its renderables list.
        RebuiltApiClasses.registerTree(t, SCREEN_RENDERABLES);
        String renderable = "L" + COMPONENTS + "Renderable;";
        t.registerInheritedMethodRedirect(SCREEN, "addRenderableOnly", "(" + renderable + ")" + renderable,
                SCREEN_RENDERABLES, "addRenderableOnly", "(L" + SCREEN + ";" + renderable + ")" + renderable);
        // A tab no longer carries its title, so new GridLayoutTab(title) keeps it for the tab bar.
        String gridTab = COMPONENTS + "tabs/GridLayoutTab";
        t.registerConstructorRedirect(gridTab, "(Lnet/minecraft/network/chat/Component;)V", TABS, "gridTab",
                "(Lnet/minecraft/network/chat/Component;)L" + gridTab + ";");
    }

    // The sprite button builder now inherits its size, tooltip and narration setters from Button.Builder, which return that type.
    private static void registerSpriteButtonBuilder(RetromodTransformer t) {
        String self = "L" + SPRITE_BUILDER + ";";
        String[][] setters = {
            {"size", "(II)", "size"}, {"width", "(I)", "width"},
            {"tooltip", "(Lnet/minecraft/network/chat/Component;)", "tooltip"},
            {"narration", "(L" + COMPONENTS + "Button$CreateNarration;)", "createNarration"},
        };
        for (String[] setter : setters) {
            t.registerMethodRedirect(SPRITE_BUILDER, setter[0], setter[1] + self, SPRITE_BUILDER, setter[2],
                    setter[1] + "L" + BUTTON_BUILDER + ";");
        }
        t.registerMethodRedirect(SPRITE_BUILDER, "switchToLoadingAfterPress", "()" + self, SPRITE_BUILDER,
                "switchToLoadingAfterPress", "()L" + COMPONENTS + "LoadingButton$Builder;");
    }

    /** The bodies of the redirects above that need more than a new owner or descriptor. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        generateHighlight(cw);
        // findNarratableWidget(list, current) and entry.narrationPriority(), with the trigger a screen starts with.
        MethodVisitor search = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "findNarratableWidget", SEARCH, null, null);
        search.visitCode();
        search.visitVarInsn(ALOAD, 0);
        search.visitVarInsn(ALOAD, 1);
        search.visitFieldInsn(GETSTATIC, TRIGGER, "SYSTEM", "L" + TRIGGER + ";");
        search.visitMethodInsn(INVOKESTATIC, SCREEN, "findNarratableWidget",
                "(Ljava/util/List;L" + NARRATABLE + ";L" + TRIGGER + ";)L" + SCREEN + "$NarratableSearchResult;", false);
        search.visitInsn(ARETURN);
        search.visitMaxs(0, 0);
        search.visitEnd();
        // The super variant is a marker LegacyOldClient264Adapter replaces; anywhere it is left, it asks the entry.
        for (String name : new String[] {"narrationPriority", "superNarrationPriority"}) {
            MethodVisitor priority = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, "(L" + NARRATABLE + ";)" + PRIORITY, null, null);
            priority.visitCode();
            priority.visitVarInsn(ALOAD, 0);
            priority.visitFieldInsn(GETSTATIC, TRIGGER, "SYSTEM", "L" + TRIGGER + ";");
            priority.visitMethodInsn(INVOKEINTERFACE, NARRATABLE, "narrationPriority", "(L" + TRIGGER + ";)" + PRIORITY, true);
            priority.visitInsn(ARETURN);
            priority.visitMaxs(0, 0);
            priority.visitEnd();
        }
        generateMouseButtons(cw);
        // background.extractRenderState(menu, graphics, partialTick, x, y) without the tick.
        MethodVisitor cycling = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "extractRenderState",
                "(L" + CYCLING + ";" + MENU + GUI + "FII)V", null, null);
        cycling.visitCode();
        cycling.visitVarInsn(ALOAD, 0);
        cycling.visitVarInsn(ALOAD, 1);
        cycling.visitVarInsn(ALOAD, 2);
        cycling.visitVarInsn(ILOAD, 4);
        cycling.visitVarInsn(ILOAD, 5);
        cycling.visitMethodInsn(INVOKEVIRTUAL, CYCLING, "extractRenderState", "(" + MENU + GUI + "II)V", false);
        cycling.visitInsn(RETURN);
        cycling.visitMaxs(0, 0);
        cycling.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // widget.isHoveredOrFocused() as 26.3 answered it: hovered, or focused.
    private static void generateHighlight(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "isHoveredOrFocused", "(L" + WIDGET + ";)Z", null, null);
        mv.visitCode();
        Label yes = new Label();
        Label no = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, WIDGET, "isHovered", "()Z", false);
        mv.visitJumpInsn(IFNE, yes);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, WIDGET, "isFocused", "()Z", false);
        mv.visitJumpInsn(IFEQ, no);
        mv.visitLabel(yes);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitInsn(ICONST_1);
        mv.visitInsn(IRETURN);
        mv.visitLabel(no);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitInsn(ICONST_0);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // handler.isLeftPressed() and the others, read from SDL's current button state, which 26.4 no longer copies.
    private static void generateMouseButtons(ClassWriter cw) {
        for (String[] button : MOUSE_BUTTONS) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, button[0], "(Ljava/lang/Object;)Z", null, null);
            mv.visitCode();
            Label up = new Label();
            mv.visitInsn(ACONST_NULL);
            mv.visitInsn(ACONST_NULL);
            mv.visitMethodInsn(INVOKESTATIC, SDL_MOUSE, "SDL_GetMouseState", "(Ljava/nio/FloatBuffer;Ljava/nio/FloatBuffer;)I",
                    false);
            mv.visitIntInsn(BIPUSH, Integer.parseInt(button[1]));
            mv.visitInsn(IAND);
            mv.visitJumpInsn(IFEQ, up);
            mv.visitInsn(ICONST_1);
            mv.visitInsn(IRETURN);
            mv.visitLabel(up);
            mv.visitFrame(F_SAME, 0, null, 0, null);
            mv.visitInsn(ICONST_0);
            mv.visitInsn(IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
    }
}
