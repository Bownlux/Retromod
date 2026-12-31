/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;

import java.util.function.Predicate;

/** Points old GLFW key name, scancode and context calls and tinyfd's dialogs at SDL rebuilds, where the host's LWJGL lacks them. */
public final class LegacyGlfwBridge {

    static final String GLFW = "org/lwjgl/glfw/GLFW";
    static final String TINYFD = "org/lwjgl/util/tinyfd/TinyFileDialogs";
    public static final String KEYS = RebuiltApiClasses.ROOT + "lwjgl/LegacyGlfw";
    public static final String DIALOGS = RebuiltApiClasses.ROOT + "lwjgl/LegacyTinyFileDialogs";
    // The key name form LegacyKeyCodeAdapter gives a key written as a GLFW constant, which never names the scancode instead.
    static final String KEY_NAME_OF_CONSTANT = "glfwGetKeyNameOfConstant";

    private static final String TEXT = "Ljava/lang/CharSequence;";
    private static final String POINTERS = "Lorg/lwjgl/PointerBuffer;";
    private static final String STRING = "Ljava/lang/String;";

    private LegacyGlfwBridge() {}

    /** The 26.2 to 26.3 moves call this, so a host before 26.3 never takes it; the host's own libraries decide the rest. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::exists);
    }

    /** Registers each family only where {@code hostHas} finds no class of that name on the host. */
    static void register(RetromodTransformer t, Predicate<String> hostHas) {
        // A 26.3 or newer game still on an LWJGL that ships GLFW or tinyfd keeps calling the library it has.
        // Offline, the CLI sees those classes only in a --host-jar, so a client jar alone always takes the rebuild.
        if (!hostHas.test(GLFW)) registerKeys(t);
        if (!hostHas.test(TINYFD)) registerDialogs(t);
    }

    private static void registerKeys(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, KEYS);
        // A literal GLFW key reaching these is translated to the host's number by LegacyKeyCodeAdapter.
        redirect(t, GLFW, KEYS, "glfwGetKeyName", "(II)" + STRING);
        redirect(t, GLFW, KEYS, "glfwGetKeyScancode", "(I)I");
        redirect(t, GLFW, KEYS, "glfwGetCurrentContext", "()J");
    }

    private static void registerDialogs(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, DIALOGS);
        redirect(t, TINYFD, DIALOGS, "tinyfd_openFileDialog", "(" + TEXT + TEXT + POINTERS + TEXT + "Z)" + STRING);
        redirect(t, TINYFD, DIALOGS, "tinyfd_saveFileDialog", "(" + TEXT + TEXT + POINTERS + TEXT + ")" + STRING);
        redirect(t, TINYFD, DIALOGS, "tinyfd_selectFolderDialog", "(" + TEXT + TEXT + ")" + STRING);
        redirect(t, TINYFD, DIALOGS, "tinyfd_messageBox", "(" + TEXT + TEXT + TEXT + TEXT + "I)I");
        // LWJGL 3.3 and older, which mods for 1.20 to 1.21.x compiled against, declare the message box with booleans.
        redirect(t, TINYFD, DIALOGS, "tinyfd_messageBox", "(" + TEXT + TEXT + TEXT + TEXT + "Z)Z");
    }

    /** Each rebuilt member keeps the name and descriptor of the static call it replaces. */
    private static void redirect(RetromodTransformer t, String owner, String helper, String name, String desc) {
        t.registerMethodRedirect(owner, name, desc, helper, name, desc);
    }
}
