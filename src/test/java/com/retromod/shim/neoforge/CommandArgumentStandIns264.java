/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/** Stand-ins of 26.4's serializable argument and string argument, compiled against a real brigadier jar. */
final class CommandArgumentStandIns264 {

    static final String STRING_ARGUMENT = "net.minecraft.commands.arguments.StringArgument";

    private static final Map<String, String> SOURCES = Map.of(
            "net/minecraft/commands/arguments/SerializableArgument.java", """
                    package net.minecraft.commands.arguments;

                    public interface SerializableArgument<T> {
                        interface BrigadierWrapper<T> extends com.mojang.brigadier.arguments.ArgumentType<T> {
                            SerializableArgument<T> argument();
                        }
                    }
                    """,
            "net/minecraft/commands/arguments/StringArgument.java", """
                    package net.minecraft.commands.arguments;

                    import com.mojang.brigadier.StringReader;
                    import com.mojang.brigadier.arguments.ArgumentType;
                    import com.mojang.brigadier.exceptions.CommandSyntaxException;

                    // The host's word argument: one shared network form, handed out in a wrapper.
                    public abstract class StringArgument implements SerializableArgument<String> {
                        public static final StringArgument WORD = new StringArgument() {};

                        public static ArgumentType<String> word() { return new Word(); }

                        static final class Word implements SerializableArgument.BrigadierWrapper<String> {
                            @Override public SerializableArgument<String> argument() { return WORD; }
                            @Override public String parse(StringReader reader) throws CommandSyntaxException {
                                return reader.readUnquotedString();
                            }
                        }
                    }
                    """);

    private CommandArgumentStandIns264() {}

    /** The stand-ins' class files by internal name. */
    static Map<String, byte[]> compile(Path brigadier, Path work) throws Exception {
        Path src = work.resolve("standins-src");
        Path out = work.resolve("standins");
        Files.createDirectories(out);
        String[] args = new String[SOURCES.size() + 8];
        int i = 0;
        for (String arg : new String[] {"-d", out.toString(), "--release", "17", "-nowarn", "-cp", brigadier.toString()}) {
            args[i++] = arg;
        }
        for (Map.Entry<String, String> source : SOURCES.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args[i++] = file.toString();
        }
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int status = ToolProvider.getSystemJavaCompiler().run(null, null, errors, java.util.Arrays.copyOf(args, i));
        if (status != 0) throw new IllegalStateException("The 26.4 argument stand-ins did not compile:\n" + errors);
        Map<String, byte[]> classes = new LinkedHashMap<>();
        try (Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                String name = out.relativize(file).toString().replace(File.separatorChar, '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }
}
