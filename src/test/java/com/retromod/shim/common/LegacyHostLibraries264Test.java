/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A 26.3 mod that reads system details or the platform through oshi 6 reads them through 26.4's oshi 7. */
class LegacyHostLibraries264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("ResourcefulLib's new SystemInfo().getHardware() and getOperatingSystem() run on the factory's provider")
    void systemInfoReadsTheProvider(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), oshi(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oshi(false));
        // The game loads oshi, so the mod's jar shows only its own classes to the transform, as a real jar does.
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyHostLibraries264::register, BridgeHarness.only(old, "mod/"));
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        assertEquals("ffm hardware on ffm os", run.call("mod/SysInfo", "describe"));
    }

    @Test
    @DisplayName("The 26.3 to 26.4 step every loader's 26.4 shim registers carries the oshi move")
    void coreMovesCarryTheOshiMove(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), oshi(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oshi(false));
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", Mc26_3To26_4CoreMoves::register, BridgeHarness.only(old, "mod/"));
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        assertEquals("ffm hardware on ffm os", run.call("mod/SysInfo", "describe"));
    }

    @Test
    @DisplayName("c2me's switch on SystemInfo.getCurrentPlatform() reads oshi 7's PlatformEnum")
    void currentPlatformReadsTheMovedEnum(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), oshi(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oshi(false));
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", Mc26_3To26_4CoreMoves::register, BridgeHarness.only(old, "mod/"));
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        // oshi 7 lists DRAGONFLYBSD before UNKNOWN and the stand-in reorders the rest, so a stale ordinal would show.
        assertEquals("linux:Linux", run.call("mod/Platform", "describe"));
        assertEquals(List.of("oshi/util/PlatformEnum.getCurrentPlatform()Loshi/util/PlatformEnum;"),
                BridgeHarness.calls(mod.get("mod/Platform"), "describe").stream().filter(c -> c.startsWith("oshi/")
                        && c.contains("getCurrentPlatform")).distinct().toList(), "the static call moves to the enum");
    }

    @Test
    @DisplayName("The 26.2 to 26.3 step leaves oshi 6's PlatformEnum alone")
    void olderStepKeepsThePlatformEnum(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oshi(false));
        Map<String, byte[]> mod = BridgeHarness.transform("26.3", Mc26_2To26_3CoreMoves::register, BridgeHarness.only(old, "mod/"));
        BridgeHarness.Run run = new BridgeHarness.Run(BridgeHarness.only(old, "oshi/"), mod);
        assertEquals("linux:Linux", run.call("mod/Platform", "describe"));
    }

    // oshi 6 as 26.3 shipped it, or oshi 7 as 26.4 does, where a factory picks a provider.
    private static Map<String, String> oshi(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        put(sources, "oshi/hardware/HardwareAbstractionLayer", "public interface HardwareAbstractionLayer { String name(); }");
        put(sources, "oshi/software/os/OperatingSystem", "public interface OperatingSystem { String name(); }");
        if (is264) {
            put(sources, "oshi/util/PlatformEnum", """
                    public enum PlatformEnum {
                        WINDOWS("Windows"), MACOS("macOS"), DRAGONFLYBSD("DragonFly BSD"), LINUX("Linux"), UNKNOWN("Unknown");
                        private final String name;
                        PlatformEnum(String name) { this.name = name; }
                        public String getName() { return name; }
                        public static PlatformEnum getCurrentPlatform() { return LINUX; }
                    }
                    """);
            put(sources, "oshi/spi/SystemInfoProvider", """
                    public interface SystemInfoProvider {
                        oshi.software.os.OperatingSystem getOperatingSystem();
                        oshi.hardware.HardwareAbstractionLayer getHardware();
                    }
                    """);
            put(sources, "oshi/spi/SystemInfoFactory", """
                    public final class SystemInfoFactory {
                        public static SystemInfoProvider create() {
                            return new SystemInfoProvider() {
                                public oshi.software.os.OperatingSystem getOperatingSystem() { return () -> "ffm os"; }
                                public oshi.hardware.HardwareAbstractionLayer getHardware() { return () -> "ffm hardware"; }
                            };
                        }
                    }
                    """);
        } else {
            put(sources, "oshi/PlatformEnum", """
                    public enum PlatformEnum {
                        MACOS("macOS"), LINUX("Linux"), WINDOWS("Windows"), UNKNOWN("Unknown");
                        private final String name;
                        PlatformEnum(String name) { this.name = name; }
                        public String getName() { return name; }
                    }
                    """);
            put(sources, "oshi/SystemInfo", """
                    public class SystemInfo {
                        public static oshi.PlatformEnum getCurrentPlatform() { return oshi.PlatformEnum.LINUX; }
                        public oshi.software.os.OperatingSystem getOperatingSystem() { return () -> "os"; }
                        public oshi.hardware.HardwareAbstractionLayer getHardware() { return () -> "hardware"; }
                    }
                    """);
            // The mod switches on the current platform, as c2me's thread priority presets do.
            put(sources, "mod/Platform", """
                    public class Platform {
                        public static String describe() {
                            String family = switch (oshi.SystemInfo.getCurrentPlatform()) {
                                case LINUX -> "linux";
                                case WINDOWS -> "windows";
                                case MACOS -> "macos";
                                default -> "other";
                            };
                            return family + ":" + oshi.SystemInfo.getCurrentPlatform().getName();
                        }
                    }
                    """);
            // The shape ResourcefulLib's OperatingSystem has: a SystemInfo kept in a field and read twice.
            put(sources, "mod/SysInfo", """
                    public class SysInfo {
                        private final oshi.SystemInfo info = new oshi.SystemInfo();
                        public static String describe() {
                            SysInfo sys = new SysInfo();
                            return sys.info.getHardware().name() + " on " + sys.info.getOperatingSystem().name();
                        }
                    }
                    """);
        }
        return sources;
    }

    private static void put(Map<String, String> sources, String name, String body) {
        String pkg = name.substring(0, name.lastIndexOf('/')).replace('/', '.');
        sources.put(name + ".java", "package " + pkg + ";\n" + body);
    }
}
