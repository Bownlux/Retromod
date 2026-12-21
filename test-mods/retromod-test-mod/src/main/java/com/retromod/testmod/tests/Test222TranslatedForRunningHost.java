/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModDependency;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Manifest;

/** The translated test mod names the running Minecraft release, such as 26.4.1 rather than its 26.4 line. */
public final class Test222TranslatedForRunningHost implements Test {

    private static final String MOD_ID = "retromod_test_mod";

    @Override
    public String description() {
        return "the translated jar's manifest stamp and minecraft dependency name the running Minecraft release";
    }

    @Override
    public TestResult run() {
        String host = FabricLoader.getInstance().getModContainer("minecraft")
                .map(container -> container.getMetadata().getVersion().getFriendlyString()).orElse(null);
        ModContainer self = FabricLoader.getInstance().getModContainer(MOD_ID).orElse(null);
        if (host == null || self == null) return TestResult.fail("no container for minecraft or " + MOD_ID);
        // Retromod stamps the release it translated for, which must be the host's own, not its line. A jar with no
        // stamp was copied unchanged, which is right only on the release it was built for; the dependency shows that.
        String stamped = stampedTarget(self);
        if (stamped != null && !host.equals(stamped)) {
            return TestResult.fail("translated for " + stamped + " on Minecraft " + host);
        }
        // The rewritten dependency pins the same release.
        for (ModDependency dependency : self.getMetadata().getDependencies()) {
            if (dependency.getKind() != ModDependency.Kind.DEPENDS || !dependency.getModId().equals("minecraft")) continue;
            String required = String.valueOf(dependency.getVersionRequirements());
            return required.contains(host) ? TestResult.success()
                    : TestResult.fail("the minecraft dependency is " + required + " on Minecraft " + host);
        }
        return TestResult.fail("the translated jar has no minecraft dependency");
    }

    // The Retromod-Target-Version stamp in the manifest of the jar this mod loaded from, or null.
    private static String stampedTarget(ModContainer self) {
        for (Path root : self.getRootPaths()) {
            Path manifest = root.resolve("META-INF/MANIFEST.MF");
            if (!Files.isRegularFile(manifest)) continue;
            try (InputStream in = Files.newInputStream(manifest)) {
                return new Manifest(in).getMainAttributes().getValue("Retromod-Target-Version");
            } catch (Exception unreadable) {
                return "unreadable (" + unreadable + ")";
            }
        }
        return null;
    }
}
