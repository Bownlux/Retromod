package com.mojang.brigadier.arguments;

import com.mojang.brigadier.StringReader;

public class BoolArgumentType implements ArgumentType<Boolean> {
    public static BoolArgumentType bool() { return new BoolArgumentType(); }
    @Override public Boolean parse(StringReader reader) { return Boolean.valueOf(reader.readRemaining()); }
}
