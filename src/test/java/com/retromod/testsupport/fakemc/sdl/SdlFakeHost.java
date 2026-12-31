/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A 26.4 client's LWJGL and Minecraft as Retromod's rebuilt GLFW and tinyfd helpers see them, in a class loader of their own. */
public final class SdlFakeHost {

    private static final String FAKES = "com/retromod/testsupport/fakemc/sdl/";
    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry(FAKES + "FakeSdlKeyboard", "org/lwjgl/sdl/SDLKeyboard"),
            Map.entry(FAKES + "FakeSdlVideo", "org/lwjgl/sdl/SDLVideo"),
            Map.entry(FAKES + "FakeSdlInit", "org/lwjgl/sdl/SDLInit"),
            Map.entry(FAKES + "FakeSdlEvents", "org/lwjgl/sdl/SDLEvents"),
            Map.entry(FAKES + "FakeSdlError", "org/lwjgl/sdl/SDLError"),
            Map.entry(FAKES + "FakeSdlProperties", "org/lwjgl/sdl/SDLProperties"),
            Map.entry(FAKES + "FakeSdlDialog", "org/lwjgl/sdl/SDLDialog"),
            Map.entry(FAKES + "FakeDialogFileCallbackI", "org/lwjgl/sdl/SDL_DialogFileCallbackI"),
            Map.entry(FAKES + "FakeDialogFileCallback", "org/lwjgl/sdl/SDL_DialogFileCallback"),
            Map.entry(FAKES + "FakeDialogFileFilter", "org/lwjgl/sdl/SDL_DialogFileFilter"),
            Map.entry(FAKES + "FakeMemoryUtil", "org/lwjgl/system/MemoryUtil"),
            Map.entry(FAKES + "FakePointer", "org/lwjgl/system/Pointer"),
            Map.entry(FAKES + "FakePointerBuffer", "org/lwjgl/PointerBuffer"),
            Map.entry(FAKES + "FakeSdlMessageBox", "org/lwjgl/sdl/SDLMessageBox"),
            Map.entry(FAKES + "FakeMessageBoxData", "org/lwjgl/sdl/SDL_MessageBoxData"),
            Map.entry(FAKES + "FakeMessageBoxButtonData", "org/lwjgl/sdl/SDL_MessageBoxButtonData"),
            Map.entry(FAKES + "FakeMessageBoxButtonData$Buffer", "org/lwjgl/sdl/SDL_MessageBoxButtonData$Buffer"),
            Map.entry(FAKES + "FakeMemoryStack", "org/lwjgl/system/MemoryStack"),
            Map.entry(FAKES + "FakeStruct", "org/lwjgl/system/Struct"),
            Map.entry(FAKES + "FakeDialogMinecraft", "net/minecraft/client/Minecraft"));

    // Everything else, SdlFakeState included, comes from the test's own loader, so a test reads the state the fakes write.
    private final ClassLoader loader;

    /** @param helpers internal names of Retromod's rebuilt classes to load from the build, such as LegacyGlfw */
    public SdlFakeHost(List<String> helpers) throws IOException {
        SimpleRemapper remapper = new SimpleRemapper(NAMES);
        Map<String, byte[]> classes = new HashMap<>();
        for (String fake : NAMES.keySet()) classes.put(NAMES.get(fake).replace('/', '.'), remap(read(fake), remapper));
        // A helper's nested classes load beside it, or their private and package access would cross loaders.
        for (String helper : helpers) {
            byte[] bytes = read(helper);
            classes.put(helper.replace('/', '.'), bytes);
            for (String nested : nestedClasses(bytes)) classes.put(nested.replace('/', '.'), read(nested));
        }
        loader = new ClassLoader(SdlFakeHost.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                byte[] bytes = classes.get(name);
                if (bytes == null) return super.loadClass(name, resolve);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> loaded = findLoadedClass(name);
                    return loaded != null ? loaded : defineClass(name, bytes, 0, bytes.length);
                }
            }
        };
    }

    /** A class as this host loads it. */
    public Class<?> type(String internalName) throws ClassNotFoundException {
        return Class.forName(internalName.replace('/', '.'), true, loader);
    }

    private static byte[] remap(byte[] bytes, SimpleRemapper remapper) {
        ClassWriter out = new ClassWriter(0);
        new ClassReader(bytes).accept(new ClassRemapper(out, remapper), 0);
        return out.toByteArray();
    }

    private static List<String> nestedClasses(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
        return node.innerClasses.stream().map(inner -> inner.name).filter(name -> name.startsWith(node.name + "$")).toList();
    }

    private static byte[] read(String internalName) throws IOException {
        try (InputStream in = SdlFakeHost.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            if (in == null) throw new IOException("missing class " + internalName);
            return in.readAllBytes();
        }
    }
}
