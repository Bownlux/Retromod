/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The mods and dependency entries of a mods toml, in the [[table]] form and the inline array form, with where each value is written. */
public final class ModsTomlEntries {

    private static final Pattern KEY = Pattern.compile("^([A-Za-z0-9_.\"'-]+?)\\s*=\\s*");

    private ModsTomlEntries() {}

    /** One value: its text without quotes, the quote it is written with (0 for none), and where the file writes it. */
    public record Value(String text, char quote, int start, int end) {

        /** {@code text} written with this value's quote. */
        public String quoted(String text) {
            return quote == 0 ? text : quote + text + quote;
        }
    }

    /** One entry of {@code mods} or {@code dependencies.<owner>}: a [[...]] table, or an inline {...} table ending at {@code end}. */
    public record Entry(String array, boolean inline, int end, Map<String, Value> values) {

        public Entry {
            values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }

        /** The text of {@code key}, or null when the entry does not set it. */
        public String get(String key) {
            Value value = values.get(key);
            return value == null ? null : value.text();
        }

        /** Every key with its text. */
        public Map<String, String> texts() {
            Map<String, String> texts = new LinkedHashMap<>();
            values.forEach((key, value) -> texts.put(key, value.text()));
            return texts;
        }

        public boolean isMod() {
            return array.equals("mods");
        }

        public boolean isDependency() {
            return array.startsWith("dependencies.");
        }

        /** The quote this entry's modId uses, so a value added to it looks like the rest. */
        public char quote() {
            Value modId = values.get("modId");
            return modId == null || modId.quote() == 0 ? '"' : modId.quote();
        }

        /** Where a new key goes: right after the last value of the inline table. */
        public int afterLastValue() {
            return values.values().stream().mapToInt(Value::end).max().orElse(end - 1);
        }
    }

    /** One replacement of a span of the toml. */
    public record Edit(int start, int end, String text) {}

    /** A [name] or [[name]] header line: the name as written, and whether it starts an array entry. */
    public record Header(String written, boolean arrayTable) {

        /** The name without its outer quotes, so [["dependencies.x"]] names dependencies.x as its author meant. */
        public String name() {
            return unquote(written);
        }

        /** The dotted keys a TOML reader sees, each unquoted: "dependencies.x" is one key, dependencies."x" is two. */
        public List<String> keys() {
            List<String> keys = new ArrayList<>();
            int keyStart = 0;
            char quote = 0;
            for (int i = 0; i < written.length(); i++) {
                char c = written.charAt(i);
                // A dot inside a quoted key is part of the key, and an escaped quote does not end a basic string.
                if (quote != 0) {
                    if (c == '\\' && quote == '"') i++;
                    else if (c == quote) quote = 0;
                } else if (c == '"' || c == '\'') {
                    quote = c;
                } else if (c == '.') {
                    keys.add(unquote(written.substring(keyStart, i)));
                    keyStart = i + 1;
                }
            }
            keys.add(unquote(written.substring(keyStart)));
            return keys;
        }
    }

