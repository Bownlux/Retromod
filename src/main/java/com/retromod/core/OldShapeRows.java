/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.shim.common.RebuiltApiClasses;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Reads {@code retromod/oldshape/26.1-on-26.4.tsv}: old 26.1 members and the rebuilt members that stand in for them on 26.4. */
public final class OldShapeRows {

    public static final String RESOURCE = "retromod/oldshape/26.1-on-26.4.tsv";
    /** Where the rebuilt members live; the table names each class relative to it. */
    public static final String BUILTIN_PACKAGE = RebuiltApiClasses.ROOT + "minecraft/oldshape/v26_1/";

    private static final List<String> COLUMNS = List.of("kind", "old_owner", "old_name", "old_desc",
            "builtin_class", "builtin_name", "builtin_desc", "label", "host_from", "note");
    private static final Pattern RELEASE = Pattern.compile("\\d+(\\.\\d+)+");

    /** What a row stands in for, by the instruction that reaches the old member. */
    public enum Kind {
        /** A virtual or interface call; the rebuilt member takes the receiver first. */
        METHOD,
        STATIC,
        /** A constructor; the rebuilt member is a factory that returns the new object. */
        NEW,
        /** An instance field read; the rebuilt member takes the receiver. */
        GET,
        /** An instance field write; the rebuilt member takes the receiver and the value. */
        PUT,
        GETSTATIC
    }

    /** One old member and its stand-in. {@code exact} is false when the note states what the stand-in loses. */
    public record Row(Kind kind, String oldOwner, String oldName, String oldDesc, String builtinOwner,
            String builtinName, String builtinDesc, boolean exact, String hostFrom, String note) {

        String key() {
            return OldShapeRows.key(kind, oldOwner, oldName, oldDesc);
        }
    }

    private static volatile OldShapeRows bundled;

    private final List<Row> rows;
    private final Map<String, Row> byKey = new HashMap<>();
    private final Set<String> names = new HashSet<>();
    private final Map<String, OldShapeRows> byHost = new ConcurrentHashMap<>();

    OldShapeRows(List<Row> rows) {
        this.rows = List.copyOf(rows);
        for (Row row : rows) {
            byKey.put(row.key(), row);
            names.add(row.oldName());
        }
    }

    /** The table bundled with Retromod, read once. */
    public static OldShapeRows bundled() {
        OldShapeRows table = bundled;
        if (table != null) return table;
        try (InputStream in = OldShapeRows.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException(RESOURCE + " is missing from the Retromod jar");
            table = parse(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + RESOURCE, e);
        }
        bundled = table;
        return table;
    }

    /** Parses a table: comment lines, one header, then tab-separated rows. */
    static OldShapeRows parse(InputStream in) throws IOException {
        List<Row> rows = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        boolean headerSeen = false;
        int lineNumber = 0;
        for (String line; (line = reader.readLine()) != null; ) {
            lineNumber++;
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] cells = line.split("\t", -1);
            if (!headerSeen) {
                if (!Arrays.asList(cells).equals(COLUMNS)) {
                    throw new IOException(RESOURCE + " line " + lineNumber + ": expected the header " + String.join(",", COLUMNS));
                }
                headerSeen = true;
                continue;
            }
            if (cells.length != COLUMNS.size()) {
                throw new IOException(RESOURCE + " line " + lineNumber + ": expected " + COLUMNS.size() + " cells, found " + cells.length);
            }
            // A row with no readable first host would serve every host, so the table refuses it.
            if (!RELEASE.matcher(cells[8]).matches()) {
                throw new IOException(RESOURCE + " line " + lineNumber + ": host_from must be a release such as 26.4, found " + cells[8]);
            }
            rows.add(new Row(Kind.valueOf(cells[0].toUpperCase(Locale.ROOT)), cells[1], cells[2], cells[3],
                    BUILTIN_PACKAGE + cells[4], cells[5], cells[6], "exact".equals(cells[7]), cells[8], cells[9]));
        }
        return new OldShapeRows(rows);
    }

    public List<Row> rows() {
        return rows;
    }

    /** The rows that serve {@code host}: each row starts at its {@code host_from}, the first host whose game lacks the old member. */
    public OldShapeRows forHost(String host) {
        return byHost.computeIfAbsent(host, version -> new OldShapeRows(rows.stream()
                .filter(row -> RetromodVersion.compareMcVersions(version, row.hostFrom()) >= 0)
                .toList()));
    }

    /** The row for this old member, or null. */
    public Row find(Kind kind, String owner, String name, String desc) {
        return byKey.get(key(kind, owner, name, desc));
    }

    /** Whether any row has this old member name, a quick test before a class is read in full. */
    boolean mentions(String name) {
        return names.contains(name);
    }

    private static String key(Kind kind, String owner, String name, String desc) {
        return kind + " " + owner + "." + name + desc;
    }
}
