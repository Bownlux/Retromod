// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

import com.mojang.brigadier.ParseResults;
import net.minecraft.commands.suggestions.SuggestionContext;

public class SuggestionBox {
    public Result parse(String command, SuggestionContext context) { throw new UnsupportedOperationException(); }

    public class Result {
        public ParseResults<SuggestionContext> parseResults() { throw new UnsupportedOperationException(); }
    }
}
