package com.mojang.brigadier;

public class StringReader {
    private final String string;
    private int cursor;
    public StringReader(String string) { this.string = string; }
    public String readRemaining() { String rest = string.substring(cursor); cursor = string.length(); return rest; }
}
