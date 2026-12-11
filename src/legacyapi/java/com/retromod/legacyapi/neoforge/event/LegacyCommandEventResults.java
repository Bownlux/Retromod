/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.event;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.retromod.shim.common.embedded.LegacyLog;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseBox;
import net.neoforged.neoforge.event.CommandEvent;

/** NeoForge 26.3's command event parse results, as a read-only view of the command NeoForge 26.4 parsed. */
public final class LegacyCommandEventResults {

    // The view handed out for each event, so a listener that hands it back unchanged changes nothing.
    private static final Map<CommandEvent, ParseResults<CommandSourceStack>> VIEWS = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyCommandEventResults() {}

    /** {@code event.getParseResults()}: the command text and its source; 26.4 parses against another context type. */
    public static ParseResults<CommandSourceStack> getParseResults(CommandEvent event) {
        return VIEWS.computeIfAbsent(event, unused -> view(event.getParseResults()));
    }

    /** {@code event.setParseResults(results)}: the command runs as typed, since 26.4 cannot take old results back. */
    public static void setParseResults(CommandEvent event, ParseResults<CommandSourceStack> results) {
        if (results == VIEWS.get(event)) return;
        LegacyLog.warnOnce("command event parse results", "An old command listener replaced a command's parse results,"
                + " which NeoForge 26.4 keeps in another form, so the command runs as it was typed");
    }

    private static ParseResults<CommandSourceStack> view(ParseBox.Result parsed) {
        CommandSourceStack source = null;
        try {
            source = parsed.unpack().getTopContext().getSource();
        } catch (CommandSyntaxException | RuntimeException unparsed) {
            // A command that does not parse has no source here; it fails as it would have.
        }
        return new ParseResults<>(new CommandContextBuilder<>(null, source, null, 0), new StringReader(parsed.commandString()), Map.of());
    }
}
