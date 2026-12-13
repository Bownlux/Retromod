/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.font;

import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;

/** 26.3's {@code TextFieldHelper} on 26.4, which removed it: a text cursor and selection over a string a mod stores itself. */
public class LegacyTextFieldHelper {

    // SDL keycodes 26.3 matched: backspace, delete, home and end.
    private static final int BACKSPACE = 8;
    private static final int DELETE = 127;
    private static final int HOME = 1073741898;
    private static final int END = 1073741901;

    private final Supplier<String> getMessage;
    private final Consumer<String> setMessage;
    private final Supplier<String> getClipboard;
    private final Consumer<String> setClipboard;
    private final Predicate<String> validator;
    private int cursorPos;
    private int selectionPos;

    /** How far one cursor step goes. */
    public enum CursorStep { CHARACTER, WORD }

    public LegacyTextFieldHelper(Supplier<String> getMessage, Consumer<String> setMessage, Supplier<String> getClipboard,
            Consumer<String> setClipboard, Predicate<String> validator) {
        this.getMessage = getMessage;
        this.setMessage = setMessage;
        this.getClipboard = getClipboard;
        this.setClipboard = setClipboard;
        this.validator = validator;
        setCursorToEnd();
    }

    public static Supplier<String> createClipboardGetter(Minecraft minecraft) {
        return () -> getClipboardContents(minecraft);
    }

    /** The clipboard without carriage returns or formatting codes, which a text field cannot hold. */
    public static String getClipboardContents(Minecraft minecraft) {
        String text = minecraft.keyboardHandler.getClipboard().replaceAll("\\r", "");
        return text.replaceAll("(?i)§[0-9a-fk-or]", "");
    }

    public static Consumer<String> createClipboardSetter(Minecraft minecraft) {
        return text -> setClipboardContents(minecraft, text);
    }

    public static void setClipboardContents(Minecraft minecraft, String text) {
        minecraft.keyboardHandler.setClipboard(text);
    }

    public boolean charTyped(CharacterEvent event) {
        if (event.isAllowedChatCharacter()) insertText(message(), event.codepointAsString());
        return true;
    }

    /** Handles the editing and cursor keys; returns whether the key was one of them. */
    public boolean keyPressed(KeyEvent event) {
        // The modifier checks are defaults of the event's interface on every 26.x host.
        InputWithModifiers keys = (InputWithModifiers) (Object) event;
        if (keys.isSelectAll()) {
            selectAll();
            return true;
        }
        if (keys.isCopy()) {
            copy();
            return true;
        }
        if (keys.isPaste()) {
            paste();
            return true;
        }
        if (keys.isCut()) {
            cut();
            return true;
        }
        CursorStep step = keys.hasControlDownWithQuirk() ? CursorStep.WORD : CursorStep.CHARACTER;
        int key = event.shortcutKey();
        if (key == BACKSPACE) {
            removeFromCursor(-1, step);
            return true;
        }
        // 26.3 deleted forward but did not report the key as handled.
        if (key == DELETE) {
            removeFromCursor(1, step);
            return false;
        }
        if (keys.isLeft() || keys.isRight()) {
            moveBy(keys.isLeft() ? -1 : 1, keys.hasShiftDown(), step);
            return true;
        }
        if (key == HOME || key == END) {
            if (key == HOME) setCursorToStart(keys.hasShiftDown());
            else setCursorToEnd(keys.hasShiftDown());
            return true;
        }
        return false;
    }

    public void insertText(String text) {
        insertText(message(), text);
    }

    // Replaces the selection with the text, keeps the result only when the validator accepts it, and moves past it.
    private void insertText(String message, String text) {
        if (selectionPos != cursorPos) message = deleteSelection(message);
        int at = clamp(cursorPos, 0, message.length());
        String edited = new StringBuilder(message).insert(at, text).toString();
        if (!validator.test(edited)) return;
        setMessage.accept(edited);
        cursorPos = Math.min(edited.length(), at + text.length());
        selectionPos = cursorPos;
    }

    public void moveBy(int direction, boolean selecting, CursorStep step) {
        if (step == CursorStep.WORD) moveByWords(direction, selecting);
        else moveByChars(direction, selecting);
    }

    public void moveByChars(int count) {
        moveByChars(count, false);
    }

    public void moveByChars(int count, boolean selecting) {
        cursorPos = byCodepoints(message(), cursorPos, count);
        resetSelectionIfNeeded(selecting);
    }

    public void moveByWords(int count) {
        moveByWords(count, false);
    }

    public void moveByWords(int count, boolean selecting) {
        cursorPos = wordPosition(message(), count, cursorPos);
        resetSelectionIfNeeded(selecting);
    }

