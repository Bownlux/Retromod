// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

public class ParseBox {
    public static class Result {
        public String commandString() { throw new UnsupportedOperationException(); }
        public com.mojang.brigadier.context.ContextChain<CommandSourceStack> unpack()
                throws com.mojang.brigadier.exceptions.CommandSyntaxException {
            throw new UnsupportedOperationException();
        }
    }
}
