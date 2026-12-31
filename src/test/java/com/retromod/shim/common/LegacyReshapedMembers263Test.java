/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.retromod.shim.common.BridgeHarness.*;
import static org.junit.jupiter.api.Assertions.*;

/** Kirin's word wrap and component copy, Collective's sign edits, Continuity's item quads and materials and YUNG's entity types on 26.3 and newer. */
class LegacyReshapedMembers263Test {

    private static final Path COMPILED = Path.of("target", "legacyapi-classes");

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    // ---- Word wrap ------------------------------------------------------------------------------

    private static final String WRAP_HOST_OLD = """
            package net.minecraft.client.gui;
            public class GuiGraphicsExtractor {
                public void textWithWordWrap(Font font, net.minecraft.network.chat.FormattedText text, int x, int y, int width,
                        int color, boolean shadow) {}
            }""";
    private static final String WRAP_HOST_NEW = """
            package net.minecraft.client.gui;
            public class GuiGraphicsExtractor {
                public static int drawn;
                public int textWithWordWrap(Font font, net.minecraft.network.chat.FormattedText text, int x, int y, int width,
                        int color, boolean shadow) { drawn++; return 18; }
            }""";
    private static final Map<String, String> TEXT = Map.of(
            "net/minecraft/client/gui/Font.java", "package net.minecraft.client.gui; public class Font {}",
            "net/minecraft/network/chat/FormattedText.java", "package net.minecraft.network.chat; public interface FormattedText {}");