    /** Every mods and dependencies entry, in file order. */
    public static List<Entry> read(String toml) {
        List<Entry> entries = new ArrayList<>();
        if (toml == null) return entries;
        String table = "";
        boolean arrayTable = false;
        Map<String, Value> block = null;
        int lineStart = 0;
        while (lineStart < toml.length()) {
            int lineEnd = lineEnd(toml, lineStart);
            int indent = lineStart;
            while (indent < lineEnd && Character.isWhitespace(toml.charAt(indent))) indent++;
            String line = toml.substring(indent, lineEnd).strip();
            lineStart = nextLine(toml, lineEnd);
            if (line.isEmpty() || line.startsWith("#")) continue;
            Header header = header(line);
            if (header != null) {
                if (block != null) entries.add(new Entry(table, false, -1, block));
                // A [[name]] header starts one entry of an array of tables; a [name] header starts a plain table.
                table = header.name();
                arrayTable = header.arrayTable();
                block = arrayTable && (table.equals("mods") || table.startsWith("dependencies.")) ? new LinkedHashMap<>() : null;
                continue;
            }
            Matcher key = KEY.matcher(line);
            if (!key.find()) continue;
            String name = unquote(key.group(1));
            int valueStart = indent + key.end();
            String value = line.substring(key.end());
            // A multi-line string, such as a description, is skipped whole, so its lines never read as keys.
            if (value.startsWith("'''") || value.startsWith("\"\"\"")) {
                int close = toml.indexOf(value.substring(0, 3), valueStart + 3);
                lineStart = close < 0 ? toml.length() : nextLine(toml, lineEnd(toml, close));
                continue;
            }
            // The inline form writes the whole array as one value, such as dependencies.zoomify = [{modId = ...}].
            String path = table.isEmpty() || arrayTable ? name : table + "." + name;
            if (!arrayTable && (path.equals("mods") || path.startsWith("dependencies.")) && value.startsWith("[")) {
                int close = readInlineArray(toml, valueStart, path, entries);
                lineStart = close >= toml.length() ? toml.length() : nextLine(toml, lineEnd(toml, close - 1));
            } else if (block != null) {
                // A key written twice keeps its first value, here and in the inline form.
                block.putIfAbsent(name, value(toml, valueStart, lineEnd));
            }
        }
        if (block != null) entries.add(new Entry(table, false, -1, block));
        return entries;
    }

    /** The {...} tables of the inline dependencies arrays, in file order. */
    public static List<Entry> inlineDependencies(String toml) {
        return read(toml).stream().filter(entry -> entry.inline() && entry.isDependency()).toList();
    }

    /** The {...} tables of the inline mods array, in file order. */
    public static List<Entry> inlineMods(String toml) {
        return read(toml).stream().filter(entry -> entry.inline() && entry.isMod()).toList();
    }

    /** The toml with every edit made; edits must not overlap. */
    public static String apply(String toml, List<Edit> edits) {
        if (edits.isEmpty()) return toml;
        List<Edit> lastFirst = new ArrayList<>(edits);
        lastFirst.sort(Comparator.comparingInt(Edit::start).thenComparingInt(Edit::end).reversed());
        StringBuilder result = new StringBuilder(toml);
        for (Edit edit : lastFirst) result.replace(edit.start(), edit.end(), edit.text());
        return result.toString();
    }

    /** The header a trimmed line starts, or null when it is not one. */
    public static Header header(String line) {
        // Read by hand in one pass, because a regex for it backtracked in cubic time on a long line of blanks.
        if (!line.startsWith("[") || line.indexOf('\u0085') >= 0 || line.indexOf('\u2028') >= 0
                || line.indexOf('\u2029') >= 0) {
            return null;
        }
        // [[name]] is tried before [name], so a doubled bracket starts an array entry.
        Header header = line.startsWith("[[") ? header(line, 2, true) : null;
        return header != null ? header : header(line, 1, false);
    }

    /** Reads the name that starts at {@code from}: up to the first ] that only a second ], blanks and a comment follow. */
    private static Header header(String line, int from, boolean arrayTable) {
        int start = from;
        while (start < line.length() && isBlank(line.charAt(start))) start++;
        // A ] that is the name's first character cannot close it, so [] names nothing.
        for (int close = line.indexOf(']', start + 1); close >= 0; close = line.indexOf(']', close + 1)) {
            if (onlyCommentAfter(line, close + 1)) return new Header(line.substring(start, close).strip(), arrayTable);
        }
        // Blanks alone between the brackets, as in [ ], name the empty table.
        boolean blankName = start > from && start < line.length() && line.charAt(start) == ']'
                && onlyCommentAfter(line, start + 1);
        return blankName ? new Header("", arrayTable) : null;
    }

    /** Whether the line from {@code from} holds at most a second ], blanks, and a comment. */
    private static boolean onlyCommentAfter(String line, int from) {
        int i = from < line.length() && line.charAt(from) == ']' ? from + 1 : from;
        while (i < line.length() && isBlank(line.charAt(i))) i++;
        return i == line.length() || line.charAt(i) == '#';
    }

    /** The blanks a regex's \s matches, which a header allows around its name. */
    private static boolean isBlank(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r';
    }

