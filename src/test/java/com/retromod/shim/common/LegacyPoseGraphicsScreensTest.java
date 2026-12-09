/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.forge.LegacyPoseGraphicsBridge;
import com.retromod.util.McReflect;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static com.retromod.shim.common.BridgeHarness.*;
import static org.junit.jupiter.api.Assertions.*;

/** Old Forge screens, containers and buttons that drew with a pose stack, run by Forge and NeoForge 1.20 to 1.21.1. */
class LegacyPoseGraphicsScreensTest {

    private static final String GUI = "net/minecraft/client/gui/";
    private static final String SCREENS = GUI + "screens/";

    @TempDir
    static Path dir;

    private static Map<String, byte[]> mod;
    private static Map<String, byte[]> host120;
    private static Map<String, byte[]> host1202;
    private static Map<String, byte[]> host1211;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeAll
    static void compileShapes() throws Exception {
        Map<String, String> old = new HashMap<>();
        old.put("com/mojang/blaze3d/vertex/PoseStack.java", "package com.mojang.blaze3d.vertex; public class PoseStack {}");
        old.put(SCREENS + "Screen.java", "package net.minecraft.client.gui.screens; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class Screen {\n"
                + "    public void render(PoseStack p, int x, int y, float d) {}\n"
                + "    public void renderBackground(PoseStack p) {}\n"
                + "    public static void fill(PoseStack p, int a, int b, int c, int e, int color) {}\n"
                + "}");
        old.put(SCREENS + "inventory/AbstractContainerScreen.java", "package net.minecraft.client.gui.screens.inventory;"
                + " import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public abstract class AbstractContainerScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + "    protected abstract void renderBg(PoseStack p, float d, int x, int y);\n"
                + "    protected void renderLabels(PoseStack p, int x, int y) {}\n"
                + "}");
        old.put(GUI + "components/AbstractWidget.java", "package net.minecraft.client.gui.components; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public abstract class AbstractWidget {\n"
                + "    public void render(PoseStack p, int x, int y, float d) { renderButton(p, x, y, d); }\n"
                + "    public void renderButton(PoseStack p, int x, int y, float d) {}\n"
                + "}");
        old.put(GUI + "components/Button.java", "package net.minecraft.client.gui.components;"
                + " public class Button extends AbstractWidget {}");
        old.put("net/minecraft/client/Gone.java", "package net.minecraft.client; public class Gone { public static void call() {} }");
        old.put("net/minecraft/client/Game.java", "package net.minecraft.client; public class Game {"
                + " public static String frame(Object screen) { return \"\"; }"
                + " public static String afterFailure(Object screen) { return \"\"; }"
                + " public static String insideBatch(Object screen) { return \"\"; } }");
        old.put("com/mojang/blaze3d/vertex/VertexFormat.java", "package com.mojang.blaze3d.vertex; public class VertexFormat { public enum Mode { QUADS } }");
        old.put("com/mojang/blaze3d/vertex/DefaultVertexFormat.java", "package com.mojang.blaze3d.vertex;"
                + " public class DefaultVertexFormat { public static final VertexFormat POSITION = new VertexFormat(); }");
        old.put("com/mojang/blaze3d/vertex/BufferBuilder.java", "package com.mojang.blaze3d.vertex; public class BufferBuilder {"
                + " public void begin(VertexFormat.Mode mode, VertexFormat format) {} public void end() {} }");
        old.put("com/mojang/blaze3d/vertex/Tesselator.java", "package com.mojang.blaze3d.vertex; public class Tesselator {"
                + " public static Tesselator getInstance() { return null; } public BufferBuilder getBuilder() { return null; } }");
        old.put("com/mojang/blaze3d/systems/RenderSystem.java", "package com.mojang.blaze3d.systems;"
                + " public class RenderSystem { public static void setShaderColor(float r, float g, float b, float a) {} }");
        old.put("mod/OldScreen.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class OldScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + "    public String log = \"\";\n"
                + "    public void render(PoseStack pose, int x, int y, float d) {\n"
                + "        renderBackground(pose);\n"
                + "        fill(pose, 0, 0, 1, 1, 0);\n"
                + "        log += \"own \" + x + \",\" + y + \";\";\n"
                + "        super.render(pose, x, y, d);\n"
                + "    }\n"
                + "}");
        old.put("mod/QuietScreen.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class QuietScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + "    public String log = \"\";\n"
                + "    public void render(PoseStack pose, int x, int y, float d) { log += \"own;\"; super.render(pose, x, y, d); }\n"
                + "}");
        old.put("mod/BrokenScreen.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class BrokenScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + "    public String log = \"\";\n"
                + "    public void render(PoseStack pose, int x, int y, float d) {\n"
                + "        log += \"own;\";\n"
                + "        net.minecraft.client.Gone.call();\n"
                + "        super.render(pose, x, y, d);\n"
                + "    }\n"
                + "}");
        old.put("mod/ThrowingScreen.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class ThrowingScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + "    public String log = \"\";\n"
                + "    public void render(PoseStack pose, int x, int y, float d) {\n"
                + "        log += \"own;\";\n"
                + "        if (x > 0) throw new IllegalStateException(\"old screen broke\");\n"
                + "    }\n"
                + "}");
        old.put("mod/OldContainer.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class OldContainer extends net.minecraft.client.gui.screens.inventory.AbstractContainerScreen {\n"
                + "    public String log = \"\";\n"
                + "    public void render(PoseStack pose, int x, int y, float d) { renderBackground(pose); super.render(pose, x, y, d); }\n"
                + "    protected void renderBg(PoseStack pose, float d, int x, int y) { log += \"bg;\"; }\n"
                + "    protected void renderLabels(PoseStack pose, int x, int y) { log += \"labels;\"; super.renderLabels(pose, x, y); }\n"
                + "}");
        old.put("mod/BrokenContainer.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class BrokenContainer extends net.minecraft.client.gui.screens.inventory.AbstractContainerScreen {\n"
                + "    public String log = \"\";\n"
                + "    protected void renderBg(PoseStack pose, float d, int x, int y) { log += \"bg;\"; net.minecraft.client.Gone.call(); }\n"
                + "}");
        old.put("mod/OldButton.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class OldButton extends net.minecraft.client.gui.components.Button {\n"
                + "    public String log = \"\";\n"
                + "    public void renderButton(PoseStack pose, int x, int y, float d) { log += \"mine;\"; super.renderButton(pose, x, y, d); }\n"
                + "}");
        old.put("mod/OldWidget.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class OldWidget extends net.minecraft.client.gui.components.AbstractWidget {\n"
                + "    public String log = \"\";\n"
                + "    public void render(PoseStack pose, int x, int y, float d) { log += \"widget;\"; super.render(pose, x, y, d); }\n"
                + "    public void renderButton(PoseStack pose, int x, int y, float d) { log += \"face;\"; }\n"
                + "}");
        old.put("mod/FrameWidget.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class FrameWidget extends net.minecraft.client.gui.components.AbstractWidget {\n"
                + "    public String log = \"\";\n"
                + "    public void renderButton(PoseStack pose, int x, int y, float d) { log += \"frame;\"; super.renderButton(pose, x, y, d); }\n"
                + "}");
        old.put("mod/HelperScreen.java", "package mod; import com.mojang.blaze3d.vertex.PoseStack;\n"
                + "public class HelperScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + "    public String log = \"\";\n"
                + "    public void drawHelp(PoseStack pose) { net.minecraft.client.Gone.call(); }\n"
                + "}");
        old.put("mod/BatchScreen.java", "package mod; import com.mojang.blaze3d.vertex.*;\n"
                + "public class BatchScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + "    public String log = \"\";\n"
                + "    public void render(PoseStack pose, int x, int y, float d) {\n"
                + "        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(0.25f, 0.25f, 0.25f, 1f);\n"
                + "        BufferBuilder builder = Tesselator.getInstance().getBuilder();\n"
                + "        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);\n"
                + "        log += \"begin;\";\n"
                + "        builder.end();\n"
                + "        log += \"drawn;\";\n"
                + "    }\n"
                + "}");
        old.put("mod/Frames.java", "package mod;\n"
                + "public class Frames {\n"
                + "    public static String frames(String type, int count) throws Exception {\n"
                + "        Object screen = Class.forName(type).getConstructor().newInstance();\n"
                + "        StringBuilder out = new StringBuilder();\n"
                + "        for (int i = 0; i < count; i++) out.append(net.minecraft.client.Game.frame(screen)).append(\" | \");\n"
                + "        return out.append(screen.getClass().getField(\"log\").get(screen)).toString();\n"
                + "    }\n"
                + "    public static String afterFailure(String type, boolean insideBatch) throws Exception {\n"
                + "        Object screen = Class.forName(type).getConstructor().newInstance();\n"
                + "        String frame = insideBatch ? net.minecraft.client.Game.insideBatch(screen) : net.minecraft.client.Game.afterFailure(screen);\n"
                + "        return frame + \" | \" + screen.getClass().getField(\"log\").get(screen);\n"
                + "    }\n"
                + "}");
        mod = only(compile(dir.resolve("old"), old), "mod/");

        host120 = compile(dir.resolve("h120"), modern(false, false));
        host1202 = compile(dir.resolve("h1202"), modern(true, false));
        Map<String, String> finalWidgets = modern(true, true);
        finalWidgets.put(GUI + "components/AbstractWidget.java", finalWidgets.get(GUI + "components/AbstractWidget.java")
                .replace("public void render(", "public final void render("));
        finalWidgets.put("net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}");
        host1211 = compile(dir.resolve("h1211"), finalWidgets);
    }

