/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.coverage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each host reads its own mark column, so a member that worked on 26.3 and is gone on 26.4 reads as missing there. */
class LoaderApiCoverageMarksTest {

    private static final String OWNER = "net/fabricmc/fabric/api/fixture/v1/Gone";

    @TempDir
    Path dir;

    @Test
    @DisplayName("A 26.4 mark decides the 26.4 status, and 26.3 keeps its own")
    void eachHostReadsItsOwnMark() throws Exception {
        LoaderApiCoverage.StatusRow row = only(table(List.of("26.1", "26.2", "26.3", "26.4"),
                List.of("working", "working", "working", "missing")));
        assertEquals("shim", LoaderApiCoverage.todayStatus(row, "26.3"));
        assertEquals("shim", LoaderApiCoverage.todayStatus(row, "26.3.2"));
        assertEquals("missing", LoaderApiCoverage.todayStatus(row, "26.4"));
        assertEquals("missing", LoaderApiCoverage.todayStatus(row, "26.5"), "a newer host reads the newest column");
    }

    @Test
    @DisplayName("A table without a 26.4 column reads 26.3's mark for 26.4")
    void olderTableFallsBackToTheNewestColumn() throws Exception {
        LoaderApiCoverage.StatusRow row = only(table(List.of("26.1", "26.2", "26.3"),
                List.of("missing", "missing", "working")));
        assertEquals("missing", LoaderApiCoverage.todayStatus(row, "26.1"));
        assertEquals("shim", LoaderApiCoverage.todayStatus(row, "26.4"));
    }

    @Test
    @DisplayName("An impossible 26.4 mark reports its reason code on 26.4 only")
    void impossibleOnTheNewestHostOnly() throws Exception {
        LoaderApiCoverage.StatusRow row = only(table(List.of("26.3", "26.4"), List.of("working", "impossible")));
        assertEquals("shim", LoaderApiCoverage.todayStatus(row, "26.3"));
        assertEquals("impossible:blocked-mc", LoaderApiCoverage.todayStatus(row, "26.4"));
    }

    @Test
    @DisplayName("The bundled status table marks every row for 26.4, and the members 26.4 removed read as gone")
    void bundledTableHasTheNewestColumn() throws Exception {
        List<LoaderApiCoverage.StatusRow> rows = LoaderApiCoverage.readStatus(
                Path.of("docs-dev/loader-api/fabric-26x-status.tsv"));
        for (LoaderApiCoverage.StatusRow row : rows) {
            assertTrue(!row.marks().getOrDefault("26.4", "").isEmpty(), "no 26.4 mark: " + row.key());
        }
        // PointOfInterestHelper worked through a shim that sends it to PoiHelper, which 26.4 removed.
        LoaderApiCoverage.StatusRow poi = rows.stream().filter(row -> "C".equals(row.kind())
                && row.owner().endsWith("/poi/PointOfInterestHelper")).findFirst().orElseThrow();
        assertEquals("shim", LoaderApiCoverage.todayStatus(poi, "26.3"));
        assertEquals("missing", LoaderApiCoverage.todayStatus(poi, "26.4"));
    }

    private Path table(List<String> lines, List<String> marks) throws Exception {
        StringBuilder header = new StringBuilder("module\towner\tkind\tname\told_descriptor\tcall_site_owners\told_mods\tcall_site_mods");
        StringBuilder row = new StringBuilder("fabric-fixture-v1\t" + OWNER + "\tM\tgone\t()V\t-\t1\t0");
        for (int i = 0; i < lines.size(); i++) {
            header.append("\tmark_").append(lines.get(i));
            row.append('\t').append(marks.get(i));
        }
        header.append("\treason\tbatch\tevidence");
        row.append("\tblocked-mc: gone on the newest host\t-\t-");
        Path status = dir.resolve("status.tsv");
        Files.writeString(status, header + "\n" + row + "\n");
        return status;
    }

    private static LoaderApiCoverage.StatusRow only(Path status) throws Exception {
        List<LoaderApiCoverage.StatusRow> rows = LoaderApiCoverage.readStatus(status);
        assertEquals(1, rows.size());
        return rows.get(0);
    }
}
