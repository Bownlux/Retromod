/*
 * Retromod: Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.legacyapi.lwjgl;

import com.retromod.shim.common.LegacyGlfwBridge;
import com.retromod.testsupport.fakemc.sdl.SdlFakeHost;
import com.retromod.testsupport.fakemc.sdl.SdlFakeState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** tinyfd's dialogs open as SDL's on the main thread and answer the calling thread the way tinyfd did. */
class LegacyTinyFileDialogsRuntimeTest {

    private SdlFakeHost host;
    private Class<?> dialogs;

    @BeforeEach
    void setUp() throws Exception {
        SdlFakeState.reset();
        host = new SdlFakeHost(List.of(LegacyGlfwBridge.DIALOGS));
        dialogs = host.type(LegacyGlfwBridge.DIALOGS);
    }

    @Test
    @DisplayName("a worker's file dialog opens on the main thread and answers every chosen file joined by '|'")
    void workerDialogOpensOnTheMainThread() throws Exception {
        SdlFakeState.answer = List.of("/mods/a.png", "/mods/b.jpg");
        SdlFakeState.answerOnOwnThread = true;

        String chosen = openFile("Pick a texture", "/mods/", SdlFakeState.globs("*.png", "*.jpg"), null, true);

        assertEquals("/mods/a.png|/mods/b.jpg", chosen);
        SdlFakeState.ShownDialog shown = SdlFakeState.shown.get(0);
        assertEquals("fake-main", shown.thread(), "SDL opens its dialogs only on the main thread");
        assertEquals(0, shown.kind(), "an open-file dialog");
        assertEquals("Pick a texture", shown.properties().get("SDL.filedialog.title"));
        assertEquals("/mods/", shown.properties().get("SDL.filedialog.location"));
        assertEquals(true, shown.properties().get("SDL.filedialog.many"));
        assertEquals(1L, shown.properties().get("SDL.filedialog.nfilters"));
        assertEquals("png;jpg", shown.filterPattern(), "SDL takes bare extensions");
        assertEquals("*.png, *.jpg", shown.filterName(), "without a description tinyfd showed the globs");
        assertEquals(1, SdlFakeState.destroyedProperties.size(), "the properties are freed after the answer");
        assertEquals(3, SdlFakeState.freed.get(), "the filter and both of its strings are freed after the answer");
    }

    @Test
    @DisplayName("a dialog asked for on the main thread pumps SDL's events until the answer arrives")
    void mainThreadDialogPumpsEvents() throws Exception {
        SdlFakeState.answer = List.of("/saves/world.dat");
        SdlFakeState.answerOnOwnThread = true;
        SdlFakeState.answerAfterFirstPump = true;

        String chosen = SdlFakeState.main.submit(() -> saveFile("Save as", "/saves/world.dat")).get(10, TimeUnit.SECONDS);

        assertEquals("/saves/world.dat", chosen);
        assertEquals(1, SdlFakeState.shown.get(0).kind(), "a save dialog");
        assertTrue(SdlFakeState.pumps.get() > 0, "the main thread kept SDL's events moving while it waited");
    }

    @Test
    @DisplayName("a cancel and an SDL failure both answer null, as tinyfd's cancel did")
    void cancelAndFailureAnswerNull() throws Exception {
        SdlFakeState.answer = List.of();
        assertNull(selectFolder("Pick a folder", "/home"));
        SdlFakeState.answer = null;
        assertNull(selectFolder("Pick a folder", "/home"));
        Map<String, Object> folder = SdlFakeState.shown.get(0).properties();
        assertEquals(2, SdlFakeState.shown.get(0).kind(), "a folder dialog");
        assertNull(folder.get("SDL.filedialog.filters"), "a folder dialog has no filter");
    }

    @Test
    @DisplayName("before the game exists a worker's dialog gets no answer instead of waiting forever")
    void noGameAnswersNull() throws Exception {
        SdlFakeState.minecraftRunning = false;
        assertNull(selectFolder("Pick a folder", ""));
        assertTrue(SdlFakeState.shown.isEmpty());
    }

    @Test
    @DisplayName("tinyfd's globs become SDL's extension pattern, and a glob SDL cannot match is left out")
    void globsBecomeExtensions() throws Exception {
        assertEquals("png;jpg", pattern("*.png", "*.jpg"));
        assertEquals("tar.gz", pattern("*.tar.gz"));
        assertEquals("*", pattern("*.json", "*"));
        assertEquals("*", pattern("*.*"));
        assertNull(pattern("save?.dat", "readme.md"), "no filter, so every file is offered");
        assertNull(pattern());
    }

