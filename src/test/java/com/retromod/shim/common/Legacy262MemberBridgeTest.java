/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.shim.fabric.Fabric_26_1_to_26_2;
import com.retromod.shim.forge.Forge_26_1_to_26_2;
import com.retromod.shim.neoforge.NeoForge_26_1_to_26_2;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.retromod.shim.common.BridgeHarness.*;
import static org.junit.jupiter.api.Assertions.*;

/** A tooltip mod's {@code I18n.exists(key)} and a settings screen's icon button builder on 26.2, for every loader. */
class Legacy262MemberBridgeTest {

    private static final String MOD = "mod/Tooltips";
    private static final String EXISTS = Legacy262MemberBridge.I18N + ".exists(Ljava/lang/String;)Z";
    private static final String BRIDGED = Legacy262MemberBridge.HELPER + ".exists(Ljava/lang/String;)Z";

    @TempDir
    static Path dir;

    private static final String SETTINGS = "mod/VideoSettingsButton";
    private static final String NEW_BUILDER = Legacy262MemberBridge.SPRITE_BUILDER + ".<init>"
            + Legacy262MemberBridge.SPRITE_BUILDER_ARGS + "V";
    private static final String FACTORY = Legacy262MemberBridge.SPRITE_BUTTON + ".builder"
            + Legacy262MemberBridge.SPRITE_BUILDER_ARGS + "L" + Legacy262MemberBridge.SPRITE_BUILDER + ";";

    private static Map<String, byte[]> mod;
    /** 26.2's shape: I18n without exists, and a language that knows only block names. */
    private static Map<String, byte[]> host262;
    /** Item Interactions' video settings mixin, built for 26.1.2, where the icon button builder's constructor is public. */
    private static Map<String, byte[]> settingsMod;
    /** 26.2's icon button, whose builder only its static factory makes. */
    private static Map<String, byte[]> buttonHost262;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeAll
    static void compileShapes() throws Exception {
        mod = only(compile(dir.resolve("old"), Map.of(
                "net/minecraft/client/resources/language/I18n.java", """
                        package net.minecraft.client.resources.language;
                        public class I18n { public static boolean exists(String key) { return false; } }""",
                "mod/Tooltips.java", """
                        package mod;
                        import net.minecraft.client.resources.language.I18n;
                        public class Tooltips {
                            public static String label(String key) { return I18n.exists(key) ? key : "missing"; }
                        }""")), "mod/");
        host262 = compile(dir.resolve("host"), Map.of(
                "net/minecraft/client/resources/language/I18n.java", """
                        package net.minecraft.client.resources.language;
                        public class I18n { public static String get(String key, Object... args) { return key; } }""",
                "net/minecraft/locale/Language.java", """
                        package net.minecraft.locale;
                        public abstract class Language {
                            private static final Language INSTANCE = new Language() {
                                public boolean has(String key) { return key.startsWith("block."); }
                            };
                            public static Language getInstance() { return INSTANCE; }
                            public abstract boolean has(String key);
                        }"""));
    }

