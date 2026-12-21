/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.screen;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Serves the old screen mouse, keyboard and render callbacks, whose arguments 26.x packs into event objects. */
public final class LegacyScreenInput {

    static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    static final String MOUSE_EVENT = "net/minecraft/client/input/MouseButtonEvent";
    static final String MOUSE_INFO = "net/minecraft/client/input/MouseButtonInfo";
    static final String KEY_EVENT = "net/minecraft/client/input/KeyEvent";
    static final String MOUSE_EVENTS = "net/fabricmc/fabric/api/client/screen/v1/ScreenMouseEvents$";
    static final String KEY_EVENTS = "net/fabricmc/fabric/api/client/screen/v1/ScreenKeyboardEvents$";
    static final String SCREEN_EVENTS = "net/fabricmc/fabric/api/client/screen/v1/ScreenEvents$";

    private static final String S = "L" + SCREEN + ";";
    private static final String M = "L" + MOUSE_EVENT + ";";
    private static final String K = "L" + KEY_EVENT + ";";
    private static final String G = "L" + HostGui.GRAPHICS + ";";

    // Every host member these helpers call; ScreenInputMembersTest checks each on the 26.x hosts.
    static final Member MOUSE_X = Member.virtual(MOUSE_EVENT, "x", "()D");
    static final Member MOUSE_Y = Member.virtual(MOUSE_EVENT, "y", "()D");
    static final Member MOUSE_BUTTON = Member.virtual(MOUSE_EVENT, "button", "()I");
    static final Member NEW_MOUSE_EVENT = Member.constructor(MOUSE_EVENT, "(DDL" + MOUSE_INFO + ";)V");
    static final Member NEW_MOUSE_INFO = Member.constructor(MOUSE_INFO, "(II)V");
    static final Member KEY = Member.virtual(KEY_EVENT, "key", "()I");
    static final Member SCANCODE = Member.virtual(KEY_EVENT, "keycode", "()I");
    static final Member MODIFIERS = Member.virtual(KEY_EVENT, "modifiers", "()I");
    static final Member NEW_KEY_EVENT = Member.constructor(KEY_EVENT, "(III)V");
    // 26.4 key events also say whether the press repeats.
    static final Member NEW_KEY_EVENT_264 = Member.constructor(KEY_EVENT, "(IIIZ)V");

    /** The host callback methods a mod's own call to an old method reaches, by old method name. */
    static final Map<String, Member> HOST_CALLBACKS = Map.ofEntries(
            hostCallback(MOUSE_EVENTS + "AllowMouseClick", "allowMouseClick", "(" + S + M + ")Z"),
            hostCallback(MOUSE_EVENTS + "BeforeMouseClick", "beforeMouseClick", "(" + S + M + ")V"),
            hostCallback(MOUSE_EVENTS + "AfterMouseClick", "afterMouseClick", "(" + S + M + "Z)Z"),
            hostCallback(MOUSE_EVENTS + "AllowMouseRelease", "allowMouseRelease", "(" + S + M + ")Z"),
            hostCallback(MOUSE_EVENTS + "BeforeMouseRelease", "beforeMouseRelease", "(" + S + M + ")V"),
            hostCallback(MOUSE_EVENTS + "AfterMouseRelease", "afterMouseRelease", "(" + S + M + "Z)Z"),
            hostCallback(MOUSE_EVENTS + "AllowMouseDrag", "allowMouseDrag", "(" + S + M + "DD)Z"),
            hostCallback(MOUSE_EVENTS + "BeforeMouseDrag", "beforeMouseDrag", "(" + S + M + "DD)V"),
            hostCallback(MOUSE_EVENTS + "AfterMouseDrag", "afterMouseDrag", "(" + S + M + "DDZ)Z"),
            hostCallback(MOUSE_EVENTS + "AfterMouseScroll", "afterMouseScroll", "(" + S + "DDDDZ)Z"),
            hostCallback(KEY_EVENTS + "AllowKeyPress", "allowKeyPress", "(" + S + K + ")Z"),
            hostCallback(KEY_EVENTS + "BeforeKeyPress", "beforeKeyPress", "(" + S + K + ")V"),
            hostCallback(KEY_EVENTS + "AfterKeyPress", "afterKeyPress", "(" + S + K + ")V"),
            hostCallback(KEY_EVENTS + "AllowKeyRelease", "allowKeyRelease", "(" + S + K + ")Z"),
            hostCallback(KEY_EVENTS + "BeforeKeyRelease", "beforeKeyRelease", "(" + S + K + ")V"),
            hostCallback(KEY_EVENTS + "AfterKeyRelease", "afterKeyRelease", "(" + S + K + ")V"));

