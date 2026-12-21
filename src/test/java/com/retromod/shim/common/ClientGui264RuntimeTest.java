/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The rebuilt text field and sound debug line on their own, without a game: editing, selection and the old counts text. */
class ClientGui264RuntimeTest {

    private static final String TEXT_FIELD = LegacyClientGui264.TEXT_FIELD.replace('/', '.');

    @Test
    void theRebuiltTextFieldEditsLike263() throws Exception {
        AtomicReference<String> text = new AtomicReference<>("hello world");
        AtomicReference<String> clipboard = new AtomicReference<>("");
        Object field = field(text, clipboard, value -> value.length() <= 20);

        call(field, "insertText", new Class<?>[] {String.class}, "!");
        assertEquals("hello world!", text.get(), "a new field starts with its cursor at the end");
        call(field, "moveByWords", new Class<?>[] {int.class, boolean.class}, -1, false);
        assertEquals(6, call(field, "getCursorPos", new Class<?>[0]), "a word step left stops at the word's start");
        call(field, "removeCharsFromCursor", new Class<?>[] {int.class}, -1);
        assertEquals("helloworld!", text.get(), "a backward delete removes the space before the cursor");
        assertEquals(5, call(field, "getCursorPos", new Class<?>[0]));
        call(field, "selectAll", new Class<?>[0]);
        call(field, "cut", new Class<?>[0]);
        assertEquals("", text.get());
        assertEquals("helloworld!", clipboard.get());
        call(field, "paste", new Class<?>[0]);
        call(field, "paste", new Class<?>[0]);
        assertEquals("helloworld!", text.get(), "an edit the validator refuses leaves the text as it was");
    }

    @Test
    void setCursorPosKeepsTheSelectionAnchorLike263() throws Exception {
        AtomicReference<String> text = new AtomicReference<>("abcdef");
        Object field = field(text, new AtomicReference<>(""), value -> true);

        call(field, "setCursorToStart", new Class<?>[0]);
        call(field, "setCursorPos", new Class<?>[] {int.class}, 3);
        assertEquals(0, call(field, "getSelectionPos", new Class<?>[0]), "the one-argument form selects from where the cursor was");
        call(field, "setCursorPos", new Class<?>[] {int.class, boolean.class}, 4, false);
        assertEquals(4, call(field, "getSelectionPos", new Class<?>[0]), "and the two-argument form resets it when asked");
    }

    @Test
    void setSelectionRangeTakesTheCursorFirstLike263() throws Exception {
        AtomicReference<String> text = new AtomicReference<>("abcdef");
        Object field = field(text, new AtomicReference<>(""), value -> true);

        call(field, "setSelectionRange", new Class<?>[] {int.class, int.class}, 1, 4);
        assertEquals(1, call(field, "getCursorPos", new Class<?>[0]), "the first argument is the cursor");
        assertEquals(4, call(field, "getSelectionPos", new Class<?>[0]), "the second argument is the selection's other end");
    }

    @Test
    void theChannelCountsRead263sWay() throws Throwable {
        Class<?> debug = Class.forName(LegacyClientGui264.SOUND_DEBUG.replace('/', '.'));
        MethodHandle format = MethodHandles.privateLookupIn(debug, MethodHandles.lookup())
                .findStatic(debug, "format", MethodType.methodType(String.class, String.class));

        assertEquals("Sounds: 3/247 + 1/8", (String) format.invoke("3/247 static + 1/8 streaming"));
        assertEquals("Sounds: no device", (String) format.invoke("no device"), "another shape keeps 26.4's words");
    }

    // Method handles resolve only the member they name, so the Minecraft types in other signatures are never loaded.
    private static Object field(AtomicReference<String> text, AtomicReference<String> clipboard, Predicate<String> valid)
            throws Exception {
        MethodHandle constructor = MethodHandles.publicLookup().findConstructor(Class.forName(TEXT_FIELD),
                MethodType.methodType(void.class, Supplier.class, Consumer.class, Supplier.class, Consumer.class, Predicate.class));
        Supplier<String> get = text::get;
        Consumer<String> set = text::set;
        Supplier<String> paste = clipboard::get;
        Consumer<String> copy = clipboard::set;
        try {
            return constructor.invoke(get, set, paste, copy, valid);
        } catch (Throwable failed) {
            throw new AssertionError("the rebuilt text field could not be built", failed);
        }
    }

    // The return type is what each call names; only the getters in these tests return an int.
    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Class<?> returns = name.startsWith("get") ? int.class : void.class;
        MethodHandle handle = MethodHandles.publicLookup().findVirtual(target.getClass(), name, MethodType.methodType(returns, types));
        Object[] all = new Object[args.length + 1];
        all[0] = target;
        System.arraycopy(args, 0, all, 1, args.length);
        try {
            return handle.invokeWithArguments(all);
        } catch (Throwable failed) {
            throw new AssertionError(name + " failed on the rebuilt text field", failed);
        }
    }
}
