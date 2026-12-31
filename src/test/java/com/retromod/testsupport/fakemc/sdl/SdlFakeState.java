/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** What the fake SDL, LWJGL and Minecraft classes share with a test, loaded once beside them. */
public final class SdlFakeState {

    /** One dialog SDL was asked to show: its kind, properties, filter and the thread it was asked on. */
    public record ShownDialog(int kind, Map<String, Object> properties, String filterName, String filterPattern, String thread) {}

    /** One message box SDL was asked to show: its icon flags, texts, and each button as "id label flags". */
    public record ShownMessageBox(int flags, String title, String message, List<String> buttons) {}

    // The paths the next dialog answers with; null answers with SDL's error.
    public static volatile List<String> answer = List.of();
    // Whether SDL answers from a thread of its own, as on Windows, instead of inside the call, as on macOS.
    public static volatile boolean answerOnOwnThread;
    // Whether that thread answers only once the main thread has pumped SDL's events, as a system that answers through them does.
    public static volatile boolean answerAfterFirstPump;
    public static volatile CountDownLatch firstPump = new CountDownLatch(1);
    public static volatile boolean minecraftRunning = true;
    // The button ID the next message box answers with; -1 is SDL's answer for a box closed without a button.
    public static volatile int messageBoxChoice;
    public static volatile long currentWindow;
    public static volatile Thread mainThread;
    public static ExecutorService main;

    public static final List<ShownDialog> shown = new ArrayList<>();
    public static final List<ShownMessageBox> messageBoxes = new ArrayList<>();
    public static final Map<Integer, Map<String, Object>> properties = new ConcurrentHashMap<>();
    public static final List<Integer> destroyedProperties = new ArrayList<>();
    public static final AtomicInteger pumps = new AtomicInteger();
    public static final AtomicInteger freed = new AtomicInteger();

    // Native memory as LWJGL reads it: an address holds a UTF-8 string, a pointer, or a filter struct.
    public static final Map<Long, Object> memory = new ConcurrentHashMap<>();
    private static final AtomicLong nextAddress = new AtomicLong(0x1000);

    private SdlFakeState() {}

    /** Starts a fresh main thread and clears everything a previous test left. */
    public static void reset() throws Exception {
        if (main != null) main.shutdownNow();
        main = Executors.newSingleThreadExecutor(task -> new Thread(task, "fake-main"));
        mainThread = main.submit(Thread::currentThread).get();
        answer = List.of();
        answerOnOwnThread = false;
        answerAfterFirstPump = false;
        firstPump = new CountDownLatch(1);
        minecraftRunning = true;
        messageBoxChoice = 0;
        currentWindow = 0;
        shown.clear();
        messageBoxes.clear();
        properties.clear();
        destroyedProperties.clear();
        pumps.set(0);
        freed.set(0);
        memory.clear();
    }

    /** Stores a value at a new address, eight bytes apart like pointers. */
    public static long allocate(Object value) {
        long address = nextAddress.getAndAdd(64);
        memory.put(address, value);
        return address;
    }

    /** A NULL-terminated array of pointers to the given strings, as SDL hands a dialog's answer to its callback. */
    public static long pathList(List<String> paths) {
        long list = nextAddress.getAndAdd(8L * (paths.size() + 1) + 64);
        for (int index = 0; index < paths.size(); index++) memory.put(list + 8L * index, allocate(paths.get(index)));
        return list;
    }

    /** A NUL-terminated UTF-8 buffer, read back as text. */
    public static String text(ByteBuffer value) {
        byte[] bytes = new byte[value.remaining() - 1];
        value.duplicate().get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /** A snapshot of one property set. */
    public static Map<String, Object> copy(Map<String, Object> values) {
        return new HashMap<>(values);
    }

    /** The globs a mod hands tinyfd, each a pointer to its string. */
    public static long[] globs(String... patterns) {
        List<Long> addresses = new ArrayList<>();
        for (String pattern : patterns) addresses.add(allocate(pattern));
        return addresses.stream().mapToLong(Long::longValue).toArray();
    }
}