    @Test
    @DisplayName("a word-wrapped text call drops the height 26.3 now answers, and draws on the new host")
    void wordWrapDropsTheHeight(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), with(TEXT,
                "net/minecraft/client/gui/GuiGraphicsExtractor.java", WRAP_HOST_OLD,
                "mod/Text.java", """
                        package mod;
                        import net.minecraft.client.gui.*;
                        public class Text {
                            public static void draw(GuiGraphicsExtractor g, Font font) { g.textWithWordWrap(font, null, 0, 0, 100, -1, false); }
                        }""")), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), with(TEXT,
                "net/minecraft/client/gui/GuiGraphicsExtractor.java", WRAP_HOST_NEW));

        Map<String, byte[]> moved = transform("26.4.1", t -> LegacyReshapedMembers263.register(t, nodes(host)), mod);
        List<String> calls = calls(moved.get("mod/Text"), "draw");
        assertTrue(calls.contains(LegacyReshapedMembers263.EXTRACTOR + ".textWithWordWrap"
                + LegacyReshapedMembers263.WRAP_ARGS + "Z)I"), calls.toString());
        assertEquals(Opcodes.POP, nextAfter(moved.get("mod/Text"), "draw", "textWithWordWrap"), "the height is dropped");

        Run run = new Run(host, moved);
        Object extractor = run.loadClass("net.minecraft.client.gui.GuiGraphicsExtractor").getConstructor().newInstance();
        Object font = run.loadClass("net.minecraft.client.gui.Font").getConstructor().newInstance();
        run.call("mod/Text", "draw", extractor, font);
        assertEquals(1, run.loadClass("net.minecraft.client.gui.GuiGraphicsExtractor").getField("drawn").get(null));
    }

    @Test
    @DisplayName("a host that still returns nothing keeps the old call")
    void wordWrapOnAnOldHostIsLeftAlone(@TempDir Path dir) throws Exception {
        Map<String, byte[]> old = compile(dir.resolve("old"), with(TEXT,
                "net/minecraft/client/gui/GuiGraphicsExtractor.java", WRAP_HOST_OLD,
                "mod/Text.java", """
                        package mod;
                        import net.minecraft.client.gui.*;
                        public class Text {
                            public static void draw(GuiGraphicsExtractor g, Font font) { g.textWithWordWrap(font, null, 0, 0, 100, -1, false); }
                        }"""));
        Map<String, byte[]> moved = transform("26.2", t -> LegacyReshapedMembers263.register(t, nodes(old)), only(old, "mod/"));
        assertTrue(calls(moved.get("mod/Text"), "draw").contains(LegacyReshapedMembers263.EXTRACTOR + ".textWithWordWrap"
                + LegacyReshapedMembers263.WRAP_ARGS + "Z)V"));
    }

    // ---- Component patch entries ------------------------------------------------------------------

    private static final Map<String, String> COMPONENTS = Map.of(
            "net/minecraft/core/component/DataComponentType.java", """
                    package net.minecraft.core.component;
                    public interface DataComponentType<T> {}""",
            "net/minecraft/core/component/DataComponentGetter.java", """
                    package net.minecraft.core.component;
                    public interface DataComponentGetter { <T> T get(DataComponentType<? extends T> type); }""",
            "net/minecraft/core/component/DataComponentMap.java", """
                    package net.minecraft.core.component;
                    public interface DataComponentMap extends DataComponentGetter { java.util.Set<DataComponentType<?>> keySet(); }""");

    @Test
    @DisplayName("a patch's entries list each set component with its value and each removed one as empty")
    void patchEntriesComeFromTheSplit(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), with(COMPONENTS,
                "net/minecraft/core/component/DataComponentPatch.java", """
                        package net.minecraft.core.component;
                        public final class DataComponentPatch {
                            public java.util.Set<java.util.Map.Entry<DataComponentType<?>, java.util.Optional<?>>> entrySet() { return null; }
                        }""",
                "mod/Copy.java", """
                        package mod;
                        public class Copy {
                            public static Object entries(net.minecraft.core.component.DataComponentPatch patch) { return patch.entrySet(); }
                        }""")), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), with(COMPONENTS,
                "net/minecraft/core/component/DataComponentPatch.java", """
                        package net.minecraft.core.component;
                        import java.util.*;
                        public final class DataComponentPatch {
                            public static final DataComponentType<String> NAME = new DataComponentType<>() {};
                            public static final DataComponentType<Integer> DAMAGE = new DataComponentType<>() {};
                            public SplitResult split() {
                                Map<DataComponentType<?>, Object> added = new LinkedHashMap<>();
                                added.put(NAME, "Sword");
                                return new SplitResult(new DataComponentMap() {
                                    public Set<DataComponentType<?>> keySet() { return added.keySet(); }
                                    @SuppressWarnings("unchecked") public <T> T get(DataComponentType<? extends T> type) { return (T) added.get(type); }
                                }, Set.of(DAMAGE));
                            }
                            public record SplitResult(DataComponentMap added, Set<DataComponentType<?>> removed) {}
                        }"""));

        Map<String, byte[]> moved = transform("26.4.1", t -> LegacyReshapedMembers263.register(t, nodes(host)), mod);
        assertTrue(calls(moved.get("mod/Copy"), "entries").contains(LegacyReshapedMembers263.PATCHES
                + ".entrySet(L" + LegacyReshapedMembers263.PATCH + ";)Ljava/util/Set;"));

        Run run = new Run(host, withRebuilt(moved, LegacyReshapedMembers263.PATCHES));
        Class<?> patchType = run.loadClass("net.minecraft.core.component.DataComponentPatch");
        Object patch = patchType.getConstructor().newInstance();
        @SuppressWarnings("unchecked")
        Set<Map.Entry<Object, Optional<?>>> entries = (Set<Map.Entry<Object, Optional<?>>>) run.call("mod/Copy", "entries", patch);
        Map<Object, Optional<?>> byType = new HashMap<>();
        entries.forEach(entry -> byType.put(entry.getKey(), entry.getValue()));
        assertEquals(Optional.of("Sword"), byType.get(patchType.getField("NAME").get(null)), "a set component keeps its value");
        assertEquals(Optional.empty(), byType.get(patchType.getField("DAMAGE").get(null)), "a removed component reads as empty");
        assertEquals(2, byType.size());
    }

    // ---- Sign screen fields ---------------------------------------------------------------------

    private static final Map<String, String> SIGN_TEXT = Map.of(
            "net/minecraft/network/chat/Component.java", """
                    package net.minecraft.network.chat;
                    public record Component(String text) {}""",
            "net/minecraft/world/item/DyeColor.java", "package net.minecraft.world.item; public enum DyeColor { BLACK, RED }");

    private static final String SIGN_HOST_NEW = """
            package net.minecraft.world.level.block.entity;
            import java.util.*;
            import net.minecraft.network.chat.Component;
            import net.minecraft.world.item.DyeColor;
            public class SignText {
                public static final int LINES = 4;
                public static final SignText EMPTY = new SignText(List.of(new Component(""), new Component(""), new Component(""),
                        new Component("")), DyeColor.BLACK, false);
                final List<Component> lines; final DyeColor color; final boolean glowing;
                public SignText(List<Component> lines, DyeColor color, boolean glowing) { this.lines = lines; this.color = color; this.glowing = glowing; }
                public List<Component> getMessages(boolean filtered) { return lines; }
                public DyeColor getColor() { return color; }
                public boolean hasGlowingText() { return glowing; }
                public Mutable asMutable() { return new Mutable(this); }
                public static class Mutable {
                    public final Component[] lines; public DyeColor color; public boolean glowing;
                    Mutable(SignText text) { lines = text.lines.toArray(new Component[0]); color = text.color; glowing = text.glowing; }
                    public Mutable setLine(int line, Component message, Component filtered) { lines[line] = message; return this; }
                    public Mutable setColor(DyeColor color) { this.color = color; return this; }
                    public Mutable setTextGlowing(boolean glowing) { this.glowing = glowing; return this; }
                    public SignText asImmutable() { return new SignText(List.of(lines), color, glowing); }
                }
            }""";

    @Test
    @DisplayName("the old side flag and text fields read and write the text the 26.3 sign screen edits")
    void signScreenFieldsReachTheEditedText(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), with(SIGN_TEXT,
                "net/minecraft/world/level/block/entity/SignText.java", """
                        package net.minecraft.world.level.block.entity;
                        public class SignText {
                            public SignText setMessage(int line, net.minecraft.network.chat.Component message) { return this; }
                        }""",
                "net/minecraft/client/gui/screens/inventory/AbstractSignEditScreen.java", """
                        package net.minecraft.client.gui.screens.inventory;
                        public abstract class AbstractSignEditScreen {
                            public net.minecraft.world.level.block.entity.SignText text;
                            public boolean isFrontText;
                        }""",
                "mod/ScreenFunctions.java", """
                        package mod;
                        import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
                        import net.minecraft.world.level.block.entity.SignText;
                        public class ScreenFunctions {
                            public static boolean front(AbstractSignEditScreen screen) { return screen.isFrontText; }
                            public static SignText text(AbstractSignEditScreen screen) { return screen.text; }
                            public static void replace(AbstractSignEditScreen screen, SignText text) { screen.text = text; }
                        }""")), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), with(SIGN_TEXT,
                "net/minecraft/world/level/block/entity/SignText.java", SIGN_HOST_NEW,
                "net/minecraft/world/level/block/entity/SignTextSlot.java",
                "package net.minecraft.world.level.block.entity; public enum SignTextSlot { FRONT, BACK }",
                "net/minecraft/client/gui/screens/inventory/AbstractSignEditScreen.java", """
                        package net.minecraft.client.gui.screens.inventory;
                        import net.minecraft.world.level.block.entity.*;
                        public abstract class AbstractSignEditScreen {
                            private final SignText.Mutable text;
                            private final SignTextSlot slot;
                            protected AbstractSignEditScreen(SignText text, SignTextSlot slot) { this.text = text.asMutable(); this.slot = slot; }
                        }""",
                "net/minecraft/client/gui/screens/inventory/SignEditScreen.java", """
                        package net.minecraft.client.gui.screens.inventory;
                        import net.minecraft.world.level.block.entity.*;
                        public class SignEditScreen extends AbstractSignEditScreen {
                            public SignEditScreen(SignTextSlot slot) { super(SignText.EMPTY, slot); }
                        }"""));

        Map<String, byte[]> moved = transform("26.4.1", t -> LegacyReshapedMembers263.register(t, nodes(host)), mod);
        assertTrue(calls(moved.get("mod/ScreenFunctions"), "front").stream()
                .anyMatch(call -> call.startsWith(LegacyReshapedMembers263.SIGN_TEXT + ".isFrontText")));

        Run run = new Run(host, withRebuilt(moved, LegacyReshapedMembers263.SIGN_TEXT));
        Class<?> slotType = run.loadClass("net.minecraft.world.level.block.entity.SignTextSlot");
        Object back = run.loadClass("net.minecraft.client.gui.screens.inventory.SignEditScreen")
                .getConstructor(slotType).newInstance(slotType.getEnumConstants()[1]);
        assertEquals(false, run.call("mod/ScreenFunctions", "front", back), "a screen editing the back is not the front text");

        Class<?> component = run.loadClass("net.minecraft.network.chat.Component");
        Class<?> dye = run.loadClass("net.minecraft.world.item.DyeColor");
        Class<?> signText = run.loadClass("net.minecraft.world.level.block.entity.SignText");
        List<Object> lines = List.of(component.getConstructor(String.class).newInstance("Home"),
                component.getConstructor(String.class).newInstance(""), component.getConstructor(String.class).newInstance(""),
                component.getConstructor(String.class).newInstance(""));
        Object written = signText.getConstructor(List.class, dye, boolean.class).newInstance(lines, dye.getEnumConstants()[1], true);
        run.call("mod/ScreenFunctions", "replace", back, written);

        Object read = run.call("mod/ScreenFunctions", "text", back);
        assertEquals(lines, signText.getMethod("getMessages", boolean.class).invoke(read, false), "every line reaches the screen");
        assertEquals(dye.getEnumConstants()[1], signText.getMethod("getColor").invoke(read), "the color reaches the screen");
        assertEquals(true, signText.getMethod("hasGlowingText").invoke(read), "the glow reaches the screen");
    }

    // ---- Item layer quads -----------------------------------------------------------------------

    private static final String QUAD = "package net.minecraft.client.resources.model.geometry; public record BakedQuad(String name) {}";
    private static final Map<String, String> LAYER_MOD = Map.of(
            "net/minecraft/client/resources/model/geometry/BakedQuad.java", QUAD,
            "net/minecraft/client/renderer/item/ItemStackRenderState.java", """
                    package net.minecraft.client.renderer.item;
                    public class ItemStackRenderState {
                        public static class LayerRenderState {
                            public java.util.List<net.minecraft.client.resources.model.geometry.BakedQuad> prepareQuadList() { return null; }
                        }
                    }""",
            "mod/Emissive.java", """
                    package mod;
                    import net.minecraft.client.resources.model.geometry.BakedQuad;
                    import net.minecraft.client.renderer.item.ItemStackRenderState.LayerRenderState;
                    public class Emissive {
                        public static void add(LayerRenderState layer, BakedQuad glow) { layer.prepareQuadList().addAll(java.util.List.of(glow)); }
                        public static java.util.List<BakedQuad> quads(LayerRenderState layer) { return layer.prepareQuadList(); }
                    }""");
    private static final Map<String, String> LAYER_HOST = Map.of(
            "net/minecraft/client/resources/model/geometry/BakedQuad.java", QUAD,
            "net/minecraft/client/resources/model/geometry/ItemQuads.java", """
                    package net.minecraft.client.resources.model.geometry;
                    public record ItemQuads(java.util.List<BakedQuad> all) {
                        public static final ItemQuads EMPTY = new ItemQuads(java.util.List.of());
                        public static int splits;
                        public static ItemQuads split(java.util.List<BakedQuad> quads) { splits++; return new ItemQuads(java.util.List.copyOf(quads)); }
                    }""",
            "net/minecraft/client/renderer/item/ItemStackRenderState.java", """
                    package net.minecraft.client.renderer.item;
                    import net.minecraft.client.resources.model.geometry.*;
                    public class ItemStackRenderState {
                        public static class LayerRenderState {
                            private ItemQuads quads = ItemQuads.EMPTY;
                            public void setQuads(ItemQuads quads) { this.quads = quads; }
                            public ItemQuads quads() { return quads; }
                        }
                    }""");

    @Test
    @DisplayName("quads added to an item layer's old list are set on the layer, after the ones the model set")
    void layerQuadsWriteBack(@TempDir Path dir) throws Throwable {
        Layers layers = new Layers(dir);
        Object model = layers.quad("model");
        Object layer = layers.layerWith(model);
        Object glow = layers.quad("glow");

        layers.run.call("mod/Emissive", "add", layer, glow);

        assertEquals(List.of(model, glow), layers.quadsOf(layer), "the model's quad stays and the added one follows");
    }

    @Test
    @DisplayName("two old lists of one layer, and quads another mod sets meanwhile, all stay on the layer")
    void layerQuadListsShareTheLayer(@TempDir Path dir) throws Throwable {
        Layers layers = new Layers(dir);
        Object model = layers.quad("model");
        Object layer = layers.layerWith(model);
        @SuppressWarnings("unchecked")
        List<Object> first = (List<Object>) layers.run.call("mod/Emissive", "quads", layer);
        @SuppressWarnings("unchecked")
        List<Object> second = (List<Object>) layers.run.call("mod/Emissive", "quads", layer);
        Object a = layers.quad("a");
        Object b = layers.quad("b");

        first.add(a);
        second.add(b);
        assertEquals(List.of(model, a, b), layers.quadsOf(layer), "neither list loses the quad the other added");

        Object other = layers.quad("other");
        layers.set(layer, List.of(model, a, b, other));
        Object c = layers.quad("c");
        first.add(c);
        assertEquals(List.of(model, a, b, other, c), layers.quadsOf(layer), "a quad another mod set meanwhile stays");
        assertEquals(5, second.size(), "a list reads the layer, not the quads it saw when it was made");
    }

    @Test
    @DisplayName("an iteration walks the quads the layer held when it began, and a change through it or a batch insert sets the layer once")
    void layerQuadIterationReadsTheLayerOnce(@TempDir Path dir) throws Throwable {
        Layers layers = new Layers(dir);
        Object model = layers.quad("model");
        Object a = layers.quad("a");
        Object layer = layers.layerWith(model, a);
        @SuppressWarnings("unchecked")
        List<Object> quads = (List<Object>) layers.run.call("mod/Emissive", "quads", layer);

        Iterator<Object> walk = quads.iterator();
        List<Object> seen = new ArrayList<>(List.of(walk.next()));
        layers.set(layer, List.of(layers.quad("other")));
        walk.forEachRemaining(seen::add);
        assertEquals(List.of(model, a), seen, "a quad another mod sets meanwhile does not change an iteration under way");

        layers.set(layer, List.of(model, a));
        Iterator<Object> remover = quads.iterator();
        remover.next();
        remover.remove();
        assertEquals(List.of(a), layers.quadsOf(layer), "a quad removed through the iteration leaves the layer");

        Object b = layers.quad("b");
        Object c = layers.quad("c");
        int splits = layers.splits();
        quads.addAll(0, List.of(b, c));
        assertEquals(List.of(b, c, a), layers.quadsOf(layer), "quads inserted together keep their place and order");
        assertEquals(splits + 1, layers.splits(), "quads inserted together are split once, as a model's whole set is");
    }

    /** The item layer fixture: the mod translated for a 26.3 host, run with that host's layer and quads. */
    private static final class Layers {
        final Run run;
        final Class<?> quadType;
        final Class<?> quadsType;
        final Class<?> layerType;

        Layers(Path dir) throws Exception {
            Map<String, byte[]> mod = only(compile(dir.resolve("old"), LAYER_MOD), "mod/");
            Map<String, byte[]> host = compile(dir.resolve("new"), LAYER_HOST);
            Map<String, byte[]> moved = transform("26.4.1", t -> LegacyReshapedMembers263.register(t, nodes(host)), mod);
            run = new Run(host, withRebuilt(moved, LegacyReshapedMembers263.LAYER_QUADS));
            quadType = run.loadClass("net.minecraft.client.resources.model.geometry.BakedQuad");
            quadsType = run.loadClass("net.minecraft.client.resources.model.geometry.ItemQuads");
            layerType = run.loadClass("net.minecraft.client.renderer.item.ItemStackRenderState$LayerRenderState");
        }

        Object quad(String name) throws Exception {
            return quadType.getConstructor(String.class).newInstance(name);
        }

        Object layerWith(Object... quads) throws Exception {
            Object layer = layerType.getConstructor().newInstance();
            set(layer, List.of(quads));
            return layer;
        }

        void set(Object layer, List<Object> quads) throws Exception {
            layerType.getMethod("setQuads", quadsType).invoke(layer, quadsType.getMethod("split", List.class).invoke(null, quads));
        }

        Object quadsOf(Object layer) throws Exception {
            return quadsType.getMethod("all").invoke(layerType.getMethod("quads").invoke(layer));
        }

        int splits() throws Exception {
            return quadsType.getField("splits").getInt(null);
        }
    }

    // ---- Quad material constructor ----------------------------------------------------------------

    private static final Map<String, String> MATERIAL_TYPES = Map.ofEntries(
            Map.entry("net/minecraft/resources/Identifier.java", "package net.minecraft.resources; public record Identifier(String path) {}"),
            Map.entry("net/minecraft/core/Direction.java", "package net.minecraft.core; public enum Direction { DOWN, UP, NORTH, SOUTH, WEST, EAST }"),
            Map.entry("net/minecraft/client/renderer/chunk/ChunkSectionLayer.java",
                    "package net.minecraft.client.renderer.chunk; public enum ChunkSectionLayer { SOLID, CUTOUT, TRANSLUCENT }"),
            Map.entry("net/minecraft/client/renderer/rendertype/RenderType.java", """
                    package net.minecraft.client.renderer.rendertype;
                    public record RenderType(String name, boolean blending) { public boolean hasBlending() { return blending; } }"""),
            Map.entry("net/minecraft/client/renderer/texture/TextureAtlas.java", """
                    package net.minecraft.client.renderer.texture;
                    public class TextureAtlas { public static final net.minecraft.resources.Identifier LOCATION_BLOCKS = new net.minecraft.resources.Identifier("blocks"); }"""),
            Map.entry("net/minecraft/client/renderer/texture/TextureAtlasSprite.java", """
                    package net.minecraft.client.renderer.texture;
                    public class TextureAtlasSprite {
                        private final net.minecraft.resources.Identifier atlas;
                        public TextureAtlasSprite(net.minecraft.resources.Identifier atlas) { this.atlas = atlas; }
                        public net.minecraft.resources.Identifier atlasLocation() { return atlas; }
                    }"""));

    @Test
    @DisplayName("an old quad material gets the glint sheets of its atlas and blending, and an unshaded quad faces up")
    void quadMaterialsPickGlintSheetsAndShade(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), with(MATERIAL_TYPES,
                "net/minecraft/client/resources/model/geometry/BakedQuad.java", """
                        package net.minecraft.client.resources.model.geometry;
                        import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
                        import net.minecraft.client.renderer.rendertype.RenderType;
                        import net.minecraft.client.renderer.texture.TextureAtlasSprite;
                        public final class BakedQuad {
                            public record MaterialInfo(TextureAtlasSprite sprite, ChunkSectionLayer layer, RenderType itemRenderType, int tintIndex,
                                    boolean shade, int lightEmission) {}
                        }""",
                "mod/Materials.java", """
                        package mod;
                        import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
                        import net.minecraft.client.renderer.rendertype.RenderType;
                        import net.minecraft.client.renderer.texture.TextureAtlasSprite;
                        import net.minecraft.client.resources.model.geometry.BakedQuad;
                        public class Materials {
                            public static BakedQuad.MaterialInfo make(TextureAtlasSprite sprite, RenderType type, boolean shade) {
                                return new BakedQuad.MaterialInfo(sprite, ChunkSectionLayer.CUTOUT, type, 2, shade, 7);
                            }
                        }""")), "mod/");
        // Each glint sheet answers a render type named after it.
        StringBuilder sheets = new StringBuilder("package net.minecraft.client.renderer;"
                + " import net.minecraft.client.renderer.rendertype.RenderType; public class Sheets {");
        for (String name : List.of("cutoutBlockItemGlint", "cutoutBlockItemGlintSpecial", "cutoutItemGlint", "cutoutItemGlintSpecial",
                "translucentBlockItemGlint", "translucentBlockItemGlintSpecial", "translucentItemGlint", "translucentItemGlintSpecial")) {
            sheets.append(" public static RenderType ").append(name).append("Sheet() { return new RenderType(\"").append(name).append("\", false); }");
        }
        Map<String, byte[]> host = compile(dir.resolve("new"), with(MATERIAL_TYPES,
                "net/minecraft/client/renderer/Sheets.java", sheets.append(" }").toString(),
                "net/minecraft/client/resources/model/geometry/BakedQuad.java", """
                        package net.minecraft.client.resources.model.geometry;
                        import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
                        import net.minecraft.client.renderer.rendertype.RenderType;
                        import net.minecraft.client.renderer.texture.TextureAtlasSprite;
                        public final class BakedQuad {
                            public record MaterialInfo(TextureAtlasSprite sprite, ChunkSectionLayer layer, RenderType itemRenderType,
                                    RenderType itemGlintRenderType, RenderType itemGlintSpecialRenderType, int tintIndex,
                                    net.minecraft.core.Direction shadeDirectionOverride, int lightEmission) {}
                        }"""));

        Map<String, byte[]> moved = transform("26.4.1", t -> LegacyReshapedMembers263.register(t, nodes(host)), mod);
        assertTrue(calls(moved.get("mod/Materials"), "make").contains(LegacyReshapedMembers263.MATERIALS + ".materialInfo"
                + LegacyReshapedMembers263.OLD_MATERIAL.replace(")V", ")L" + LegacyReshapedMembers263.MATERIAL + ";")));

        Run run = new Run(host, withRebuilt(moved, LegacyReshapedMembers263.MATERIALS));
        Class<?> identifier = run.loadClass("net.minecraft.resources.Identifier");
        Class<?> spriteType = run.loadClass("net.minecraft.client.renderer.texture.TextureAtlasSprite");
        Class<?> renderType = run.loadClass("net.minecraft.client.renderer.rendertype.RenderType");
        Object blocks = spriteType.getConstructor(identifier).newInstance(
                run.loadClass("net.minecraft.client.renderer.texture.TextureAtlas").getField("LOCATION_BLOCKS").get(null));
        Object items = spriteType.getConstructor(identifier).newInstance(identifier.getConstructor(String.class).newInstance("items"));
        Object translucent = renderType.getConstructor(String.class, boolean.class).newInstance("translucent", true);
        Object cutout = renderType.getConstructor(String.class, boolean.class).newInstance("cutout", false);

        Object blockMaterial = run.call("mod/Materials", "make", blocks, translucent, false);
        assertEquals("translucentBlockItemGlint", sheetOf(blockMaterial, "itemGlintRenderType"));
        assertEquals("translucentBlockItemGlintSpecial", sheetOf(blockMaterial, "itemGlintSpecialRenderType"));
        assertEquals("UP", String.valueOf(component(blockMaterial, "shadeDirectionOverride")), "an unshaded quad is lit as an upward face");

        Object itemMaterial = run.call("mod/Materials", "make", items, cutout, true);
        assertEquals("cutoutItemGlint", sheetOf(itemMaterial, "itemGlintRenderType"));
        assertEquals("cutoutItemGlintSpecial", sheetOf(itemMaterial, "itemGlintSpecialRenderType"));
        assertNull(component(itemMaterial, "shadeDirectionOverride"), "a shaded quad keeps the host's shading");
        assertEquals(cutout, component(itemMaterial, "itemRenderType"));
        assertEquals(2, component(itemMaterial, "tintIndex"));
        assertEquals(7, component(itemMaterial, "lightEmission"));
    }

    private static Object component(Object record, String name) throws Exception {
        return record.getClass().getMethod(name).invoke(record);
    }

    private static String sheetOf(Object material, String name) throws Exception {
        Object type = component(material, name);
        return (String) type.getClass().getMethod("name").invoke(type);
    }

    // ---- Entity type constructor ------------------------------------------------------------------

    private static final Map<String, String> ENTITY_HOST = Map.ofEntries(
            Map.entry("net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}"),
            Map.entry("net/minecraft/world/entity/MobCategory.java", "package net.minecraft.world.entity; public enum MobCategory { MONSTER }"),
            Map.entry("net/minecraft/world/entity/EntityDimensions.java", "package net.minecraft.world.entity; public record EntityDimensions(float width) {}"),
            Map.entry("net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public class Level {}"),
            Map.entry("net/minecraft/world/flag/FeatureFlagSet.java", "package net.minecraft.world.flag; public class FeatureFlagSet {}"),
            Map.entry("net/minecraft/resources/ResourceKey.java", "package net.minecraft.resources; public class ResourceKey<T> {}"),
            Map.entry("net/minecraft/world/level/storage/loot/LootTable.java", "package net.minecraft.world.level.storage.loot; public class LootTable {}"),
            Map.entry("net/minecraft/world/level/block/Block.java", "package net.minecraft.world.level.block; public class Block {}"),
            Map.entry("net/minecraft/tags/TagKey.java", "package net.minecraft.tags; public record TagKey<T>(String id) {}"),
            Map.entry("net/minecraft/tags/BlockTags.java", """
                    package net.minecraft.tags;
                    public class BlockTags { public static final TagKey<net.minecraft.world.level.block.Block> DEFAULT_IMMUNE_TO = new TagKey<>("default"); }"""),
            Map.entry("net/minecraft/world/level/block/state/BlockState.java", """
                    package net.minecraft.world.level.block.state;
                    public record BlockState(net.minecraft.world.level.block.Block block, boolean burning) {
                        public net.minecraft.world.level.block.Block getBlock() { return block; }
                        public boolean is(net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> tag) { return false; }
                    }"""));

    private static final String ENTITY_TYPE_NEW = """
            package net.minecraft.world.entity;
            import java.util.Optional;
            public class EntityType<T extends Entity> {
                public interface EntityFactory<T extends Entity> { T create(EntityType<T> type, net.minecraft.world.level.Level level); }
                public final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> immuneTo;
                public final boolean trackDeltas;
                public EntityType(EntityFactory<T> factory, MobCategory category, boolean serialize, boolean summon, boolean fireImmune,
                        boolean canSpawnFarFromPlayer, net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> immuneTo,
                        EntityDimensions dimensions, float spawnDimensionsScale, int clientTrackingRange, int updateInterval,
                        String descriptionId, Optional<net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable>> lootTable,
                        net.minecraft.world.flag.FeatureFlagSet requiredFeatures, boolean allowedInPeaceful, boolean trackDeltas) {
                    this.immuneTo = immuneTo;
                    this.trackDeltas = trackDeltas;
                }
                public boolean isBlockDangerous(net.minecraft.world.level.block.state.BlockState state) {
                    return !state.is(immuneTo) && state.burning();
                }
            }""";

    @Test
    @DisplayName("an old entity type stays safe on the blocks it was immune to, and tracks its movement as every 26.1 type did")
    void entityTypeKeepsItsImmunity(@TempDir Path dir) throws Throwable {
        Map<String, String> old = with(ENTITY_HOST,
                "net/minecraft/world/entity/EntityType.java", """
                        package net.minecraft.world.entity;
                        import java.util.Optional;
                        public class EntityType<T extends Entity> {
                            public interface EntityFactory<T extends Entity> { T create(EntityType<T> type, net.minecraft.world.level.Level level); }
                            public EntityType(EntityFactory<T> factory, MobCategory category, boolean serialize, boolean summon, boolean fireImmune,
                                    boolean canSpawnFarFromPlayer, com.google.common.collect.ImmutableSet<net.minecraft.world.level.block.Block> immuneTo,
                                    EntityDimensions dimensions, float spawnDimensionsScale, int clientTrackingRange, int updateInterval,
                                    String descriptionId, Optional<net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable>> lootTable,
                                    net.minecraft.world.flag.FeatureFlagSet requiredFeatures, boolean allowedInPeaceful) {}
                        }""");
        old = with(old, "mod/Builder.java", """
                package mod;
                import net.minecraft.world.entity.*;
                public class Builder {
                    public static EntityType<Entity> build(net.minecraft.world.level.block.Block immune) {
                        com.google.common.collect.ImmutableSet<net.minecraft.world.level.block.Block> blocks =
                                immune == null ? com.google.common.collect.ImmutableSet.of() : com.google.common.collect.ImmutableSet.of(immune);
                        return new EntityType<>((type, level) -> null, MobCategory.MONSTER, true, true, false, false, blocks,
                                new EntityDimensions(1F), 1F, 5, 3, "entity.mod.thing", java.util.Optional.empty(),
                                new net.minecraft.world.flag.FeatureFlagSet(), true);
                    }
                }""");
        String guava = com.google.common.collect.ImmutableSet.class.getProtectionDomain().getCodeSource().getLocation().getPath();
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), old, guava), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), with(ENTITY_HOST, "net/minecraft/world/entity/EntityType.java", ENTITY_TYPE_NEW));

        Map<String, byte[]> moved = transform("26.4.1", t -> LegacyReshapedMembers263.register(t, nodes(host)), mod);
        assertTrue(calls(moved.get("mod/Builder"), "build").contains(LegacyReshapedMembers263.TYPES + ".entityType"
                + LegacyReshapedMembers263.OLD_TYPE.replace(")V", ")L" + LegacyReshapedMembers263.ENTITY_TYPE + ";")));

        Run run = new Run(host, withRebuilt(moved, LegacyReshapedMembers263.TYPES));
        Class<?> block = run.loadClass("net.minecraft.world.level.block.Block");
        Class<?> state = run.loadClass("net.minecraft.world.level.block.state.BlockState");
        Object berryBush = block.getConstructor().newInstance();
        Object fire = block.getConstructor().newInstance();
        Object type = run.call("mod/Builder", "build", berryBush);
        Object plain = run.call("mod/Builder", "build", new Object[] {null});
        var dangerous = run.loadClass("net.minecraft.world.entity.EntityType").getMethod("isBlockDangerous", state);

        assertEquals(false, dangerous.invoke(type, state.getConstructor(block, boolean.class).newInstance(berryBush, true)),
                "the type is still immune to the block it named");
        assertEquals(true, dangerous.invoke(type, state.getConstructor(block, boolean.class).newInstance(fire, true)),
                "other burning blocks still hurt it");
        assertEquals(true, type.getClass().getField("trackDeltas").get(type));
        assertEquals("net.minecraft.world.entity.EntityType", plain.getClass().getName(), "a type without blocks is the host's own");
    }

    @Test
    @DisplayName("a 26.2 entity type keeps its immunity tag and tracks its movement on 26.3 and newer, and a 26.2 host keeps the call")
    void entityTypeFrom262TracksDeltas(@TempDir Path dir) throws Throwable {
        Map<String, String> old = with(ENTITY_HOST,
                "net/minecraft/world/entity/EntityType.java", """
                        package net.minecraft.world.entity;
                        import java.util.Optional;
                        public class EntityType<T extends Entity> {
                            public interface EntityFactory<T extends Entity> { T create(EntityType<T> type, net.minecraft.world.level.Level level); }
                            public EntityType(EntityFactory<T> factory, MobCategory category, boolean serialize, boolean summon, boolean fireImmune,
                                    boolean canSpawnFarFromPlayer, net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> immuneTo,
                                    EntityDimensions dimensions, float spawnDimensionsScale, int clientTrackingRange, int updateInterval,
                                    String descriptionId, Optional<net.minecraft.resources.ResourceKey<net.minecraft.world.level.storage.loot.LootTable>> lootTable,
                                    net.minecraft.world.flag.FeatureFlagSet requiredFeatures, boolean allowedInPeaceful) {}
                        }""",
                "mod/Builder.java", """
                        package mod;
                        import net.minecraft.world.entity.*;
                        public class Builder {
                            public static EntityType<Entity> build(net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> immune) {
                                return new EntityType<>((type, level) -> null, MobCategory.MONSTER, true, true, false, false, immune,
                                        new EntityDimensions(1F), 1F, 5, 3, "entity.mod.thing", java.util.Optional.empty(),
                                        new net.minecraft.world.flag.FeatureFlagSet(), true);
                            }
                        }""");
        Map<String, byte[]> compiled = compile(dir.resolve("old"), old);
        Map<String, byte[]> mod = only(compiled, "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), with(ENTITY_HOST, "net/minecraft/world/entity/EntityType.java", ENTITY_TYPE_NEW));

        Map<String, byte[]> moved = transform("26.4.1", t -> LegacyReshapedMembers263.register(t, nodes(host)), mod);
        assertTrue(calls(moved.get("mod/Builder"), "build").contains(LegacyReshapedMembers263.TYPES + ".entityType"
                + LegacyReshapedMembers263.TAG_TYPE.replace(")V", ")L" + LegacyReshapedMembers263.ENTITY_TYPE + ";")));

        Run run = new Run(host, withRebuilt(moved, LegacyReshapedMembers263.TYPES));
        Object tag = run.loadClass("net.minecraft.tags.TagKey").getConstructor(String.class).newInstance("mod:immune");
        Object type = run.call("mod/Builder", "build", tag);
        assertEquals("net.minecraft.world.entity.EntityType", type.getClass().getName(), "the type is the host's own");
        assertEquals(tag, type.getClass().getField("immuneTo").get(type), "the type keeps the tag it named");
        assertEquals(true, type.getClass().getField("trackDeltas").get(type), "a modded 26.2 type tracked its movement");

        Map<String, byte[]> kept = transform("26.2", t -> LegacyReshapedMembers263.register(t, nodes(compiled)), mod);
        assertTrue(calls(kept.get("mod/Builder"), "build").contains(LegacyReshapedMembers263.ENTITY_TYPE + ".<init>"
                + LegacyReshapedMembers263.TAG_TYPE), "a 26.2 host still has the constructor");
    }

    // ---- Fixtures -------------------------------------------------------------------------------

    private static Map<String, String> with(Map<String, String> base, String... more) {
        Map<String, String> sources = new HashMap<>(base);
        for (int i = 0; i < more.length; i += 2) sources.put(more[i], more[i + 1]);
        return sources;
    }

    /** The host classes as ClassNodes, as Retromod reads the installed game. */
    private static java.util.function.Function<String, ClassNode> nodes(Map<String, byte[]> host) {
        return name -> {
            byte[] bytes = host.get(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE);
            return node;
        };
    }

    /** The mod's classes with the rebuilt class and its nested classes, as Retromod copies them into a mod. */
    private static Map<String, byte[]> withRebuilt(Map<String, byte[]> mod, String rebuilt) throws Exception {
        Map<String, byte[]> classes = new HashMap<>(mod);
        Path folder = COMPILED.resolve(rebuilt).getParent();
        String simple = rebuilt.substring(rebuilt.lastIndexOf('/') + 1);
        try (var files = Files.list(folder)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (name.equals(simple + ".class") || name.startsWith(simple + "$")) {
                    classes.put(rebuilt.substring(0, rebuilt.lastIndexOf('/') + 1) + name.replace(".class", ""), Files.readAllBytes(file));
                }
            }
        }
        return classes;
    }

    /** The opcode right after the first call to {@code name} in {@code method}. */
    private static int nextAfter(byte[] bytes, String method, String name) {
        for (AbstractInsnNode insn : BridgeHarness.method(bytes, method).instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals(name)) {
                AbstractInsnNode next = call.getNext();
                while (next != null && next.getOpcode() < 0) next = next.getNext();
                return next == null ? -1 : next.getOpcode();
            }
        }
        return -1;
    }
}
