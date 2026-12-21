/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

/** A stored zip written by hand, since ZipOutputStream refuses a repeated name. */
final class RepeatedEntryZip {

    private final ByteArrayOutputStream locals = new ByteArrayOutputStream();
    private final List<byte[]> records = new ArrayList<>();

    /** Writes a local entry and its central record; returns the record's index. */
    int local(String name, byte[] data) {
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        CRC32 crc = new CRC32();
        crc.update(data);
        int offset = locals.size();
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        int32(header, 0x04034b50);
        int16(header, 10);
        int16(header, 0);
        int16(header, 0);
        int32(header, 0);
        int32(header, (int) crc.getValue());
        int32(header, data.length);
        int32(header, data.length);
        int16(header, nameBytes.length);
        int16(header, 0);
        header.writeBytes(nameBytes);
        header.writeBytes(data);
        locals.writeBytes(header.toByteArray());

        ByteArrayOutputStream record = new ByteArrayOutputStream();
        int32(record, 0x02014b50);
        int16(record, 20);
        int16(record, 10);
        int16(record, 0);
        int16(record, 0);
        int32(record, 0);
        int32(record, (int) crc.getValue());
        int32(record, data.length);
        int32(record, data.length);
        int16(record, nameBytes.length);
        int16(record, 0);
        int16(record, 0);
        int16(record, 0);
        int16(record, 0);
        int32(record, 0);
        int32(record, offset);
        record.writeBytes(nameBytes);
        records.add(record.toByteArray());
        return records.size() - 1;
    }

    /** Lists an existing entry again in the central directory, pointing at the same data. */
    void repeatRecord(int index) {
        records.add(records.get(index));
    }

    byte[] bytes() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(locals.toByteArray());
        int directoryStart = out.size();
        records.forEach(out::writeBytes);
        int directorySize = out.size() - directoryStart;
        int32(out, 0x06054b50);
        int16(out, 0);
        int16(out, 0);
        int16(out, records.size());
        int16(out, records.size());
        int32(out, directorySize);
        int32(out, directoryStart);
        int16(out, 0);
        return out.toByteArray();
    }

    private static void int16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    private static void int32(ByteArrayOutputStream out, int value) {
        int16(out, value & 0xFFFF);
        int16(out, (value >>> 16) & 0xFFFF);
    }
}
