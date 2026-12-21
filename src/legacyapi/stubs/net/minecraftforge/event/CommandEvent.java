// Compile-only stub of a Forge 26.4 host type for src/legacyapi; never packaged.
package net.minecraftforge.event;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.ParseBox;
import net.minecraftforge.eventbus.api.event.MutableEvent;

public final class CommandEvent extends MutableEvent {
    public CommandSourceStack getContext() { throw new UnsupportedOperationException(); }

    public ParseBox.Result getParseResults() { throw new UnsupportedOperationException(); }

    public void setParseResults(ParseBox.Result parse) { throw new UnsupportedOperationException(); }
}
