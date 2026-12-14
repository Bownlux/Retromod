/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.LongArgument;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.CustomSuggestion;
import net.minecraft.commands.suggestions.SuggestLiteralString;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.PermissionSet;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Turns the arguments, suggestions and requirements of mods built for 26.3 into the forms 26.4 accepts. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class LegacyCommandNodes {

    // The level a requirement falls back to when nothing shows the level it wanted: the owners', never an open one.
    private static final int OWNER_LEVEL = 4;
    // The copy the requirement adapter gives a predicate class whose test reads only the source's permissions.
    private static final String PERMISSION_FORM = "retromod$testPermissions";
    // Brigadier's own requirement on a new node, which 26.4 accepts as it is.
    private static final Predicate DEFAULT_REQUIREMENT = LiteralArgumentBuilder.literal("retromod").getRequirement();
    // The NeoForge class that registers client commands and hands out their source.
    private static final String NEOFORGE_CLIENT_COMMANDS = "net.neoforged.neoforge.client.ClientCommandHandler";

    private LegacyCommandNodes() {}

    /** {@code Commands.argument}, with a 26.3 argument type wrapped first. */
    public static RequiredArgumentBuilder argument(String name, ArgumentType type) {
        ArgumentType wrapped = wrap(type);
        return withOwnSuggestions(Commands.argument(name, wrapped), wrapped);
    }

    /** Brigadier's {@code RequiredArgumentBuilder.argument}, with a 26.3 argument type wrapped first. */
    public static RequiredArgumentBuilder brigadierArgument(String name, ArgumentType type) {
        ArgumentType wrapped = wrap(type);
        return withOwnSuggestions(RequiredArgumentBuilder.argument(name, wrapped), wrapped);
    }

    // Clients read such an argument as a plain string, which suggests nothing, so the node lists its choices instead.
    // Minecraft's literal suggestion carries them to every client and runs there, so client commands need no server.
    // A suggestion the mod sets on the node afterwards replaces this one, as it would have replaced the argument's.
    private static RequiredArgumentBuilder withOwnSuggestions(RequiredArgumentBuilder builder, ArgumentType type) {
        if (!sentAsString(type)) return builder;
        return builder.suggests(new SuggestLiteralString(List.copyOf(type.getExamples())).toBrigadier());
    }

    /** Whether clients receive {@code type} as a host string argument; such a stand-in lists every choice as an example. */
    static boolean sentAsString(ArgumentType type) {
        // The host's own string wrappers suggest nothing either way; only a stand-in such as NeoForge's enum argument counts.
        return type instanceof SerializableArgument.BrigadierWrapper wrapper
                && !type.getClass().getName().startsWith("net.minecraft.")
                && wrapper.argument() instanceof StringArgument;
    }

    /** {@code RequiredArgumentBuilder.suggests}, with a plain suggestion provider wrapped first. */
    public static RequiredArgumentBuilder suggests(RequiredArgumentBuilder builder, SuggestionProvider provider) {
        return builder.suggests(suggestion(provider));
    }

    /** The 26.4 form of an argument type, or the type itself when 26.4 already accepts it or nothing is known about it. */
    public static ArgumentType wrap(ArgumentType type) {
        if (type == null || type instanceof SerializableArgument.BrigadierWrapper) return type;
        ArgumentType builtIn = brigadierType(type);
        if (builtIn != null) return builtIn;
        ArgumentType registered = registeredType(type);
        if (registered != null) return registered;
        LegacyLog.warnOnce("argument:" + type.getClass().getName(), "The command argument type " + type.getClass().getName()
                + " was never registered, so it has no 26.4 form and a 26.4 server stops when it builds a command that "
                + "uses it. Report this line with the Retromod version and the mod name.");
        return type;
    }

    // Brigadier's own types map to 26.4's wrappers with the same bounds and string kind.
    private static ArgumentType brigadierType(ArgumentType type) {
        if (type instanceof IntegerArgumentType ints) {
            boolean open = ints.getMinimum() == Integer.MIN_VALUE && ints.getMaximum() == Integer.MAX_VALUE;
            return open ? IntegerArgument.integer() : IntegerArgument.integer(ints.getMinimum(), ints.getMaximum());
        }
        if (type instanceof LongArgumentType longs) {
            boolean open = longs.getMinimum() == Long.MIN_VALUE && longs.getMaximum() == Long.MAX_VALUE;
            return open ? LongArgument.longArg() : LongArgument.longArg(longs.getMinimum(), longs.getMaximum());
        }
        if (type instanceof FloatArgumentType floats) {
            boolean open = floats.getMinimum() == -Float.MAX_VALUE && floats.getMaximum() == Float.MAX_VALUE;
            return open ? FloatArgument.floatArg() : FloatArgument.floatArg(floats.getMinimum(), floats.getMaximum());
        }
        if (type instanceof DoubleArgumentType doubles) {
            boolean open = doubles.getMinimum() == -Double.MAX_VALUE && doubles.getMaximum() == Double.MAX_VALUE;
            return open ? DoubleArgument.doubleArg() : DoubleArgument.doubleArg(doubles.getMinimum(), doubles.getMaximum());
        }
        if (type instanceof BoolArgumentType) return BooleanArgument.bool();
        if (type instanceof StringArgumentType strings) {
            return switch (strings.getType()) {
                case SINGLE_WORD -> StringArgument.word();
                case QUOTABLE_PHRASE -> StringArgument.string();
                case GREEDY_PHRASE -> StringArgument.greedyString();
            };
        }
        return null;
    }

    // An old custom type some mod registered: its codec, in the host registry, knows the class and builds the wrapper.
    private static ArgumentType registeredType(ArgumentType type) {
        for (Object entry : BuiltInRegistries.COMMAND_ARGUMENT_TYPE) {
            if (entry instanceof SerializableArgument.Type argumentType
                    && argumentType.streamCodec() instanceof Function wrapper
                    && wrapper.apply(type) instanceof ArgumentType wrapped) {
                return wrapped;
            }
        }
        return null;
    }

    /** The 26.4 form of a suggestion provider: the client asks the server for it, or runs it itself on a NeoForge client command. */
    public static SuggestionProvider suggestion(SuggestionProvider provider) {
        if (provider == null || provider instanceof CustomSuggestion.BrigadierWrapper) return provider;
        // NeoForge cannot ask a server for a client command's suggestions, so those run on the client with its source.
        Method clientSource = neoForgeClientSource();
        if (clientSource != null) return new LegacyClientSuggestion(provider, clientSource).toBrigadier();
        return new LegacySuggestion(provider).toBrigadier();
    }

    // NeoForge's client command handler posts the event that registers client commands, so it is on the stack meanwhile.
    private static Method neoForgeClientSource() {
        Class<?> handler = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> frames
                .map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type.getName().equals(NEOFORGE_CLIENT_COMMANDS))
                .findFirst().orElse(null));
        if (handler == null) return null;
        try {
            return handler.getMethod("getSource");
        } catch (NoSuchMethodException changedHandler) {
            return null;
        }
    }

    /** {@code ArgumentBuilder.requires}, with a requirement 26.4 refuses in its command tree turned into a permission check. */
    public static ArgumentBuilder requires(ArgumentBuilder builder, Predicate requirement) {
        return builder.requires(treeForm(requirement));
    }

    // Permission checks and brigadier's default stay, since 26.4 keeps both in its command tree.
    private static Predicate treeForm(Predicate requirement) {
        if (requirement == null || requirement instanceof PermissionProviderCheck || requirement == DEFAULT_REQUIREMENT) {
            return requirement;
        }
        Predicate onPermissions = permissionForm(requirement);
        if (onPermissions != null) return permissionRequirement(onPermissions);
        // A predicate class declared for another source, such as a Fabric client command's, keeps its exact check.
        if (testsOtherSource(requirement)) return requirement;
        // A lambda kept in a field or returned by a helper cannot be read here, so it needs the owners' level.
        String owner = requirement.getClass().getName();
        int lambda = owner.indexOf("$$Lambda");
        return serverRequirement(requirement, lambda < 0 ? owner : owner.substring(0, lambda), OWNER_LEVEL);
    }

    // The adapter's copy of a predicate class's test on the permission set, when the instance's own test is the one copied.
    private static Predicate permissionForm(Predicate requirement) {
        try {
            Class<?> type = requirement.getClass();
            Method copy = type.getMethod(PERMISSION_FORM, PermissionSet.class);
            if (copy.getDeclaringClass() != type.getMethod("test", CommandSourceStack.class).getDeclaringClass()) return null;
            // The copy is public, but a predicate class that is not public still needs this to be called from here.
            copy.trySetAccessible();
            MethodHandle bound = MethodHandles.lookup().unreflect(copy).bindTo(requirement);
            return permissions -> testPermissions(bound, permissions);
        } catch (ReflectiveOperationException | RuntimeException notCopied) {
            return null;
        }
    }

    private static boolean testPermissions(MethodHandle bound, Object permissions) {
        try {
            return (boolean) bound.invoke(permissions);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static boolean testsOtherSource(Predicate requirement) {
        for (Class<?> type = requirement.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Type declared : type.getGenericInterfaces()) {
                if (declared instanceof ParameterizedType predicate && predicate.getRawType() == Predicate.class
                        && predicate.getActualTypeArguments()[0] instanceof Class<?> source) {
                    return !source.isAssignableFrom(CommandSourceStack.class);
                }
            }
        }
        return false;
    }

    /** A requirement that read only the source's permissions, rewritten to take them: a 26.4 permission check. */
    public static Predicate permissionRequirement(Predicate onPermissions) {
        return new PermissionProviderCheck(new LegacyPermissionCheck(onPermissions));
    }

    /** A requirement that reads more of the source than its permissions, as a check for {@code level} alone. */
    public static Predicate serverRequirement(Predicate original, String owner, int level) {
        // 26.4 keeps only permission checks in the command tree, so the rest of the old check cannot run.
        LegacyLog.warnOnce("requirement:" + owner + ":" + level, "A command in " + owner + " checks more than "
                + "permissions before it runs, which 26.4 no longer allows. It now needs permission level " + level + ".");
        return permissionRequirement(set -> hasPermission(set, level));
    }

    /** The old {@code hasPermission(level)} asked of a permission set, for requirements rewritten to take one. */
    public static boolean hasPermission(Object permissions, int level) {
        return ((PermissionSet) permissions).hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(level)));
    }
}
