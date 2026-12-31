/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.lwjgl;

import net.minecraft.client.Minecraft;
import org.lwjgl.PointerBuffer;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLEvents;
import org.lwjgl.sdl.SDLInit;
import org.lwjgl.sdl.SDLMessageBox;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.sdl.SDL_MessageBoxButtonData;
import org.lwjgl.sdl.SDL_MessageBoxData;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/** TinyFileDialogs' file, folder and message dialogs, shown through SDL's own dialogs on 26.3 and newer, which ship no tinyfd. */
public final class LegacyTinyFileDialogs {

    private static final System.Logger LOG = System.getLogger("Retromod");

    // SDL's dialog kinds and property names, from SDLDialog.
    static final int OPEN_FILE = 0;
    static final int SAVE_FILE = 1;
    static final int OPEN_FOLDER = 2;
    private static final String FILTERS = "SDL.filedialog.filters";
    private static final String FILTER_COUNT = "SDL.filedialog.nfilters";
    private static final String LOCATION = "SDL.filedialog.location";
    private static final String MANY = "SDL.filedialog.many";
    private static final String TITLE = "SDL.filedialog.title";

    // SDL's message box and button flags, from SDLMessageBox.
    static final int ERROR = 0x10;
    static final int WARNING = 0x20;
    static final int INFORMATION = 0x40;
    static final int RETURN_KEY_DEFAULT = 1;
    static final int ESCAPE_KEY_DEFAULT = 2;

    // SDL ends its list of chosen paths with a NULL pointer; a longer list than this is not a real answer.
    private static final int MAX_PATHS = 4096;
    private static final long PUMP_NANOS = TimeUnit.MILLISECONDS.toNanos(10);

    // Each open dialog waits here under the number SDL hands back to the callback as its userdata.
    private static final Map<Long, CompletableFuture<List<String>>> WAITING = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT_DIALOG = new AtomicLong();
    // One native callback serves every dialog for the life of the game, so it is never freed while SDL may still call it.
    private static SDL_DialogFileCallback callback;

    private LegacyTinyFileDialogs() {}

    /** {@code tinyfd_openFileDialog}: the chosen file, several joined by '|' when allowed, or null for a cancel. */
    public static String tinyfd_openFileDialog(CharSequence title, CharSequence defaultPathAndFile, PointerBuffer filterPatterns,
            CharSequence filterDescription, boolean allowMultipleSelects) {
        return tinyfdAnswer(showFileDialog(OPEN_FILE, title, defaultPathAndFile, patterns(filterPatterns), filterDescription,
                allowMultipleSelects));
    }

    /** {@code tinyfd_saveFileDialog}: the path to save to, or null for a cancel. */
    public static String tinyfd_saveFileDialog(CharSequence title, CharSequence defaultPathAndFile, PointerBuffer filterPatterns,
            CharSequence filterDescription) {
        return tinyfdAnswer(showFileDialog(SAVE_FILE, title, defaultPathAndFile, patterns(filterPatterns), filterDescription, false));
    }

    /** {@code tinyfd_selectFolderDialog}: the chosen folder, or null for a cancel. */
    public static String tinyfd_selectFolderDialog(CharSequence title, CharSequence defaultPath) {
        return tinyfdAnswer(showFileDialog(OPEN_FOLDER, title, defaultPath, List.of(), null, false));
    }

    /** {@code tinyfd_messageBox}: 1 for OK or Yes, 0 for Cancel or No, 2 for No beside Cancel, as tinyfd answers. */
    public static int tinyfd_messageBox(CharSequence title, CharSequence message, CharSequence dialogType, CharSequence iconType,
            int defaultButton) {
        List<Button> buttons = buttons(dialogType == null ? "ok" : dialogType.toString(), defaultButton);
        int closed = escapeAnswer(buttons);
        CompletableFuture<Integer> answer = new CompletableFuture<>();
        return showAndWait(() -> answer.complete(showMessageBox(title, message, iconFlag(iconType), buttons, closed)), answer, closed);
    }

    /** LWJGL 3.3's {@code tinyfd_messageBox}: true for any answer but Cancel or No, as LWJGL 3.3 read tinyfd's number. */
    public static boolean tinyfd_messageBox(CharSequence title, CharSequence message, CharSequence dialogType, CharSequence iconType,
            boolean defaultButton) {
        // LWJGL 3.3 passed the default as 1 or 0 and answered true for any nonzero button, so No beside Cancel was true too.
        return tinyfd_messageBox(title, message, dialogType, iconType, defaultButton ? 1 : 0) != 0;
    }