    public void removeFromCursor(int count, CursorStep step) {
        if (step == CursorStep.WORD) removeWordsFromCursor(count);
        else removeCharsFromCursor(count);
    }

    public void removeWordsFromCursor(int count) {
        int target = wordPosition(message(), count, cursorPos);
        removeCharsFromCursor(target - cursorPos);
    }

    /** Deletes the selection, or that many characters from the cursor, backward when negative. */
    public void removeCharsFromCursor(int count) {
        String message = message();
        if (!message.isEmpty()) {
            String edited;
            if (selectionPos != cursorPos) {
                edited = deleteSelection(message);
            } else {
                int other = byCodepoints(message, cursorPos, count);
                int start = Math.min(other, cursorPos);
                int end = Math.max(other, cursorPos);
                edited = message.substring(0, start) + message.substring(end);
                if (count < 0) {
                    selectionPos = start;
                    cursorPos = start;
                }
            }
            setMessage.accept(edited);
        }
    }

    public void cut() {
        String message = message();
        setClipboard.accept(selected(message));
        setMessage.accept(deleteSelection(message));
    }

    public void paste() {
        insertText(message(), getClipboard.get());
        selectionPos = cursorPos;
    }

    public void copy() {
        setClipboard.accept(selected(message()));
    }

    public void selectAll() {
        selectionPos = 0;
        cursorPos = message().length();
    }

    public void setCursorToStart() {
        setCursorToStart(false);
    }

    public void setCursorToStart(boolean selecting) {
        cursorPos = 0;
        resetSelectionIfNeeded(selecting);
    }

    public void setCursorToEnd() {
        setCursorToEnd(false);
    }

    public void setCursorToEnd(boolean selecting) {
        cursorPos = message().length();
        resetSelectionIfNeeded(selecting);
    }

    public int getCursorPos() {
        return cursorPos;
    }

    // 26.3's one-argument form kept the other end of the selection where it was.
    public void setCursorPos(int position) {
        setCursorPos(position, true);
    }

    public void setCursorPos(int position, boolean selecting) {
        cursorPos = clampToMessage(position);
        resetSelectionIfNeeded(selecting);
    }

    public int getSelectionPos() {
        return selectionPos;
    }

    public void setSelectionPos(int position) {
        selectionPos = clampToMessage(position);
    }

    public void setSelectionRange(int cursor, int selection) {
        int length = message().length();
        cursorPos = clamp(cursor, 0, length);
        selectionPos = clamp(selection, 0, length);
    }

    public boolean isSelecting() {
        return cursorPos != selectionPos;
    }

    private void resetSelectionIfNeeded(boolean selecting) {
        if (!selecting) selectionPos = cursorPos;
    }

    private String message() {
        String message = getMessage.get();
        return message == null ? "" : message;
    }

    private int clampToMessage(int position) {
        return clamp(position, 0, message().length());
    }

    private String selected(String message) {
        int start = Math.min(cursorPos, selectionPos);
        int end = Math.max(cursorPos, selectionPos);
        return message.substring(clamp(start, 0, message.length()), clamp(end, 0, message.length()));
    }

    // Removes the selected text and leaves both ends at its start.
    private String deleteSelection(String message) {
        if (selectionPos == cursorPos) return message;
        int start = clamp(Math.min(cursorPos, selectionPos), 0, message.length());
        int end = clamp(Math.max(cursorPos, selectionPos), 0, message.length());
        cursorPos = start;
        selectionPos = start;
        return message.substring(0, start) + message.substring(end);
    }

    // Moves by whole code points, so a surrogate pair is never split.
    private static int byCodepoints(String text, int from, int count) {
        int position = clamp(from, 0, text.length());
        int step = count < 0 ? -1 : 1;
        for (int i = 0; i != count; i += step) {
            if (step < 0 ? position <= 0 : position >= text.length()) break;
            position = step < 0 ? text.offsetByCodePoints(position, -1) : text.offsetByCodePoints(position, 1);
        }
        return position;
    }

    // A word ends at a space: moving right skips the rest of the word then the spaces after it, left the reverse.
    static int wordPosition(String text, int count, int from) {
        int position = clamp(from, 0, text.length());
        boolean back = count < 0;
        for (int i = 0; i < Math.abs(count); i++) {
            if (back) {
                while (position > 0 && text.charAt(position - 1) == ' ') position--;
                while (position > 0 && text.charAt(position - 1) != ' ') position--;
            } else {
                while (position < text.length() && text.charAt(position) != ' ') position++;
                while (position < text.length() && text.charAt(position) == ' ') position++;
            }
        }
        return position;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