    /** Reads the inline array whose [ is at {@code open}; returns the offset just past its ], or the text's length. */
    private static int readInlineArray(String toml, int open, String array, List<Entry> into) {
        int depth = 0;
        char quote = 0;
        Map<String, Value> table = null;
        int pairStart = -1;
        for (int i = open; i < toml.length(); i++) {
            char c = toml.charAt(i);
            // Inside a string nothing is structure, and an escaped quote does not end a basic string.
            if (quote != 0) {
                if (c == '\\' && quote == '"') i++;
                else if (c == quote) quote = 0;
                continue;
            }
            if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#') {
                // A comment runs to the end of its line.
                i = lineEnd(toml, i) - 1;
            } else if (c == '[' || c == '{') {
                depth++;
                // A brace right inside the array opens one entry.
                if (c == '{' && depth == 2) {
                    table = new LinkedHashMap<>();
                    pairStart = i + 1;
                }
            } else if (c == ']' || c == '}') {
                if (c == '}' && depth == 2 && table != null) {
                    putPair(toml, pairStart, i, table);
                    into.add(new Entry(array, true, i + 1, table));
                    table = null;
                }
                if (--depth == 0) return i + 1;
            } else if (c == ',' && depth == 2 && table != null) {
                // A comma ends a pair, unless it belongs to an array or table inside the value.
                putPair(toml, pairStart, i, table);
                pairStart = i + 1;
            }
        }
        return toml.length();
    }

    /** Reads one {@code key = value} pair written between {@code from} and {@code to}. */
    private static void putPair(String toml, int from, int to, Map<String, Value> table) {
        int start = from;
        // Skip the blanks and any comment lines before the key.
        while (start < to) {
            char c = toml.charAt(start);
            if (c == '#') start = Math.min(nextLine(toml, lineEnd(toml, start)), to);
            else if (Character.isWhitespace(c)) start++;
            else break;
        }
        Matcher key = KEY.matcher(toml).region(start, to);
        if (!key.lookingAt()) return;
        table.putIfAbsent(unquote(key.group(1)), value(toml, key.end(), to));
    }

    /** A quoted value up to its closing quote, or a bare value up to a comment or the line's end. */
    private static Value value(String toml, int start, int limit) {
        char first = start < limit ? toml.charAt(start) : 0;
        if (first == '"' || first == '\'') {
            for (int i = start + 1; i < limit; i++) {
                char c = toml.charAt(i);
                if (c == '\\' && first == '"') i++;
                else if (c == first) return new Value(toml.substring(start + 1, i), first, start, i + 1);
            }
            int end = trimmedEnd(toml, start + 1, limit);
            return new Value(toml.substring(start + 1, end), first, start, end);
        }
        int end = start;
        while (end < limit && toml.charAt(end) != '#' && toml.charAt(end) != '\n' && toml.charAt(end) != '\r') end++;
        end = trimmedEnd(toml, start, end);
        return new Value(toml.substring(start, end), (char) 0, start, end);
    }

    private static int trimmedEnd(String toml, int start, int end) {
        while (end > start && Character.isWhitespace(toml.charAt(end - 1))) end--;
        return end;
    }

    /** The offset of the line break that ends the line holding {@code from}, or the text's length. */
    private static int lineEnd(String toml, int from) {
        int i = from;
        while (i < toml.length() && toml.charAt(i) != '\n' && toml.charAt(i) != '\r') i++;
        return i;
    }

    /** The offset where the line after a line break at {@code lineEnd} starts. */
    private static int nextLine(String toml, int lineEnd) {
        if (lineEnd >= toml.length()) return toml.length();
        boolean crlf = toml.charAt(lineEnd) == '\r' && lineEnd + 1 < toml.length() && toml.charAt(lineEnd + 1) == '\n';
        return lineEnd + (crlf ? 2 : 1);
    }

    private static String unquote(String text) {
        String trimmed = text.strip();
        boolean quoted = trimmed.length() >= 2 && (trimmed.startsWith("\"") && trimmed.endsWith("\"")
                || trimmed.startsWith("'") && trimmed.endsWith("'"));
        return quoted ? trimmed.substring(1, trimmed.length() - 1) : trimmed;
    }
}