    @Test
    @DisplayName("message box buttons answer what tinyfd answered, with Return and Escape where tinyfd put them")
    void messageBoxButtons() throws Exception {
        assertEquals(List.of("1 Yes 1", "2 No 0", "0 Cancel 2"), buttons("yesnocancel", 1));
        assertEquals(List.of("1 OK 0", "0 Cancel 3"), buttons("okcancel", 0));
        assertEquals(List.of("1 OK 3"), buttons("ok", 0), "a lone OK takes Return and Escape");
        assertEquals(List.of("1 OK 3"), buttons("unknown", 1), "an unknown type shows OK, as tinyfd did");
        Method escape = method("escapeAnswer", List.class);
        assertEquals(0, escape.invoke(null, buttonList("yesno", 1)), "closing a yes or no box answers No");
        assertEquals(1, escape.invoke(null, buttonList("ok", 1)), "closing an OK box answers OK");
    }

    @Test
    @DisplayName("LWJGL 3.3's boolean message box shows the same box and is true for any button but Cancel or No")
    void booleanMessageBoxAnswersAsLwjgl33() throws Exception {
        SdlFakeState.messageBoxChoice = 1;
        assertTrue(oldMessageBox("Delete?", "Delete the world?", "yesno", "question", true), "Yes");
        SdlFakeState.ShownMessageBox box = SdlFakeState.messageBoxes.get(0);
        assertEquals("Delete?", box.title());
        assertEquals("Delete the world?", box.message());
        assertEquals(0x40, box.flags(), "a question shows as information");
        assertEquals(List.of("1 Yes 1", "0 No 2"), box.buttons(), "a true default puts Return on Yes");

        SdlFakeState.messageBoxChoice = 0;
        assertFalse(oldMessageBox("Delete?", "Delete the world?", "yesno", "question", false), "No");
        assertEquals(List.of("1 Yes 0", "0 No 3"), SdlFakeState.messageBoxes.get(1).buttons(), "a false default puts Return on No");

        SdlFakeState.messageBoxChoice = 2;
        assertTrue(oldMessageBox("Save?", "Save first?", "yesnocancel", "warning", true), "LWJGL 3.3 read No beside Cancel as true");
        SdlFakeState.messageBoxChoice = -1;
        assertFalse(oldMessageBox("Quit?", "Quit now?", "okcancel", "info", true), "closing the box answers Cancel");
    }

    @Test
    @DisplayName("tinyfd's icons map to SDL's, and a question shows as information")
    void messageBoxIcons() throws Exception {
        Method icon = method("iconFlag", CharSequence.class);
        assertEquals(0x10, icon.invoke(null, "error"));
        assertEquals(0x20, icon.invoke(null, "warning"));
        assertEquals(0x40, icon.invoke(null, "info"));
        assertEquals(0x40, icon.invoke(null, "question"));
        assertEquals(0x40, icon.invoke(null, (Object) null));
    }

    private String openFile(String title, String location, long[] globs, String description, boolean many) throws Exception {
        Class<?> pointers = host.type("org/lwjgl/PointerBuffer");
        Object buffer = pointers.getConstructor(long[].class).newInstance((Object) globs);
        return (String) dialogs.getMethod("tinyfd_openFileDialog", CharSequence.class, CharSequence.class, pointers,
                CharSequence.class, boolean.class).invoke(null, title, location, buffer, description, many);
    }

    private String saveFile(String title, String location) throws Exception {
        Class<?> pointers = host.type("org/lwjgl/PointerBuffer");
        return (String) dialogs.getMethod("tinyfd_saveFileDialog", CharSequence.class, CharSequence.class, pointers,
                CharSequence.class).invoke(null, title, location, null, null);
    }

    private String selectFolder(String title, String location) throws Exception {
        return (String) dialogs.getMethod("tinyfd_selectFolderDialog", CharSequence.class, CharSequence.class)
                .invoke(null, title, location);
    }

    private boolean oldMessageBox(String title, String message, String type, String icon, boolean defaultButton) throws Exception {
        return (Boolean) dialogs.getMethod("tinyfd_messageBox", CharSequence.class, CharSequence.class, CharSequence.class,
                CharSequence.class, boolean.class).invoke(null, title, message, type, icon, defaultButton);
    }

    private String pattern(String... globs) throws Exception {
        return (String) method("sdlPattern", List.class).invoke(null, List.of(globs));
    }

    private List<?> buttonList(String type, int defaultButton) throws Exception {
        return (List<?>) method("buttons", String.class, int.class).invoke(null, type, defaultButton);
    }

    /** Each button as "answer label flags", where flag 1 is Return's default and 2 is Escape's. */
    private List<String> buttons(String type, int defaultButton) throws Exception {
        List<String> out = new java.util.ArrayList<>();
        for (Object button : buttonList(type, defaultButton)) {
            Class<?> record = button.getClass();
            out.add(read(record, button, "answer") + " " + read(record, button, "label") + " " + read(record, button, "flags"));
        }
        return out;
    }

    private static Object read(Class<?> record, Object button, String component) throws Exception {
        Method accessor = record.getDeclaredMethod(component);
        accessor.setAccessible(true);
        return accessor.invoke(button);
    }

    private Method method(String name, Class<?>... parameters) throws Exception {
        Method method = dialogs.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }
}