    /**
     * The 1.20 to 1.21.1 shapes, with or without the background the host's render draws from 1.20.2, and with the
     * shared builder of 1.20 to 1.20.6 or the tesselator memory of 1.21.
     */
    private static Map<String, String> modern(boolean backgroundInRender, boolean tesselatorMemory) {
        Map<String, String> modern = new HashMap<>();
        modern.put("com/mojang/blaze3d/vertex/PoseStack.java", "package com.mojang.blaze3d.vertex;\n"
                + "public class PoseStack {\n"
                + "    public static final class Pose { public org.joml.Matrix4f pose() { return new org.joml.Matrix4f(); } }\n"
                + "    private final java.util.ArrayDeque<Pose> poses = new java.util.ArrayDeque<>(java.util.List.of(new Pose()));\n"
                + "    public void pushPose() { poses.addLast(new Pose()); }\n"
                + "    public void popPose() { poses.removeLast(); }\n"
                + "    public Pose last() { return poses.getLast(); }\n"
                + "    public boolean clear() { return poses.size() == 1; }\n"
                + "}");
        // The helper's verifier checks a matrix copy, so the stand-ins carry the JOML types it names.
        modern.put("org/joml/Matrix4fc.java", "package org.joml; public interface Matrix4fc {}");
        modern.put("org/joml/Matrix4f.java", "package org.joml; public class Matrix4f implements Matrix4fc {"
                + " public Matrix4f set(Matrix4fc other) { return this; } }");
        // The host hands out its live color array, as the real one does.
        modern.put("com/mojang/blaze3d/systems/RenderSystem.java", "package com.mojang.blaze3d.systems; public class RenderSystem {\n"
                + "    private static final float[] COLOR = {1f, 1f, 1f, 1f};\n"
                + "    public static void setShaderColor(float r, float g, float b, float a) { COLOR[0] = r; COLOR[1] = g; COLOR[2] = b; COLOR[3] = a; }\n"
                + "    public static float[] getShaderColor() { return COLOR; }\n"
                + "}");
        modern.put("com/mojang/blaze3d/vertex/VertexFormat.java", "package com.mojang.blaze3d.vertex; public class VertexFormat { public enum Mode { QUADS } }");
        modern.put("com/mojang/blaze3d/vertex/DefaultVertexFormat.java", "package com.mojang.blaze3d.vertex;"
                + " public class DefaultVertexFormat { public static final VertexFormat POSITION = new VertexFormat(); }");
        if (tesselatorMemory) {
            modern.put("com/mojang/blaze3d/vertex/Tesselator.java", "package com.mojang.blaze3d.vertex; public class Tesselator {\n"
                    + "    private static final Tesselator INSTANCE = new Tesselator();\n"
                    + "    public static int clears;\n"
                    + "    public static Tesselator getInstance() { return INSTANCE; }\n"
                    + "    public void clear() { clears++; }\n"
                    + "}");
        } else {
            // Only end() clears the building flag, and a second begin while building throws, as on 1.20.1.
            modern.put("com/mojang/blaze3d/vertex/BufferBuilder.java", "package com.mojang.blaze3d.vertex; public class BufferBuilder {\n"
                    + "    private boolean building;\n"
                    + "    public void begin(VertexFormat.Mode mode, VertexFormat format) {\n"
                    + "        if (building) throw new IllegalStateException(\"Already building!\");\n"
                    + "        building = true;\n"
                    + "    }\n"
                    + "    public boolean building() { return building; }\n"
                    + "    public RenderedBuffer end() { if (!building) throw new IllegalStateException(\"Not building!\"); building = false; return new RenderedBuffer(); }\n"
                    + "    public class RenderedBuffer { public void release() {} }\n"
                    + "}");
            modern.put("com/mojang/blaze3d/vertex/Tesselator.java", "package com.mojang.blaze3d.vertex; public class Tesselator {\n"
                    + "    private static final Tesselator INSTANCE = new Tesselator();\n"
                    + "    private final BufferBuilder builder = new BufferBuilder();\n"
                    + "    public static Tesselator getInstance() { return INSTANCE; }\n"
                    + "    public BufferBuilder getBuilder() { return builder; }\n"
                    + "}");
        }
        modern.put(GUI + "GuiGraphics.java", "package net.minecraft.client.gui;\n"
                + "public class GuiGraphics {\n"
                + "    public String log = \"\";\n"
                + "    private final com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();\n"
                + "    public com.mojang.blaze3d.vertex.PoseStack pose() { return pose; }\n"
                + "    public void fill(int a, int b, int c, int e, int color) { log += \"fill;\"; }\n"
                + "}");
        modern.put(GUI + "components/Renderable.java", "package net.minecraft.client.gui.components;"
                + " public interface Renderable { void render(net.minecraft.client.gui.GuiGraphics g, int x, int y, float d); }");
        String background = backgroundInRender
                ? "    public void render(GuiGraphics g, int x, int y, float d) { renderBackground(g, x, y, d); g.log += \"widgets;\"; }\n"
                + "    public void renderBackground(GuiGraphics g, int x, int y, float d) { g.log += \"background;\"; }\n"
                : "    public void render(GuiGraphics g, int x, int y, float d) { g.log += \"widgets;\"; }\n"
                + "    public void renderBackground(GuiGraphics g) { g.log += \"background;\"; }\n";
        modern.put(SCREENS + "Screen.java", "package net.minecraft.client.gui.screens; import net.minecraft.client.gui.GuiGraphics;\n"
                + "public class Screen implements net.minecraft.client.gui.components.Renderable {\n" + background + "}");
        String containerBackground = backgroundInRender
                ? "    public void render(GuiGraphics g, int x, int y, float d) { super.render(g, x, y, d); renderLabels(g, x, y); }\n"
                + "    public void renderBackground(GuiGraphics g, int x, int y, float d) { super.renderBackground(g, x, y, d); renderBg(g, d, x, y); }\n"
                : "    public void render(GuiGraphics g, int x, int y, float d) { renderBg(g, d, x, y); super.render(g, x, y, d); renderLabels(g, x, y); }\n";
        modern.put(SCREENS + "inventory/AbstractContainerScreen.java", "package net.minecraft.client.gui.screens.inventory;"
                + " import net.minecraft.client.gui.GuiGraphics;\n"
                + "public abstract class AbstractContainerScreen extends net.minecraft.client.gui.screens.Screen {\n"
                + containerBackground
                + "    protected abstract void renderBg(GuiGraphics g, float d, int x, int y);\n"
                + "    protected void renderLabels(GuiGraphics g, int x, int y) { g.log += \"labels;\"; }\n"
                + "}");
        // From 1.20.3 the widget render is final; the 1.21.1 host below makes it so.
        modern.put(GUI + "components/AbstractWidget.java", "package net.minecraft.client.gui.components;"
                + " import net.minecraft.client.gui.GuiGraphics;\n"
                + "public abstract class AbstractWidget implements Renderable {\n"
                + "    public void render(GuiGraphics g, int x, int y, float d) { g.log += \"hover;\"; renderWidget(g, x, y, d); }\n"
                + "    public abstract void renderWidget(GuiGraphics g, int x, int y, float d);\n"
                + "}");
        modern.put(GUI + "components/Button.java", "package net.minecraft.client.gui.components;"
                + " import net.minecraft.client.gui.GuiGraphics;\n"
                + "public class Button extends AbstractWidget {"
                + " public void renderWidget(GuiGraphics g, int x, int y, float d) { g.log += \"button;\"; } }");
        // A frame under a tint the caller set, then the game's own next immediate draw.
        String nextDraw = tesselatorMemory
                ? "        return frame + \"clears \" + com.mojang.blaze3d.vertex.Tesselator.clears + \";\" + tint();\n"
                : "        com.mojang.blaze3d.vertex.BufferBuilder builder = com.mojang.blaze3d.vertex.Tesselator.getInstance().getBuilder();\n"
                + "        builder.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION);\n"
                + "        builder.end().release();\n"
                + "        return frame + \"next draw;\" + tint();\n";
        String insideBatch = tesselatorMemory
                ? "        return frame(screen);\n"
                : "        com.mojang.blaze3d.vertex.BufferBuilder builder = com.mojang.blaze3d.vertex.Tesselator.getInstance().getBuilder();\n"
                + "        builder.begin(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION);\n"
                + "        String frame = frame(screen);\n"
                + "        return frame + \"still building \" + builder.building() + \";\";\n";
        modern.put("net/minecraft/client/Game.java", "package net.minecraft.client; public class Game {\n"
                + "    public static String frame(Object screen) {\n"
                + "        net.minecraft.client.gui.GuiGraphics g = new net.minecraft.client.gui.GuiGraphics();\n"
                + "        ((net.minecraft.client.gui.components.Renderable) screen).render(g, 3, 4, 0f);\n"
                + "        return g.log;\n"
                + "    }\n"
                + "    public static String afterFailure(Object screen) {\n"
                + "        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(0.5f, 0.5f, 0.5f, 1f);\n"
                + "        String frame = frame(screen);\n"
                + nextDraw
                + "    }\n"
                + "    public static String insideBatch(Object screen) {\n"
                + insideBatch
                + "    }\n"
                + "    static String tint() { return \"tint \" + com.mojang.blaze3d.systems.RenderSystem.getShaderColor()[0] + \";\"; }\n"
                + "}");
        return modern;
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        McReflect.setForceForge(false);
        RetromodTransformer.getInstance().setModSourceVersion(null);
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    /** The mod translated for a Forge host of {@code target}, as a mod declared for 1.18.2. */
    private static Run bridged(String target, Map<String, byte[]> host) {
        Map<String, byte[]> translated = transform(target, t -> {
            McReflect.setForceForge(true);
            LegacyPoseGraphicsBridge.register(t);
            t.setModSourceVersion("1.18.2");
        }, mod, host);
        return new Run(host, translated);
    }

    @Test
    @DisplayName("without the bridge the host never runs the old render, so the screen draws only its widgets")
    void oldRenderIsSkippedWithoutTheBridge() throws Throwable {
        assertEquals("widgets; | ", new Run(host120, mod).call("mod/Frames", "frames", "mod.OldScreen", 1));
    }

    @Test
    @DisplayName("on 1.20.1 the old render runs in the frame: its background, its fill and its super call draw through GuiGraphics")
    void oldRenderRuns() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("background;fill;widgets; | own 3,4;", run.call("mod/Frames", "frames", "mod.OldScreen", 1));
        assertEquals("widgets; | own;", run.call("mod/Frames", "frames", "mod.QuietScreen", 1));
    }

