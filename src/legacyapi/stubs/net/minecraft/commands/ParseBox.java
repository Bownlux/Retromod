// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

public class ParseBox {
    public Result parse(com.mojang.brigadier.StringReader command, ParseContext context) { throw new UnsupportedOperationException(); }
    public static class Result {
        public Result(String command, com.mojang.brigadier.ParseResults<ParseContext> results) { throw new UnsupportedOperationException(); }
        public String commandString() { throw new UnsupportedOperationException(); }
        public com.mojang.brigadier.context.ContextChain<CommandSourceStack> unpack()
                throws com.mojang.brigadier.exceptions.CommandSyntaxException {
            throw new UnsupportedOperationException();
        }
    }
}