    // 26.4 extract events take the screen and graphics only.
    static final Member BEFORE_EXTRACT_264 = Member.virtual(SCREEN_EVENTS + "BeforeExtract", "beforeExtract",
            "(" + S + G + ")V");
    static final Member AFTER_EXTRACT_264 = Member.virtual(SCREEN_EVENTS + "AfterExtract", "afterExtract",
            "(" + S + G + ")V");
    static final Member AFTER_BACKGROUND_264 = Member.virtual(SCREEN_EVENTS + "AfterBackground", "afterBackground",
            "(" + S + G + ")V");
    static final Member AFTER_FOREGROUND_264 = Member.virtual(SCREEN_EVENTS + "AfterForeground", "afterForeground",
            "(" + S + G + ")V");

    private static final MethodType DOUBLE_OF_OBJECT = MethodType.methodType(double.class, Object.class);
    private static final MethodType INT_OF_OBJECT = MethodType.methodType(int.class, Object.class);
    private static final MethodType FLOAT_OF_OBJECT = MethodType.methodType(float.class, Object.class);
    private static final Map<Member, MethodHandle> ERASED = new ConcurrentHashMap<>();

    private LegacyScreenInput() {}

    private static Map.Entry<String, Member> hostCallback(String owner, String name, String desc) {
        return Map.entry(name, Member.virtual(owner, name, desc));
    }

    // ---- Reading host events for old callbacks ------------------------------------------------