    @Test
    @DisplayName("an old render that hits a missing member draws the host's screen, says so once, and is not called again")
    void missingMemberFallsBackOnce() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("widgets; | widgets; | widgets; | own;", run.call("mod/Frames", "frames", "mod.BrokenScreen", 3),
                "the first frame falls back after the failure, and later frames skip the old render");
    }

    @Test
    @DisplayName("an old render that throws a runtime error falls back the same way")
    void runtimeErrorFallsBackOnce() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("widgets; | widgets; | own;", run.call("mod/Frames", "frames", "mod.ThrowingScreen", 2));
    }

    @Test
    @DisplayName("on 1.20.1 an old render that began a batch and then failed leaves the builder ready for the game's next draw, under the old tint")
    void failedBatchIsEnded() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("widgets;next draw;tint 0.5; | begin;", run.call("mod/Frames", "afterFailure", "mod.BatchScreen", false),
                "the guard ends the batch the old render began, and puts back the tint the frame had");
    }

    @Test
    @DisplayName("on 1.20.1 a batch the game had open before the old render is left to the game")
    void gameBatchIsLeftOpen() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("widgets;still building true; | ", run.call("mod/Frames", "afterFailure", "mod.BatchScreen", true),
                "the old begin fails on the open batch, and the guard does not end a batch it did not see begin");
    }

    @Test
    @DisplayName("on 1.21.1 a failed old render clears the shared tesselator memory and puts back the tint")
    void failedBatchClearsTesselatorMemory() throws Throwable {
        Run run = bridged("1.21.1", host1211);
        assertEquals("widgets;clears 1;tint 0.5; | ", run.call("mod/Frames", "afterFailure", "mod.BatchScreen", false));
    }

    @Test
    @DisplayName("a container's old background and labels run from the host's render, and a failing background is skipped")
    void containers() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("background;widgets;labels; | bg;labels;", run.call("mod/Frames", "frames", "mod.OldContainer", 1));
        assertEquals("widgets;labels; | widgets;labels; | bg;", run.call("mod/Frames", "frames", "mod.BrokenContainer", 2),
                "the host's background layer is abstract, so a failed old one leaves it empty");
    }

    @Test
    @DisplayName("an old button's renderButton runs from the host's renderWidget, and its super call draws the host's button")
    void buttons() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("hover;button; | mine;", run.call("mod/Frames", "frames", "mod.OldButton", 1));
        assertEquals("hover; | widget;face;", run.call("mod/Frames", "frames", "mod.OldWidget", 1),
                "on 1.20.1 the old render overrides the host's render, and its super call reaches the old renderButton");
    }

    @Test
    @DisplayName("a host super call under a bridged method that fails to link is said once through the helper, not swallowed silently")
    void failedHostSuperCallIsLogged() {
        Map<String, byte[]> translated = transform("1.20.1", t -> {
            McReflect.setForceForge(true);
            LegacyPoseGraphicsBridge.register(t);
            t.setModSourceVersion("1.18.2");
        }, mod, host120);
        String logged = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyPoseGraphics.superFailed(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Throwable;)V";
        assertTrue(calls(translated.get("mod/OldButton"), "renderWidget").contains(logged),
                "the catch around the host's renderWidget hands the error to the once-per-class warning");
    }

    @Test
    @DisplayName("a super call to the old default renderButton, which the host made abstract, is dropped and the old method keeps running")
    void abstractSuperCallIsDropped() throws Throwable {
        Run run = bridged("1.20.1", host120);
        assertEquals("hover; | hover; | frame;frame;", run.call("mod/Frames", "frames", "mod.FrameWidget", 2));
    }

    @Test
    @DisplayName("from 1.20.2 an old screen draws its background once, where it asked, and never gets one it did not ask for")
    void backgroundsFrom1202() throws Throwable {
        Run run = bridged("1.20.2", host1202);
        assertEquals("background;fill;widgets; | background;fill;widgets; | own 3,4;own 3,4;",
                run.call("mod/Frames", "frames", "mod.OldScreen", 2));
        assertEquals("widgets; | own;", run.call("mod/Frames", "frames", "mod.QuietScreen", 1));
        assertEquals("background;widgets;labels; | background;widgets;labels; | bg;labels;bg;labels;",
                run.call("mod/Frames", "frames", "mod.OldContainer", 2),
                "the container's layer is drawn with the background it asked for, not again in the host's own call");
    }

    @Test
    @DisplayName("from 1.20.3, where the widget render is final, an old widget's render runs from renderWidget and still reaches its renderButton")
    void finalWidgetRender() throws Throwable {
        Run run = bridged("1.21.1", host1211);
        assertEquals("hover;button; | mine;", run.call("mod/Frames", "frames", "mod.OldButton", 1));
        assertEquals("hover; | widget;face;", run.call("mod/Frames", "frames", "mod.OldWidget", 1));
    }

    @Test
    @DisplayName("NeoForge's missing-member guard leaves the bridged old methods to the bridge, which draws the host's own on failure")
    void guardLeavesBridgedMethods() throws Throwable {
        Map<String, byte[]> translated = transform("1.21.1", t -> {
            McReflect.setForceForge(true);
            LegacyPoseGraphicsBridge.register(t);
            t.setModSourceVersion("1.18.2");
        }, mod, host1211);
        LegacyMissingMemberGuard.Lookup lookup = new LegacyMissingMemberGuard.Lookup(name -> node(host1211.get(name)),
                name -> node(translated.get(name)), name -> name.startsWith("com/retromod/"));
        byte[] broken = LegacyMissingMemberGuard.apply(translated.get("mod/BrokenScreen"), lookup);
        assertFalse(calls(broken, "render").stream().anyMatch(c -> c.contains("LegacyDrawSkips")),
                "the old render is the bridge's: a guard would swallow its failure and leave the frame empty");
        byte[] helper = LegacyMissingMemberGuard.apply(translated.get("mod/HelperScreen"), lookup);
        assertTrue(calls(helper, "drawHelp").stream().anyMatch(c -> c.contains("LegacyDrawSkips")),
                "an old method the bridge does not call keeps its guard");
        Map<String, byte[]> guarded = new HashMap<>(translated);
        guarded.put("mod/BrokenScreen", broken);
        assertEquals("widgets; | widgets; | own;", new Run(host1211, guarded).call("mod/Frames", "frames", "mod.BrokenScreen", 2));
    }

    private static org.objectweb.asm.tree.ClassNode node(byte[] bytes) {
        if (bytes == null) return null;
        org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node, 0);
        return node;
    }
}