    /** Shows one SDL file dialog and waits for the paths it answers with; an empty list is a cancel or a failure. */
    private static List<String> showFileDialog(int kind, CharSequence title, CharSequence location, List<String> globs,
            CharSequence filterDescription, boolean many) {
        String pattern = sdlPattern(globs);
        CompletableFuture<List<String>> answer = new CompletableFuture<>();
        long dialog = NEXT_DIALOG.incrementAndGet();
        WAITING.put(dialog, answer);
        // SDL reads the properties and the filter until it calls back, so they are freed only after the answer.
        try (DialogProperties properties = new DialogProperties(title, location, pattern,
                pattern == null ? null : filterName(filterDescription, globs), many)) {
            return showAndWait(() -> SDLDialog.SDL_ShowFileDialogWithProperties(kind, callback(), dialog, properties.id),
                    answer, List.of());
        } finally {
            WAITING.remove(dialog);
        }
    }

    /** Runs {@code show} on the main thread, where SDL opens its dialogs, and waits here until {@code answer} completes. */
    private static <T> T showAndWait(Runnable show, CompletableFuture<T> answer, T failed) {
        // A failure still answers, or the caller would wait forever.
        Runnable guarded = () -> {
            try {
                show.run();
            } catch (RuntimeException | LinkageError failure) {
                LOG.log(System.Logger.Level.WARNING, "Retromod could not open the system dialog an old mod asked for", failure);
                answer.complete(failed);
            }
        };
        if (SDLInit.SDL_IsMainThread()) {
            guarded.run();
            // Nothing else pumps SDL's events while the main thread waits here, and some systems answer through them.
            while (!answer.isDone()) {
                SDLEvents.SDL_PumpEvents();
                LockSupport.parkNanos(PUMP_NANOS);
            }
        } else {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft == null) {
                LOG.log(System.Logger.Level.WARNING, "An old mod asked for a system dialog before the game started, so it gets no answer");
                return failed;
            }
            // The game's own loop runs the task on the main thread and pumps SDL's events while the dialog is open.
            minecraft.execute(guarded);
        }
        return answer.join();
    }

    /** The callback every file dialog answers through, created on first use. */
    private static synchronized SDL_DialogFileCallback callback() {
        if (callback == null) callback = SDL_DialogFileCallback.create(LegacyTinyFileDialogs::answer);
        return callback;
    }

    /** SDL's answer to one dialog, read while SDL still owns the list. */
    private static void answer(long dialog, long fileList, int filter) {
        CompletableFuture<List<String>> waiting = WAITING.get(dialog);
        if (waiting == null) return;
        // A NULL list is SDL's error answer, and an empty list is a cancel.
        if (fileList == 0L) {
            LOG.log(System.Logger.Level.WARNING, "The system file dialog failed: " + SDLError.SDL_GetError());
            waiting.complete(List.of());
            return;
        }
        List<String> paths = new ArrayList<>();
        for (int index = 0; index < MAX_PATHS; index++) {
            long path = MemoryUtil.memGetAddress(fileList + (long) index * Pointer.POINTER_SIZE);
            if (path == 0L) break;
            paths.add(MemoryUtil.memUTF8(path));
        }
        waiting.complete(paths);
    }

    /** The glob patterns tinyfd was handed, read from the buffer's position to its limit; none for a null buffer. */
    private static List<String> patterns(PointerBuffer filterPatterns) {
        if (filterPatterns == null) return List.of();
        List<String> globs = new ArrayList<>();
        for (int index = filterPatterns.position(); index < filterPatterns.limit(); index++) {
            globs.add(MemoryUtil.memUTF8(filterPatterns.get(index)));
        }
        return globs;
    }

    /** tinyfd's answer for SDL's paths: null for none, else the paths joined by '|' as tinyfd joins several. */
    static String tinyfdAnswer(List<String> paths) {
        return paths == null || paths.isEmpty() ? null : String.join("|", paths);
    }

    /** SDL's filter pattern for tinyfd's globs: the bare extensions joined by ';', "*" for every file, or null for no filter. */
    static String sdlPattern(List<String> globs) {
        List<String> extensions = new ArrayList<>();
        for (String glob : globs) {
            if (glob.equals("*") || glob.equals("*.*")) return "*";
            // SDL matches by extension only, so a glob that names more than an extension, such as "save?.dat", is left out.
            String extension = glob.startsWith("*.") ? glob.substring(2) : "";
            if (!extension.isEmpty() && extension.chars().allMatch(LegacyTinyFileDialogs::isExtensionChar)) extensions.add(extension);
        }
        return extensions.isEmpty() ? null : String.join(";", extensions);
    }

    private static boolean isExtensionChar(int c) {
        return Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '.';
    }

    /** The name the filter shows: the mod's description, or the globs themselves as tinyfd shows them without one. */
    static String filterName(CharSequence description, List<String> globs) {
        return description != null && description.length() > 0 ? description.toString() : String.join(", ", globs);
    }

    /** One message box button: what tinyfd answers when it is chosen, its label, and its SDL flags. */
    record Button(int answer, String label, int flags) {}

    /** tinyfd's buttons for a dialog type, with Return on the default answer and Escape on Cancel or No; a lone OK takes both. */
    static List<Button> buttons(String dialogType, int defaultButton) {
        // Each label at the index of the answer tinyfd gives for it: 0 is Cancel or No, 1 is OK or Yes, 2 is No beside Cancel.
        String[] labels = switch (dialogType) {
            case "okcancel" -> new String[]{"Cancel", "OK"};
            case "yesno" -> new String[]{"No", "Yes"};
            case "yesnocancel" -> new String[]{"Cancel", "Yes", "No"};
            default -> new String[]{null, "OK"};
        };
        boolean alone = labels[0] == null;
        List<Button> buttons = new ArrayList<>();
        // tinyfd shows OK or Yes first, then No, then Cancel.
        for (int answer : new int[]{1, 2, 0}) {
            if (answer >= labels.length || labels[answer] == null) continue;
            int flags = (answer == defaultButton || alone ? RETURN_KEY_DEFAULT : 0) | (answer == 0 || alone ? ESCAPE_KEY_DEFAULT : 0);
            buttons.add(new Button(answer, labels[answer], flags));
        }
        return buttons;
    }

    /** What closing the box without a button answers: the Escape button's answer. */
    static int escapeAnswer(List<Button> buttons) {
        for (Button button : buttons) {
            if ((button.flags() & ESCAPE_KEY_DEFAULT) != 0) return button.answer();
        }
        return 0;
    }

    /** SDL's icon flag for tinyfd's icon type; SDL has no question icon, so a question shows as information. */
    static int iconFlag(CharSequence iconType) {
        String icon = iconType == null ? "" : iconType.toString();
        return switch (icon) {
            case "error" -> ERROR;
            case "warning" -> WARNING;
            default -> INFORMATION;
        };
    }

    /** Shows the box and returns the chosen button's answer; {@code closed} when it is closed or cannot open. */
    private static int showMessageBox(CharSequence title, CharSequence message, int icon, List<Button> buttons, int closed) {
        // The texts can be long, so they live in heap memory rather than on LWJGL's small stack.
        ByteBuffer titleText = MemoryUtil.memUTF8(title == null ? "" : title);
        ByteBuffer messageText = MemoryUtil.memUTF8(message == null ? "" : message);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            SDL_MessageBoxButtonData.Buffer data = SDL_MessageBoxButtonData.calloc(buttons.size(), stack);
            for (int index = 0; index < buttons.size(); index++) {
                Button button = buttons.get(index);
                data.get(index).flags(button.flags()).buttonID(button.answer()).text(stack.UTF8(button.label()));
            }
            SDL_MessageBoxData box = SDL_MessageBoxData.calloc(stack).flags(icon).title(titleText).message(messageText).buttons(data);
            IntBuffer chosen = stack.callocInt(1);
            if (!SDLMessageBox.SDL_ShowMessageBox(box, chosen)) {
                LOG.log(System.Logger.Level.WARNING, "The system message box failed: " + SDLError.SDL_GetError());
                return closed;
            }
            // SDL answers -1 when the box is closed without a button.
            return chosen.get(0) < 0 ? closed : chosen.get(0);
        } finally {
            MemoryUtil.memFree(titleText);
            MemoryUtil.memFree(messageText);
        }
    }

    /** The SDL properties of one file dialog and the native filter they point at, freed together. */
    private static final class DialogProperties implements AutoCloseable {
        final int id;
        private final SDL_DialogFileFilter filter;
        private final ByteBuffer filterName;
        private final ByteBuffer filterPattern;

        DialogProperties(CharSequence title, CharSequence location, String pattern, String name, boolean many) {
            id = SDLProperties.SDL_CreateProperties();
            if (title != null) SDLProperties.SDL_SetStringProperty(id, TITLE, title);
            if (location != null && location.length() > 0) SDLProperties.SDL_SetStringProperty(id, LOCATION, location);
            SDLProperties.SDL_SetBooleanProperty(id, MANY, many);
            if (pattern == null) {
                filter = null;
                filterName = null;
                filterPattern = null;
                return;
            }
            // One filter with every extension, named as tinyfd named its single filter.
            filterName = MemoryUtil.memUTF8(name);
            filterPattern = MemoryUtil.memUTF8(pattern);
            filter = SDL_DialogFileFilter.calloc().name(filterName).pattern(filterPattern);
            SDLProperties.SDL_SetPointerProperty(id, FILTERS, filter.address());
            SDLProperties.SDL_SetNumberProperty(id, FILTER_COUNT, 1);
        }

        @Override
        public void close() {
            SDLProperties.SDL_DestroyProperties(id);
            if (filter == null) return;
            filter.free();
            MemoryUtil.memFree(filterName);
            MemoryUtil.memFree(filterPattern);
        }
    }
}
