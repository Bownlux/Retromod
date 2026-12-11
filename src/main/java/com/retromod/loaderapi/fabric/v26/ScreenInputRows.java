/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.loaderapi.fabric.v26.synth.HostSamSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.Arg;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.ConvertedArg;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.HostArg;

import java.util.ArrayList;
import java.util.List;

/** Registers batch S2: the old screen mouse and keyboard callbacks, which 26.x reshaped around event objects. */
public final class ScreenInputRows {

    private static final String API = "net/fabricmc/fabric/api/client/screen/v1/";
    private static final String BRIDGES = "com/retromod/loaderapi/fabric/v26/synth/";
    private static final String INPUT = "com/retromod/loaderapi/fabric/v26/screen/LegacyScreenInput";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String SCREEN = "Lnet/minecraft/client/gui/screens/Screen;";
    private static final String MOUSE = "Lnet/minecraft/client/input/MouseButtonEvent;";
    private static final String KEY = "Lnet/minecraft/client/input/KeyEvent;";
    private static final String CREATIVE_TABS = "com/retromod/loaderapi/fabric/v26/screen/LegacyCreativeTabs";
    private static final String RENDERING = "net/fabricmc/fabric/api/client/rendering/v1/";
    private static final String FACTORY_DESC = "(L" + RENDERING + "PictureInPictureRendererRegistry$Context;)"
            + "Lnet/minecraft/client/gui/render/pip/PictureInPictureRenderer;";

    static final HostSamSpec PICTURE_IN_PICTURE_FACTORY = new HostSamSpec(
            List.of(RENDERING + "SpecialGuiElementRegistry$Factory"), RENDERING + "PictureInPictureRendererRegistry$Factory",
            "createSpecialRenderer", FACTORY_DESC, "createRenderer", FACTORY_DESC, SamBridgeSpec.passThrough(FACTORY_DESC),
            BRIDGES + "SpecialGuiElementFactoryBridge", null);

    /** How the old arguments come out of the host's. */
    private enum Reading {
        /** {@code (screen, x, y, button)} from {@code (screen, MouseButtonEvent)}. */
        CLICK("DDI", MOUSE),
        /** {@code (screen, x, y, button, dx, dy)} from {@code (screen, MouseButtonEvent, dx, dy)}. */
        DRAG("DDIDD", MOUSE + "DD"),
        /** {@code (screen, x, y, horizontal, vertical)}, which 26.x kept. */
        SCROLL("DDDD", "DDDD"),
        /** {@code (screen, key, scancode, modifiers)} from {@code (screen, KeyEvent)}. */
        KEY_PRESS("III", KEY);

        final String oldArgs;
        final String hostArgs;

        Reading(String oldArgs, String hostArgs) {
            this.oldArgs = oldArgs;
            this.hostArgs = hostArgs;
        }
    }

    /** One old callback: its type in the screen API, method, argument reading and result. */
    private record Callback(String type, String method, Reading reading, char result, boolean consumedFlag) {}

    private static final List<Callback> CALLBACKS = List.of(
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
            new Callback("ScreenKeyboardEvents$AllowKeyPress", "allowKeyPress", Reading.KEY_PRESS, 'Z', false),
            new Callback("ScreenKeyboardEvents$BeforeKeyPress", "beforeKeyPress", Reading.KEY_PRESS, 'V', false),
            new Callback("ScreenKeyboardEvents$AfterKeyPress", "afterKeyPress", Reading.KEY_PRESS, 'V', false),
            new Callback("ScreenKeyboardEvents$AllowKeyRelease", "allowKeyRelease", Reading.KEY_PRESS, 'Z', false),
            new Callback("ScreenKeyboardEvents$BeforeKeyRelease", "beforeKeyRelease", Reading.KEY_PRESS, 'V', false),
            new Callback("ScreenKeyboardEvents$AfterKeyRelease", "afterKeyRelease", Reading.KEY_PRESS, 'V', false));

    private ScreenInputRows() {}

    /** The old callbacks, each served by the host interface of the same name. */
    public static List<HostSamSpec> specs() {
        List<HostSamSpec> specs = new ArrayList<>();
        for (Callback callback : CALLBACKS) specs.add(spec(callback));
        return specs;
    }

    /** Registers every old callback shape and the creative tab helper; 26.1 to 26.4 share these host shapes. */
    public static void register(LoaderApiRegistration registration) {
        for (HostSamSpec spec : specs()) spec.register(registration);
        // The 1.21.6 to 1.21.11 special GUI element factory kept its shape and renamed its method in 26.1.
        PICTURE_IN_PICTURE_FACTORY.register(registration);
        registration.claim(RedirectKey.type(CREATIVE_TABS));
        registration.transformer().registerClassOwner(CREATIVE_TABS);
    }

    private static HostSamSpec spec(Callback callback) {
        String type = API + callback.type();
        String oldDesc = "(" + SCREEN + callback.reading().oldArgs + ")" + callback.result();
        // An after callback reports whether a listener consumed the input, which old ones could not do.
        String hostDesc = "(" + SCREEN + callback.reading().hostArgs + (callback.consumedFlag() ? "Z)Z"
                : ")" + callback.result());
        String helperDesc = "(" + OBJECT + OBJECT + callback.reading().oldArgs + ")" + callback.result();
        String bridge = BRIDGES + "Screen" + callback.type().substring(callback.type().indexOf('$') + 1) + "Bridge";
        return new HostSamSpec(List.of(type), type, callback.method(), oldDesc, callback.method(), hostDesc,
                args(callback.reading()), bridge, new HostSamSpec.Target(INPUT, callback.method(), helperDesc));
    }

    /** For each old parameter, where it comes from in the host's call. */
    private static List<Arg> args(Reading reading) {
        return switch (reading) {
            case CLICK -> List.of(new HostArg(0), fromEvent("mouseX", "D"), fromEvent("mouseY", "D"),
                    fromEvent("mouseButton", "I"));
            case DRAG -> List.of(new HostArg(0), fromEvent("mouseX", "D"), fromEvent("mouseY", "D"),
                    fromEvent("mouseButton", "I"), new HostArg(2), new HostArg(3));
            case SCROLL -> SamBridgeSpec.passThrough("(" + SCREEN + "DDDD)V");
            case KEY_PRESS -> List.of(new HostArg(0), fromEvent("keyCode", "I"), fromEvent("scanCode", "I"),
                    fromEvent("keyModifiers", "I"));
        };
    }

    /** An old argument read from the host's event object, host argument 1, by a {@code LegacyScreenInput} getter. */
    private static Arg fromEvent(String getter, String type) {
        return new ConvertedArg(1, INPUT, getter, "(" + OBJECT + ")" + type, false);
    }
}
