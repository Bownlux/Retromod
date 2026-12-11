/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.command;

import com.retromod.loaderapi.fabric.v26.HostEvents;

import java.util.function.Consumer;

/** The old commands v0 {@code CommandRegistry} on 26.x, served by the host's command registration callback. */
public class LegacyServerCommands {

    /** The old {@code INSTANCE}. */
    public static final LegacyServerCommands INSTANCE = new LegacyServerCommands();

    static final String CALLBACK = "net/fabricmc/fabric/api/command/v2/CommandRegistrationCallback";

    /** Old public constructor; every instance registers into the same host event. */
    public LegacyServerCommands() {}

    /** Old {@code register(dedicated, consumer)}; a dedicated-only command joins only a dedicated server's tree, as in v0. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void register(boolean dedicated, Consumer consumer) {
        HostEvents.listen(CALLBACK, "EVENT", CALLBACK, "old server commands", args -> {
            if (!dedicated || "DEDICATED".equals(((Enum<?>) args[2]).name())) consumer.accept(args[0]);
            return null;
        });
    }
}
