/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Builds the command arguments, suggestions and requirements of 26.3 mods in the forms 26.4 accepts, on every loader. */
public final class LegacyCommands264 {

    static final String NODES = RebuiltApiClasses.ROOT + "minecraft/commands/LegacyCommandNodes";
    static final String SYNC = RebuiltApiClasses.ROOT + "minecraft/commands/synchronization/";
    private static final String HOST_SYNC = "net/minecraft/commands/synchronization/";
    private static final String COMMANDS = "net/minecraft/commands/Commands";
    private static final String BUILDERS = "com/mojang/brigadier/builder/";
    private static final String REQUIRED = BUILDERS + "RequiredArgumentBuilder";
    private static final String ARGUMENT_DESC =
            "(Ljava/lang/String;Lcom/mojang/brigadier/arguments/ArgumentType;)L" + REQUIRED + ";";
    private static final String PROVIDER = "Lcom/mojang/brigadier/suggestion/SuggestionProvider;";
    static final String REQUIRES = "(Ljava/util/function/Predicate;)L" + BUILDERS + "ArgumentBuilder;";
    static final String REQUIRES_HELPER = "(L" + BUILDERS + "ArgumentBuilder;" + REQUIRES.substring(1);

    // The argument info types 26.4 replaced with serializable arguments, each with its rebuilt stand-in.
    private static final String[][] INFO_TYPES = {
        {"ArgumentTypeInfo", "LegacyArgumentTypeInfo"},
        {"ArgumentTypeInfo$Template", "LegacyArgumentTypeInfo$Template"},
        {"SingletonArgumentInfo", "LegacySingletonArgumentInfo"},
        {"SingletonArgumentInfo$Template", "LegacySingletonArgumentInfo$Template"},
        {"ArgumentTypeInfos", "LegacyArgumentTypeInfos"},
    };

    private LegacyCommands264() {}

    /** Registers outside the host code pass, so the rebuilt helpers' own host calls are never sent back to them. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, NODES);
        for (String[] pair : INFO_TYPES) {
            RebuiltApiClasses.registerTree(t, SYNC + pair[1]);
            t.registerClassRedirect(HOST_SYNC + pair[0], SYNC + pair[1]);
        }
        // 26.4 sends and checks only serializable arguments, so each old argument is wrapped where the node is made.
        t.registerMethodRedirect(COMMANDS, "argument", ARGUMENT_DESC, NODES, "argument", ARGUMENT_DESC);
        t.registerMethodRedirect(REQUIRED, "argument", ARGUMENT_DESC, NODES, "brigadierArgument", ARGUMENT_DESC);
        // A plain suggestion provider becomes a custom suggestion the client asks the server for.
        t.registerMethodRedirect(REQUIRED, "suggests", "(" + PROVIDER + ")L" + REQUIRED + ";", NODES, "suggests",
                "(L" + REQUIRED + ";" + PROVIDER + ")L" + REQUIRED + ";", true);
        // Every requirement passes through a helper that turns it into a permission check, wherever it was made.
        for (String builder : new String[] {"ArgumentBuilder", "LiteralArgumentBuilder", "RequiredArgumentBuilder"}) {
            t.registerWrappingMethodRedirect(BUILDERS + builder, "requires", REQUIRES, NODES, "requires", REQUIRES_HELPER);
        }
        // A requirement lambda's body has to be read to keep its exact check, so a class adapter does that.
        t.enablePostProcess(LegacyCommandRequirement264Adapter.FLAG);
    }
}
