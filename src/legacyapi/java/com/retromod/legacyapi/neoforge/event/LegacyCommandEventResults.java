/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.event;

import com.mojang.brigadier.ParseResults;
import com.retromod.legacyapi.minecraft.commands.LegacyCommandParseResults264;
import com.retromod.shim.common.embedded.LegacyLog;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseBox;
import net.neoforged.neoforge.event.CommandEvent;

/** NeoForge 26.3's command event parse results, rebuilt from the command NeoForge 26.4 parsed and the source it runs as. */
public final class LegacyCommandEventResults {

    // NeoForge 26.4's event carries no source, so the mixin Retromod adds beside this class records it at the head of
    // Commands.performCommand, before the event is posted. A parse result is equal only to itself.
    private static final Map<ParseBox.Result, CommandSourceStack> SOURCES = Collections.synchronizedMap(new WeakHashMap<>());
    // What each event last showed old listeners, so results handed back unchanged leave 26.4's parse in place.
    private static final Map<CommandEvent, Shown> SHOWN = Collections.synchronizedMap(new WeakHashMap<>());

    /** The command an event is about: the text the player typed and the source it runs as. */
    private record Command(String text, CommandSourceStack source) {}

    /** What an event shows old listeners: its command, and the old results that stand for its current parse result. */
    private record Shown(Command command, ParseBox.Result result, ParseResults<CommandSourceStack> results) {}

    private LegacyCommandEventResults() {}

    /** Records the source NeoForge 26.4 runs {@code result} as; the mixin Retromod adds with this class calls it. */
    public static void remember(ParseBox.Result result, CommandSourceStack source) {
        if (result != null && source != null) SOURCES.put(result, source);
    }

    /** {@code event.getParseResults()}: 26.4's parse with the command source at every level, as 26.3 parsed it. */
    public static ParseResults<CommandSourceStack> getParseResults(CommandEvent event) {
        ParseBox.Result current = event.getParseResults();
        Shown shown = SHOWN.get(event);
        if (shown != null && shown.result() == current) return shown.results();
        // A listener before this one dropped the results, and 26.3 handed on its null too.
        if (current == null) return null;
        Command command = shown != null ? shown.command() : commandOf(current, null);
        ParseResults<CommandSourceStack> results = LegacyCommandParseResults264.of(command.source(), current);
        SHOWN.put(event, new Shown(command, current, results));
        return results;
    }

    /** {@code event.setParseResults(results)}: other results run in place of the command's, as on 26.3. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void setParseResults(CommandEvent event, ParseResults<CommandSourceStack> results) {
        ParseBox.Result current = event.getParseResults();
        Shown shown = SHOWN.get(event);
        if (shown != null && shown.result() == current && shown.results() == results) return;
        Command command = shown != null ? shown.command() : commandOf(current, results);
        // 26.3 built the new results with the text the player typed and ran them as the command's source; 26.4 does
        // the same with a parse result that holds them. Null stays null, and the command fails on it as on 26.3.
        ParseBox.Result replaced = results == null ? null : new ParseBox.Result(command.text(), (ParseResults) results);
        event.setParseResults(replaced);
        SHOWN.put(event, new Shown(command, replaced, results));
    }

    // The command as the event first shows it; a parse result another listener dropped leaves only the new results' text.
    private static Command commandOf(ParseBox.Result current, ParseResults<?> results) {
        if (current == null) return new Command(results == null ? null : results.getReader().getString(), null);
        CommandSourceStack source = SOURCES.get(current);
        // Results another mod's copy of this class set are not recorded here, but they carry the source they were shown with.
        if (source == null) {
            Object parsedWith = LegacyCommandParseResults264.parseOf(current).getContext().getSource();
            if (parsedWith instanceof CommandSourceStack own) source = own;
        }
        if (source == null) {
            LegacyLog.warnOnce("command event source", "An old NeoForge command listener read a command without its source. "
                    + "On NeoForge 26.4 it sees no source when its mod got no Retromod command hook, or when a listener built "
                    + "for 26.4 replaced the command before it.");
        }
        return new Command(current.commandString(), source);
    }
}
