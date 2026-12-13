// Compile-only stub of a Brigadier type the host ships, for src/legacyapi; never packaged.
package com.mojang.brigadier.exceptions;

public class CommandSyntaxException extends Exception {
    public CommandSyntaxException(CommandExceptionType type, com.mojang.brigadier.Message message) {
        throw new UnsupportedOperationException();
    }
    public CommandSyntaxException(CommandExceptionType type, com.mojang.brigadier.Message message, String input, int cursor) {
        throw new UnsupportedOperationException();
    }
}