    /** The cursor x of a host mouse event, as old mouse callbacks received it. */
    public static double mouseX(Object event) {
        try {
            return (double) erased(MOUSE_X, DOUBLE_OF_OBJECT).invokeExact(event);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** The cursor y of a host mouse event. */
    public static double mouseY(Object event) {
        try {
            return (double) erased(MOUSE_Y, DOUBLE_OF_OBJECT).invokeExact(event);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** The button of a host mouse event. */
    public static int mouseButton(Object event) {
        return readInt(MOUSE_BUTTON, event);
    }

    /** The key code of a host key event. */
    public static int keyCode(Object event) {
        return readInt(KEY, event);
    }

    /** The scan code of a host key event, which 26.x calls {@code keycode}. */
    public static int scanCode(Object event) {
        return readInt(SCANCODE, event);
    }

    /** The modifier bits of a host key event. */
    public static int keyModifiers(Object event) {
        return readInt(MODIFIERS, event);
    }

    /** The GUI-scaled cursor x that 26.4 graphics carry, as old render callbacks received it. */
    public static int guiMouseX(Object graphics) {
        return readInt(HostGui.GRAPHICS_MOUSE_X, graphics);
    }

    /** The GUI-scaled cursor y that 26.4 graphics carry. */
    public static int guiMouseY(Object graphics) {
        return readInt(HostGui.GRAPHICS_MOUSE_Y, graphics);
    }

    /** The frame's delta tracker that 26.4 graphics carry, as the 1.21.6 HUD element received it. */
    public static Object guiDeltaTracker(Object graphics) {
        return HostGui.hudDeltaTracker(new Object[]{graphics});
    }

    /** The frame time that 26.4 graphics carry, the value older hosts passed to screen render events. */
    public static float guiPartialTick(Object graphics) {
        try {
            return (float) erased(HostGui.GRAPHICS_PARTIAL_TICKS, FLOAT_OF_OBJECT).invokeExact(graphics);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    // ---- A mod's own calls to old callback methods ---------------------------------------------

    /** {@code callback.allowMouseClick(screen, x, y, button)}, as an old mod calls an invoker. */
    public static boolean allowMouseClick(Object callback, Object screen, double x, double y, int button) {
        return (Boolean) callHost("allowMouseClick", callback, screen, mouseEvent(x, y, button));
    }

    /** {@code callback.beforeMouseClick(screen, x, y, button)}. */
    public static void beforeMouseClick(Object callback, Object screen, double x, double y, int button) {
        callHost("beforeMouseClick", callback, screen, mouseEvent(x, y, button));
    }

    /** {@code callback.afterMouseClick(screen, x, y, button)}; the old callback could not consume the click. */
    public static void afterMouseClick(Object callback, Object screen, double x, double y, int button) {
        callHost("afterMouseClick", callback, screen, mouseEvent(x, y, button), false);
    }

    /** {@code callback.allowMouseRelease(screen, x, y, button)}. */
    public static boolean allowMouseRelease(Object callback, Object screen, double x, double y, int button) {
        return (Boolean) callHost("allowMouseRelease", callback, screen, mouseEvent(x, y, button));
    }

    /** {@code callback.beforeMouseRelease(screen, x, y, button)}. */
    public static void beforeMouseRelease(Object callback, Object screen, double x, double y, int button) {
        callHost("beforeMouseRelease", callback, screen, mouseEvent(x, y, button));
    }

    /** {@code callback.afterMouseRelease(screen, x, y, button)}. */
    public static void afterMouseRelease(Object callback, Object screen, double x, double y, int button) {
        callHost("afterMouseRelease", callback, screen, mouseEvent(x, y, button), false);
    }

    /** {@code callback.allowMouseDrag(screen, x, y, button, dx, dy)}. */
    public static boolean allowMouseDrag(Object callback, Object screen, double x, double y, int button,
            double dx, double dy) {
        return (Boolean) callHost("allowMouseDrag", callback, screen, mouseEvent(x, y, button), dx, dy);
    }

    /** {@code callback.beforeMouseDrag(screen, x, y, button, dx, dy)}. */
    public static void beforeMouseDrag(Object callback, Object screen, double x, double y, int button,
            double dx, double dy) {
        callHost("beforeMouseDrag", callback, screen, mouseEvent(x, y, button), dx, dy);
    }

    /** {@code callback.afterMouseDrag(screen, x, y, button, dx, dy)}. */
    public static void afterMouseDrag(Object callback, Object screen, double x, double y, int button,
            double dx, double dy) {
        callHost("afterMouseDrag", callback, screen, mouseEvent(x, y, button), dx, dy, false);
    }

    /** {@code callback.afterMouseScroll(screen, x, y, horizontal, vertical)}. */
    public static void afterMouseScroll(Object callback, Object screen, double x, double y, double horizontal,
            double vertical) {
        callHost("afterMouseScroll", callback, screen, x, y, horizontal, vertical, false);
    }

    /** {@code callback.allowKeyPress(screen, key, scancode, modifiers)}. */
    public static boolean allowKeyPress(Object callback, Object screen, int key, int scancode, int modifiers) {
        return (Boolean) callHost("allowKeyPress", callback, screen, keyEvent(key, scancode, modifiers));
    }

    /** {@code callback.beforeKeyPress(screen, key, scancode, modifiers)}. */
    public static void beforeKeyPress(Object callback, Object screen, int key, int scancode, int modifiers) {
        callHost("beforeKeyPress", callback, screen, keyEvent(key, scancode, modifiers));
    }

    /** {@code callback.afterKeyPress(screen, key, scancode, modifiers)}. */
    public static void afterKeyPress(Object callback, Object screen, int key, int scancode, int modifiers) {
        callHost("afterKeyPress", callback, screen, keyEvent(key, scancode, modifiers));
    }

    /** {@code callback.allowKeyRelease(screen, key, scancode, modifiers)}. */
    public static boolean allowKeyRelease(Object callback, Object screen, int key, int scancode, int modifiers) {
        return (Boolean) callHost("allowKeyRelease", callback, screen, keyEvent(key, scancode, modifiers));
    }

    /** {@code callback.beforeKeyRelease(screen, key, scancode, modifiers)}. */
    public static void beforeKeyRelease(Object callback, Object screen, int key, int scancode, int modifiers) {
        callHost("beforeKeyRelease", callback, screen, keyEvent(key, scancode, modifiers));
    }

    /** {@code callback.afterKeyRelease(screen, key, scancode, modifiers)}. */
    public static void afterKeyRelease(Object callback, Object screen, int key, int scancode, int modifiers) {
        callHost("afterKeyRelease", callback, screen, keyEvent(key, scancode, modifiers));
    }

    /** {@code callback.beforeRender(screen, graphics, x, y, delta)} on 26.4, whose event takes no cursor or time. */
    public static void beforeRender(Object callback, Object screen, Object graphics, int x, int y, float delta) {
        HostGui.call(HostLink.require(BEFORE_EXTRACT_264), callback, screen, graphics);
    }

    /** {@code callback.afterRender(screen, graphics, x, y, delta)} on 26.4. */
    public static void afterRender(Object callback, Object screen, Object graphics, int x, int y, float delta) {
        HostGui.call(HostLink.require(AFTER_EXTRACT_264), callback, screen, graphics);
    }

    /** {@code callback.afterBackground(screen, graphics, x, y, delta)} on 26.4, as a mod built for 26.1 to 26.3 calls it. */
    public static void afterBackground(Object callback, Object screen, Object graphics, int x, int y, float delta) {
        HostGui.call(HostLink.require(AFTER_BACKGROUND_264), callback, screen, graphics);
    }

    /** {@code callback.afterForeground(screen, graphics, x, y, delta)} on 26.4, as a mod built for 26.3 calls it. */
    public static void afterForeground(Object callback, Object screen, Object graphics, int x, int y, float delta) {
        HostGui.call(HostLink.require(AFTER_FOREGROUND_264), callback, screen, graphics);
    }

    /** A wrapped HUD element's {@code render(graphics, deltaTracker)}, or its 26.1 to 26.3 name, called on 26.4. */
    public static void renderHudElement(Object element, Object graphics, Object deltaTracker) {
        HostGui.extractHudElement(element, graphics, deltaTracker);
    }

    // ---- Plumbing -------------------------------------------------------------------------------

    /** A host mouse event; old callbacks had no modifier keys, so none are set. */
    static Object mouseEvent(double x, double y, int button) {
        Object info = HostGui.call(HostLink.require(NEW_MOUSE_INFO), button, 0);
        return HostGui.call(HostLink.require(NEW_MOUSE_EVENT), x, y, info);
    }

    /** A host key event; old callbacks had no repeat flag, so it is a first press. */
    static Object keyEvent(int key, int scancode, int modifiers) {
        Optional<MethodHandle> beforeRepeat = HostLink.handle(NEW_KEY_EVENT);
        if (beforeRepeat.isPresent()) return HostGui.call(beforeRepeat.get(), key, scancode, modifiers);
        return HostGui.call(HostLink.require(NEW_KEY_EVENT_264), key, scancode, modifiers, false);
    }

    private static Object callHost(String oldName, Object... args) {
        return HostGui.call(HostLink.require(HOST_CALLBACKS.get(oldName)), args);
    }

    private static int readInt(Member member, Object target) {
        try {
            return (int) erased(member, INT_OF_OBJECT).invokeExact(target);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /** The member's handle typed to take and return erased values, resolved once, so each call is exact. */
    private static MethodHandle erased(Member member, MethodType type) {
        return ERASED.computeIfAbsent(member, key -> HostLink.require(key).asType(type));
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException runtime) throw runtime;
        if (t instanceof Error error) throw error;
        return new IllegalStateException(t);
    }
}
