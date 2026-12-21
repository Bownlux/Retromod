/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Old game rules, and Fabric API's old rule classes, register on the real 26.3 host. */
class LegacyGameRuleHostShapeTest {

    // 26.4's rule constructor takes its own argument type, which the 26.4 shim's gate (LegacyCommandCalls264) accepts.
    @ParameterizedTest(name = "in {0}")
    @ValueSource(strings = {"26.3"})
    @DisplayName("The local host jars have everything old rule registration builds on")
    void registrationFitsTheHost(String host) throws IOException {
        Path folder = hostFolder(host);
        assumeTrue(folder != null, "no local " + host + " host jars; they are local test material");
        List<ZipFile> jars = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path jar : files.filter(path -> path.toString().endsWith(".jar")).toList()) jars.add(new ZipFile(jar.toFile()));
        }
        try {
            LegacyGameRuleValueBridge.Shape shape = LegacyGameRuleValueBridge.shape(name -> read(jars, name), true);
            assertTrue(shape.views(), "the value views fit " + host);
            assertTrue(shape.registration(), "old rules register as real rules on " + host);
            assertTrue(shape.fabricApi(), "Fabric API's old GameRuleRegistry and GameRuleFactory are rebuilt on " + host);
        } finally {
            for (ZipFile jar : jars) jar.close();
        }
    }

    private static ClassNode read(List<ZipFile> jars, String name) {
        for (ZipFile jar : jars) {
            var entry = jar.getEntry(name + ".class");
            if (entry == null) continue;
            try (InputStream in = jar.getInputStream(entry)) {
                ClassNode node = new ClassNode();
                new ClassReader(in).accept(node, ClassReader.SKIP_CODE);
                return node;
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        return null;
    }

    /** The folder of local host jars for {@code host}, beside the work tree, or null. */
    private static Path hostFolder(String host) {
        String name = "h" + host.replace(".", "") + "fab";
        for (String base : List.of("../../issuetest/v264", "../issuetest/v264")) {
            Path folder = Path.of(base, name);
            if (Files.isDirectory(folder)) return folder;
        }
        return null;
    }
}
