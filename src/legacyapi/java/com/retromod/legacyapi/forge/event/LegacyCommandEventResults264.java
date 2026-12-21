/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.event;

import com.mojang.brigadier.ParseResults;
import com.retromod.legacyapi.minecraft.commands.LegacyCommandParseResults264;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseBox;
import net.minecraftforge.event.CommandEvent;

/** Forge 26.3's command event parse results on Forge 26.4, rebuilt from the event's parse result and its command source. */
public final class LegacyCommandEventResults264 {

    // What each event last showed old listeners, so results handed back unchanged leave 26.4's parse in place.
    private static final Map<CommandEvent, Shown> SHOWN = Collections.synchronizedMap(new WeakHashMap<>());

    /** An event's parse result and the old results that stand for it. */
    private record Shown(ParseBox.Result result, ParseResults<CommandSourceStack> results) {}

    private LegacyCommandEventResults264() {}

    /** {@code event.getParseResults()}: 26.4's parse with the event's command source at every level, as 26.3 parsed it. */
    public static ParseResults<CommandSourceStack> getParseResults(CommandEvent event) {
        ParseBox.Result current = event.getParseResults();
        Shown shown = SHOWN.get(event);
        if (shown != null && shown.result() == current) return shown.results();
        // A listener before this one dropped the results, and 26.3 handed on its null too.
        if (current == null) return null;
        ParseResults<CommandSourceStack> results = LegacyCommandParseResults264.of(event.getContext(), current);
        SHOWN.put(event, new Shown(current, results));
        return results;
    }

    /** {@code event.setParseResults(results)}: other results run in place of the command's, as on 26.3. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void setParseResults(CommandEvent event, ParseResults<CommandSourceStack> results) {
        ParseBox.Result current = event.getParseResults();
        Shown shown = SHOWN.get(event);
        if (shown != null && shown.result() == current && shown.results() == results) return;
        // 26.4 keeps the typed text beside the parse; new results keep the command's own text, as 26.3 ran them.
        String text = current != null ? current.commandString() : results == null ? null : results.getReader().getString();
        ParseBox.Result replaced = results == null ? null : new ParseBox.Result(text, (ParseResults) results);
        event.setParseResults(replaced);
        SHOWN.put(event, new Shown(replaced, results));
    }
}
