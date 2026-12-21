/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.command;

import com.retromod.loaderapi.fabric.v26.HostEvents;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;

import java.util.Collection;
import java.util.List;

/** The old client command API v1 {@code ClientCommandManager.DISPATCHER} on 26.x, joined to the host's client commands. */
public final class LegacyClientCommands {

    private static final String BRIGADIER = "com/mojang/brigadier/";
    private static final String NODE = BRIGADIER + "tree/CommandNode";
    static final Member NEW_DISPATCHER = Member.constructor(BRIGADIER + "CommandDispatcher", "()V");
    static final Member ROOT = Member.virtual(BRIGADIER + "CommandDispatcher", "getRoot",
            "()L" + BRIGADIER + "tree/RootCommandNode;");
    static final Member CHILDREN = Member.virtual(NODE, "getChildren", "()Ljava/util/Collection;");
    static final Member ADD_CHILD = Member.virtual(NODE, "addChild", "(L" + NODE + ";)V");
    static final String CALLBACK = "net/fabricmc/fabric/api/client/command/v2/ClientCommandRegistrationCallback";

    private static Object dispatcher;

    private LegacyClientCommands() {}

    /** Old {@code ClientCommandManager.DISPATCHER}, whose commands join the host tree at each world join. */
    public static synchronized Object dispatcher() {
        // Old mods register their commands here at startup; 26.x builds the client tree again on each join.
        if (dispatcher == null) {
            Object created = HostEvents.call(NEW_DISPATCHER);
            HostEvents.listen(CALLBACK, "EVENT", CALLBACK, "old client commands", args -> {
                copyCommands(created, args[0]);
                return null;
            });
            dispatcher = created;
        }
        return dispatcher;
    }

    /** Adds every command of {@code from} to {@code to}; a command that already exists there gets the old one merged in. */
    static void copyCommands(Object from, Object to) {
        Object target = HostEvents.call(ROOT, to);
        // A copy, so a command added to the old dispatcher while the host builds does not break the loop.
        for (Object command : List.copyOf((Collection<?>) HostEvents.call(CHILDREN, HostEvents.call(ROOT, from)))) {
            HostEvents.call(ADD_CHILD, target, command);
        }
    }
}
