/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Keeps in memory the archive entries that a disk ignoring letter case would write over an earlier entry. */
public final class CaseSafeExtraction {

    /** The most one archive may keep in memory this way (128 MiB). A real mod keeps a few classes. */
    public static final long MAX_HELD_BYTES = ZipSecurity.DEFAULT_MAX_ENTRY_SIZE;

    private final String archiveName;
    private final long maxHeldBytes;
    // Every file and folder path claimed for the disk, folded, mapped to the spelling that claimed it.
    private final Map<String, String> claimed = new HashMap<>();
    private final Map<String, byte[]> held = new LinkedHashMap<>();
    private long heldBytes;

    public CaseSafeExtraction(String archiveName) {
        this(archiveName, MAX_HELD_BYTES);
    }

    CaseSafeExtraction(String archiveName, long maxHeldBytes) {
        this.archiveName = archiveName;
        this.maxHeldBytes = maxHeldBytes;
    }

    /** Claims an entry and its folders for the disk; false when one differs only in case from an earlier path. */
    public boolean claim(String canonicalName) {
        // Folders count too: a/b/y.class after a/B/x.class lands in a/B on such a disk.
        String[] segments = canonicalName.split("/");
        String[] exactPaths = new String[segments.length];
        String[] foldedPaths = new String[segments.length];
        StringBuilder exact = new StringBuilder();
        StringBuilder folded = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                exact.append('/');
                folded.append('/');
            }
            exact.append(segments[i]);
            folded.append(fold(segments[i]));
            exactPaths[i] = exact.toString();
            foldedPaths[i] = folded.toString();
            String earlier = claimed.get(foldedPaths[i]);
            if (earlier != null && !earlier.equals(exactPaths[i])) return false;
        }
        for (int i = 0; i < segments.length; i++) claimed.putIfAbsent(foldedPaths[i], exactPaths[i]);
        return true;
    }

    /** Reads an entry the disk cannot hold, under the limit its file would have, and returns its size. */
    public long hold(String canonicalName, InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[65536];
        long size = 0;
        for (int n; (n = in.read(buffer)) != -1; ) {
            size += n;
            // Both limits stop the read itself, so one large entry cannot pass the shared limit first.
            if (size > maxBytes) {
                throw new IOException("ZIP entry too large: " + canonicalName + " (exceeded " + maxBytes
                        + " bytes while reading, possible zip bomb)");
            }
            if (heldBytes + size > maxHeldBytes) {
                throw new IOException(archiveName + " has more than " + ArchiveCheck.humanBytes(maxHeldBytes)
                        + " of files whose names differ from other files only in letter case. Retromod keeps"
                        + " those in memory while it translates the jar, so it stopped. A real mod has only a"
                        + " few; download the jar again from where you got it.");
            }
            bytes.write(buffer, 0, n);
        }
        heldBytes += size;
        held.put(canonicalName, bytes.toByteArray());
        return size;
    }

    /** The entries kept in memory, by canonical name in archive order. Steps may replace their bytes. */
    public Map<String, byte[]> held() {
        return held;
    }

    /** The internal name of a held class outside {@code META-INF}, which the class passes transform, or null. */
    public static String className(String entryName) {
        if (!entryName.endsWith(".class") || entryName.contains("META-INF")) return null;
        return entryName.substring(0, entryName.length() - ".class".length());
    }

    /** A path segment as a disk that ignores case compares it: composed Unicode, then lower case. */
    static String fold(String segment) {
        return Normalizer.normalize(segment, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }
}
