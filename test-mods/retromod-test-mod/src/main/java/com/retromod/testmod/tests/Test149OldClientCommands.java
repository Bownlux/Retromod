/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.client.command.v1.ClientCommandManager;
import net.minecraft.text.Text;

/** The 1.17 client command API v1, which seven old mods use: commands registered on the old dispatcher. */
public final class Test149OldClientCommands implements Test {

    @Override
    public String description() {
        return "a client command v1 literal registers on the old dispatcher, whose commands join the host's";
    }

    @Override
    public TestResult run() {
        try {
            ClientCommandManager.DISPATCHER.register(ClientCommandManager.literal("retromod_v1_client").executes(context -> {
                context.getSource().sendFeedback(Text.literal("retromod client command v1"));
                return context.getSource().getWorld() != null ? 1 : 0;
            }));
        } catch (RuntimeException | LinkageError e) {
            return TestResult.fail("registering threw " + e);
        }
        return ClientCommandManager.DISPATCHER.getRoot().getChild("retromod_v1_client") != null
                ? TestResult.success() : TestResult.fail("the old dispatcher has no retromod_v1_client node");
    }
}