    @BeforeAll
    static void compileButtonShapes() throws Exception {
        String component = "package net.minecraft.network.chat; public interface Component {}";
        String button = "package net.minecraft.client.gui.components; public class Button {"
                + " public interface OnPress { void onPress(Button button); } }";
        settingsMod = only(compile(dir.resolve("button-old"), Map.of(
                "net/minecraft/network/chat/Component.java", component,
                "net/minecraft/client/gui/components/Button.java", button,
                "net/minecraft/client/gui/components/SpriteIconButton.java", """
                        package net.minecraft.client.gui.components;
                        import net.minecraft.network.chat.Component;
                        public class SpriteIconButton {
                            public static class Builder {
                                private final boolean iconOnly;
                                public Builder(Component message, Button.OnPress onPress, boolean iconOnly) { this.iconOnly = iconOnly; }
                                public boolean iconOnly() { return iconOnly; }
                            }
                        }""",
                "mod/VideoSettingsButton.java", """
                        package mod;
                        import net.minecraft.client.gui.components.SpriteIconButton;
                        public class VideoSettingsButton {
                            public static boolean add() { return new SpriteIconButton.Builder(null, button -> {}, true).iconOnly(); }
                        }""")), "mod/");
        buttonHost262 = compile(dir.resolve("button-host"), Map.of(
                "net/minecraft/network/chat/Component.java", component,
                "net/minecraft/client/gui/components/Button.java", button,
                "net/minecraft/client/gui/components/SpriteIconButton.java", """
                        package net.minecraft.client.gui.components;
                        import net.minecraft.network.chat.Component;
                        public class SpriteIconButton {
                            public static Builder builder(Component message, Button.OnPress onPress, boolean iconOnly) {
                                return new Builder(message, onPress, iconOnly);
                            }
                            public static class Builder {
                                private final boolean iconOnly;
                                private Builder(Component message, Button.OnPress onPress, boolean iconOnly) { this.iconOnly = iconOnly; }
                                public boolean iconOnly() { return iconOnly; }
                            }
                        }"""));
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("on 26.2 the call fails as written and answers from the language once bridged")
    void bridgedCallAnswersFromTheLanguage() throws Throwable {
        Run old = new Run(host262, mod);
        assertInstanceOf(NoSuchMethodError.class, assertThrows(Throwable.class,
                () -> old.call(MOD, "label", "block.stone")), "26.2 has no I18n.exists");

        Run bridged = new Run(host262, transform("26.2", Legacy262MemberBridge::register, mod));
        assertEquals("block.stone", bridged.call(MOD, "label", "block.stone"), "a key the language has");
        assertEquals("missing", bridged.call(MOD, "label", "item.unknown"), "a key it lacks, as I18n answered");
    }

    @Test
    @DisplayName("each loader's 26.1 to 26.2 shim bridges the call")
    void everyLoaderBridgesIt() {
        for (VersionShim shim : List.of(new NeoForge_26_1_to_26_2(), new Forge_26_1_to_26_2(),
                new Fabric_26_1_to_26_2())) {
            Map<String, byte[]> out = transform("26.3", shim::registerRedirects, mod);
            assertTrue(calls(out.get(MOD), "label").contains(BRIDGED), shim.getShimName());
        }
    }

    @Test
    @DisplayName("#451: the icon button builder fails as written on 26.2 and is built by its factory once bridged")
    void iconButtonBuilderComesFromItsFactory() throws Throwable {
        Run old = new Run(buttonHost262, settingsMod);
        assertInstanceOf(IllegalAccessError.class, assertThrows(Throwable.class, () -> old.call(SETTINGS, "add")),
                "26.2 made the builder's constructor private");

        Map<String, byte[]> bridged = transform("26.2", Legacy262MemberBridge::registerSpriteBuilder, settingsMod);
        assertTrue(calls(bridged.get(SETTINGS), "add").contains(FACTORY), "the factory builds it");
        assertEquals(true, new Run(buttonHost262, bridged).call(SETTINGS, "add"), "with the arguments it was given");
    }

    @Test
    @DisplayName("the icon button builder is bridged by each loader's shim, and only where the constructor is private")
    void iconButtonBuilderGatedOnTheHost() {
        for (VersionShim shim : List.of(new NeoForge_26_1_to_26_2(), new Forge_26_1_to_26_2(),
                new Fabric_26_1_to_26_2())) {
            Map<String, byte[]> out = transform("26.3", shim::registerRedirects, settingsMod);
            assertTrue(calls(out.get(SETTINGS), "add").contains(FACTORY), shim.getShimName());
        }
        assertTrue(calls(transform("26.1", Legacy262MemberBridge::register, settingsMod).get(SETTINGS), "add")
                .contains(NEW_BUILDER), "26.1.2 has the public constructor");
        ClassNode builder = new ClassNode();
        builder.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "<init>",
                Legacy262MemberBridge.SPRITE_BUILDER_ARGS + "V", null, null));
        assertFalse(Legacy262MemberBridge.privateSpriteBuilder(builder), "a public constructor stays");
        builder.methods.get(0).access = Opcodes.ACC_PRIVATE;
        assertTrue(Legacy262MemberBridge.privateSpriteBuilder(builder), "a private one is bridged");
    }

    @Test
    @DisplayName("a 26.1 host, which still has I18n.exists, keeps the call")
    void gatedOnTheHost() {
        assertTrue(calls(transform("26.1", Legacy262MemberBridge::register, mod).get(MOD), "label").contains(EXISTS));
        ClassNode i18n = new ClassNode();
        i18n.methods.add(new MethodNode(0x9, "exists", Legacy262MemberBridge.EXISTS_DESC, null, null));
        assertFalse(Legacy262MemberBridge.lostI18nExists(i18n), "26.1.2 declares exists(String)");
        assertTrue(Legacy262MemberBridge.lostI18nExists(new ClassNode()), "26.2 does not");
    }
}
