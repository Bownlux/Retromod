/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.resources.MigrationContext;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.util.RetromodLog;
import com.retromod.util.ZipSecurity;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Points a 26.1 mod's references that a 26.4 host lacks at Retromod's rebuilt old-shape members, after every other transform. */
public final class OldShapeRelink {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    /** {@code -Dretromod.oldShapeRelink=false} turns the pass off, leaving every reference as the other transforms left it. */
    static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("retromod.oldShapeRelink", "true"));

    // The table holds 26.1 members. Each row names the first host it serves (host_from), and every row was checked
    // through the 26.4 line, the newest Retromod builds for, so no row serves a newer line.
    static final String SOURCE_LINE = "26.1";
    static final String CHECKED_THROUGH = "26.4";

    private static final AtomicBoolean VANILLA_INDEX_NOTED = new AtomicBoolean();

    static final String DISPATCH = RebuiltApiClasses.ROOT + "minecraft/oldshape/OldShapeDispatch";
    private static final Handle BOOTSTRAP = new Handle(Opcodes.H_INVOKESTATIC, DISPATCH, "bootstrap",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;"
                    + "Ljava/lang/invoke/MethodHandle;)Ljava/lang/invoke/CallSite;", false);

    private OldShapeRelink() {}

    /** Whether the pass runs for a mod of {@code loader} built for {@code sourceVersion}, translated for {@code host}. */
    public static boolean applies(String loader, String sourceVersion, String host) {
        if (!ENABLED || sourceVersion == null || host == null) return false;
        // The rows name vanilla members, which every 26.x loader calls by the same Mojang names.
        if ("unknown".equals(com.retromod.loaderapi.LoaderApiContext.loaderFamily(loader))) return false;
        if (!isSourceLine(sourceVersion) || isPastCheckedLine(host)) return false;
        return !OldShapeRows.bundled().forHost(host).rows().isEmpty();
    }

    private static boolean isPastCheckedLine(String host) {
        return RetromodVersion.mcVersionExceeds(host, CHECKED_THROUGH) && !RetromodVersion.sameMinorVersion(host, CHECKED_THROUGH);
    }

    /** {@link #applies} for this transform; a table Retromod cannot read leaves every reference as it was. */
    private static boolean runs(RetromodTransformer t, String loader, String host) {
        try {
            return applies(loader, t.getModSourceVersion(), host);
        } catch (IllegalStateException | UncheckedIOException e) {
            LOGGER.debug("Left the old-shape references as they were: {}", e.toString());
            return false;
        }
    }

    /** The loader the translated jar runs on: NeoForge on a NeoForge host or CLI target, else the mod's own. */
    static String hostLoader(String modLoader) {
        return MigrationContext.Loader.forTransform(modLoader).name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Whether a mod built for {@code sourceVersion} is a 26.1 mod. */
    static boolean isSourceLine(String sourceVersion) {
        // A Fabric range such as >1.26- reads as 1.26, which no release has; Fabric orders it just below 26.1, the lowest release it allows.
        if (RetromodVersion.sameMinorVersion(sourceVersion, "1.26")) return true;
        return RetromodVersion.sameMinorVersion(sourceVersion, SOURCE_LINE);
    }

    /** Relinks the classes of an extracted mod folder; answers how many class files changed. Never fails the transform. */
    public static int applyToDirectory(Path root, RetromodTransformer t, String loader, String host) {
        if (root == null || !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS) || !runs(t, loader, host)) {
            return 0;
        }
        try {
            Map<String, byte[]> classes = new HashMap<>();
            Map<String, Path> files = new HashMap<>();
            try (var walk = Files.walk(root)) {
                for (Path file : walk.filter(OldShapeRelink::isClassFile).toList()) {
                    String name = className(root.relativize(file).toString().replace('\\', '/'));
                    classes.put(name, Files.readAllBytes(file));
                    files.put(name, file);
                }
            }
            Map<String, byte[]> changed = relinkAndRegister(classes, t, loader, host);
            for (Map.Entry<String, byte[]> write : changed.entrySet()) Files.write(files.get(write.getKey()), write.getValue());
            return changed.size();
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Left the old-shape references in {} as they were: {}", root.getFileName(), e.toString());
            return 0;
        }
    }

    /** Relinks the classes of a jar on disk, rewriting it only when something changed. Never fails the transform. */
    public static boolean applyToJar(Path jar, RetromodTransformer t, String loader, String host) {
        if (jar == null || !Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS) || !runs(t, loader, host)) {
            return false;
        }
        Path copy = null;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Map<String, byte[]> classes = new HashMap<>();
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !isClassEntry(entry.getName())) continue;
                try (InputStream in = zip.getInputStream(entry)) {
                    classes.put(className(entry.getName()), ZipSecurity.safeReadAllBytes(in));
                }
            }
            Map<String, byte[]> changed = relinkAndRegister(classes, t, loader, host);
            if (changed.isEmpty()) return false;
            // Every entry keeps its place; changed classes take their new bytes.
            copy = Files.createTempFile(jar.toAbsolutePath().getParent(), "." + jar.getFileName(), ".tmp");
            try (OutputStream out = Files.newOutputStream(copy); ZipOutputStream zipOut = new ZipOutputStream(out)) {
                Set<String> written = new HashSet<>();
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    ZipEntry entry = entries.nextElement();
                    if (!written.add(entry.getName())) continue;
                    zipOut.putNextEntry(new ZipEntry(entry.getName()));
                    byte[] replaced = entry.isDirectory() ? null : changed.get(className(entry.getName()));
                    if (replaced != null && isClassEntry(entry.getName())) {
                        zipOut.write(replaced);
                    } else if (!entry.isDirectory()) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            in.transferTo(zipOut);
                        }
                    }
                    zipOut.closeEntry();
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Left the old-shape references in {} as they were: {}", jar.getFileName(), e.toString());
            deleteQuietly(copy);
            return false;
        }
        try {
            Files.move(copy, jar, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOGGER.debug("Left the old-shape references in {} as they were: {}", jar.getFileName(), e.toString());
            deleteQuietly(copy);
            return false;
        }
    }

    /** Relinks the classes of a jar held in memory, such as a nested jar; answers the same bytes when nothing changed. */
    public static byte[] applyToJarBytes(byte[] jar, RetromodTransformer t, String loader, String host) {
        if (jar == null || !runs(t, loader, host)) return jar;
        try {
            // Each entry keeps its place, directories included, so a manifest that came first stays first.
            Map<String, byte[]> entries = new LinkedHashMap<>();
            Map<String, byte[]> classes = new HashMap<>();
            try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(jar))) {
                for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                    if (entries.containsKey(entry.getName())) continue;
                    byte[] bytes = entry.isDirectory() ? null : ZipSecurity.safeReadAllBytes(in);
                    entries.put(entry.getName(), bytes);
                    if (bytes != null && isClassEntry(entry.getName())) classes.put(className(entry.getName()), bytes);
                }
            }
            Map<String, byte[]> changed = relinkAndRegister(classes, t, loader, host);
            if (changed.isEmpty()) return jar;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(jar.length + 4096);
            try (ZipOutputStream out = new ZipOutputStream(bytes)) {
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    out.putNextEntry(new ZipEntry(entry.getKey()));
                    byte[] replaced = entry.getValue() == null ? null : changed.get(className(entry.getKey()));
                    if (replaced != null && isClassEntry(entry.getKey())) {
                        out.write(replaced);
                    } else if (entry.getValue() != null) {
                        out.write(entry.getValue());
                    }
                    out.closeEntry();
                }
            }
            return bytes.toByteArray();
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Left the old-shape references in a nested jar as they were: {}", e.toString());
            return jar;
        }
    }

    /** Relinks one class of a jar whose other classes {@code jarClasses} answers, for a path that writes classes one by one. */
    public static byte[] applyToClass(byte[] bytes, String name, Function<String, byte[]> jarClasses, RetromodTransformer t,
            String loader, String host) {
        if (bytes == null || !runs(t, loader, host)) return bytes;
        HostIndex index = HostIndex.of(t, jarClasses, hostLoader(loader));
        if (index == null) return bytes;
        // Nothing is embedded on such a path, so Retromod's own copy of each rebuilt member serves the class.
        Result result = relink(Map.of(name, bytes), index, OldShapeRows.bundled().forHost(host));
        register(result, t);
        byte[] changed = result.changed().get(name);
        return changed == null ? bytes : changed;
    }

    private static Map<String, byte[]> relinkAndRegister(Map<String, byte[]> classes, RetromodTransformer t, String loader,
            String host) {
        HostIndex index = HostIndex.of(t, classes::get, hostLoader(loader));
        if (index == null) return Map.of();
        Result result = relink(classes, index, OldShapeRows.bundled().forHost(host));
        register(result, t);
        if (result.sites() > 0) {
            LOGGER.debug(RetromodLog.DETAIL, "Pointed {} old 26.1 reference(s) in {} class(es) at Retromod's rebuilt members",
                    result.sites(), result.changed().size());
        }
        return result.changed();
    }

    // The embed step that follows copies each rebuilt class this mod now names into it.
    private static void register(Result result, RetromodTransformer t) {
        for (String builtin : result.builtins()) RebuiltApiClasses.registerTree(t, builtin);
    }

    /** The relinked classes, the rebuilt classes they name, and how many references moved. */
    record Result(Map<String, byte[]> changed, Set<String> builtins, int sites) {}

    /** Relinks every class in {@code classes} against {@code host}; Retromod's own classes are left alone. */
    static Result relink(Map<String, byte[]> classes, HostIndex host, OldShapeRows rows) {
        Map<String, byte[]> changed = new HashMap<>();
        Set<String> builtins = new TreeSet<>();
        int sites = 0;
        for (Map.Entry<String, byte[]> entry : classes.entrySet()) {
            // Retromod's own classes, embedded copies included, never name an old member on purpose.
            if (SyntheticEmbedder.isRetromodClass(entry.getKey())) continue;
            if (!mentionsAnyRow(entry.getValue(), rows)) continue;
            ClassNode node = new ClassNode();
            new ClassReader(entry.getValue()).accept(node, 0);
            int moved = 0;
            for (MethodNode method : node.methods) moved += relinkMethod(node, method, host, rows, builtins);
            if (moved == 0) continue;
            sites += moved;
            // Each rewrite keeps the stack shape, so the class's own frames and sizes stay valid.
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);
            changed.put(entry.getKey(), writer.toByteArray());
        }
        return new Result(changed, builtins, sites);
    }

    // A quick look at the constant pool's member names, so most classes are never read into a tree.
    private static boolean mentionsAnyRow(byte[] bytes, OldShapeRows rows) {
        ClassReader reader = new ClassReader(bytes);
        char[] buffer = new char[reader.getMaxStringLength()];
        for (int i = 1; i < reader.getItemCount(); i++) {
            int offset = reader.getItem(i);
            if (offset == 0 || bytes[offset - 1] != 12) continue;
            // A name-and-type entry: its first index is the member name.
            if (rows.mentions(reader.readUTF8(offset, buffer))) return true;
        }
        return false;
    }

    private static int relinkMethod(ClassNode owner, MethodNode method, HostIndex host, OldShapeRows rows, Set<String> builtins) {
        int moved = 0;
        Map<AbstractInsnNode, Frame<SourceValue>> frames = null;
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; ) {
            AbstractInsnNode next = insn.getNext();
            if (insn instanceof MethodInsnNode call && rows.mentions(call.name)) {
                OldShapeRows.Kind kind = kindOf(call);
                OldShapeRows.Row row = kind == null ? null : host.missingRow(kind, call.owner, call.name, call.desc, rows);
                if (row != null) {
                    if (kind == OldShapeRows.Kind.NEW) {
                        if (frames == null) frames = analyze(owner, method);
                        if (frames != null && replaceConstructor(method, call, row, frames)) {
                            moved++;
                            builtins.add(row.builtinOwner());
                        }
                    } else {
                        method.instructions.set(call, replacementCall(owner, call, row, host));
                        moved++;
                        builtins.add(row.builtinOwner());
                        if (needsGuard(owner, call, host)) builtins.add(DISPATCH);
                    }
                }
            } else if (insn instanceof FieldInsnNode field && rows.mentions(field.name)) {
                OldShapeRows.Kind kind = kindOf(field);
                OldShapeRows.Row row = kind == null ? null : host.missingRow(kind, field.owner, field.name, field.desc, rows);
                if (row != null) {
                    method.instructions.set(field, new MethodInsnNode(Opcodes.INVOKESTATIC, row.builtinOwner(), row.builtinName(),
                            row.builtinDesc(), false));
                    moved++;
                    builtins.add(row.builtinOwner());
                }
            }
            insn = next;
        }
        return moved;
    }

    private static OldShapeRows.Kind kindOf(MethodInsnNode call) {
        if (call.owner.startsWith("[")) return null;
        return switch (call.getOpcode()) {
            case Opcodes.INVOKEVIRTUAL, Opcodes.INVOKEINTERFACE -> "<init>".equals(call.name) ? null : OldShapeRows.Kind.METHOD;
            case Opcodes.INVOKESTATIC -> OldShapeRows.Kind.STATIC;
            // A super call has no receiver to hand over, so only a constructor of a new object is relinked.
            case Opcodes.INVOKESPECIAL -> "<init>".equals(call.name) ? OldShapeRows.Kind.NEW : null;
            default -> null;
        };
    }

    private static OldShapeRows.Kind kindOf(FieldInsnNode field) {
        return switch (field.getOpcode()) {
            case Opcodes.GETFIELD -> OldShapeRows.Kind.GET;
            case Opcodes.PUTFIELD -> OldShapeRows.Kind.PUT;
            case Opcodes.GETSTATIC -> OldShapeRows.Kind.GETSTATIC;
            default -> null;
        };
    }

    /** The call that replaces {@code call}: the dispatch guard when the receiver could be a subclass, else a static call. */
    private static AbstractInsnNode replacementCall(ClassNode owner, MethodInsnNode call, OldShapeRows.Row row, HostIndex host) {
        // Through the guard, a mod's own override of the old member still runs, as it did on the old game.
        if (row.kind() == OldShapeRows.Kind.METHOD && needsGuard(owner, call, host)) {
            String siteType = "(L" + call.owner + ";" + call.desc.substring(1);
            return new InvokeDynamicInsnNode(call.name, siteType, BOOTSTRAP,
                    new Handle(Opcodes.H_INVOKESTATIC, row.builtinOwner(), row.builtinName(), row.builtinDesc(), false));
        }
        return new MethodInsnNode(Opcodes.INVOKESTATIC, row.builtinOwner(), row.builtinName(), row.builtinDesc(), false);
    }

    // A final receiver type cannot be overridden, and a class file older than Java 7 cannot hold the guard.
    private static boolean needsGuard(ClassNode owner, MethodInsnNode call, HostIndex host) {
        if (call.getOpcode() != Opcodes.INVOKEVIRTUAL && call.getOpcode() != Opcodes.INVOKEINTERFACE) return false;
        return (owner.version & 0xFFFF) >= Opcodes.V1_7 && !host.isFinal(call.owner);
    }

    /** Each instruction's frame, read once before any rewrite, so a later site in the same method still finds its own. */
    private static Map<AbstractInsnNode, Frame<SourceValue>> analyze(ClassNode owner, MethodNode method) {
        Frame<SourceValue>[] frames;
        try {
            frames = new Analyzer<>(new SourceInterpreter()).analyze(owner.name, method);
        } catch (AnalyzerException e) {
            return null;
        }
        Map<AbstractInsnNode, Frame<SourceValue>> byInsn = new HashMap<>();
        for (int i = 0; i < frames.length; i++) byInsn.put(method.instructions.get(i), frames[i]);
        return byInsn;
    }

    /** Turns {@code new T; dup; <arguments>; invokespecial T.<init>} into {@code <arguments>; invokestatic factory}. */
    private static boolean replaceConstructor(MethodNode method, MethodInsnNode init, OldShapeRows.Row row,
            Map<AbstractInsnNode, Frame<SourceValue>> frames) {
        Frame<SourceValue> atInit = frames.get(init);
        if (atInit == null) return false;
        int receiverSlot = atInit.getStackSize() - Type.getArgumentTypes(init.desc).length - 1;
        if (receiverSlot < 0) return false;
        AbstractInsnNode dup = only(atInit.getStack(receiverSlot));
        if (dup == null || dup.getOpcode() != Opcodes.DUP) return false;
        AbstractInsnNode created = dup.getPrevious();
        if (!(created instanceof TypeInsnNode type) || type.getOpcode() != Opcodes.NEW || !type.desc.equals(init.owner)) return false;
        // Only straight-line arguments qualify: a stack map frame between the two would name the object that is no longer created.
        Set<LabelNode> targets = branchTargets(method);
        for (AbstractInsnNode between = dup.getNext(); between != init; between = between.getNext()) {
            if (between == null || between instanceof FrameNode || between instanceof JumpInsnNode
                    || between instanceof TableSwitchInsnNode || between instanceof LookupSwitchInsnNode
                    || between.getOpcode() == Opcodes.ATHROW || between instanceof LabelNode label && targets.contains(label)) {
                return false;
            }
        }
        method.instructions.remove(created);
        method.instructions.remove(dup);
        method.instructions.set(init, new MethodInsnNode(Opcodes.INVOKESTATIC, row.builtinOwner(), row.builtinName(),
                row.builtinDesc(), false));
        return true;
    }

    private static AbstractInsnNode only(SourceValue value) {
        return value == null || value.insns.size() != 1 ? null : value.insns.iterator().next();
    }

    /** Labels a jump, a switch or an exception handler range refers to. */
    private static Set<LabelNode> branchTargets(MethodNode method) {
        Set<LabelNode> targets = new HashSet<>();
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof JumpInsnNode jump) targets.add(jump.label);
            if (insn instanceof TableSwitchInsnNode table) {
                targets.add(table.dflt);
                targets.addAll(table.labels);
            }
            if (insn instanceof LookupSwitchInsnNode lookup) {
                targets.add(lookup.dflt);
                targets.addAll(lookup.labels);
            }
        }
        for (TryCatchBlockNode handler : method.tryCatchBlocks) {
            targets.add(handler.start);
            targets.add(handler.end);
            targets.add(handler.handler);
        }
        return targets;
    }

    private static boolean isClassFile(Path file) {
        String path = file.toString().replace('\\', '/');
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && isClassEntry(path);
    }

    private static boolean isClassEntry(String name) {
        return name.endsWith(".class") && !name.startsWith("META-INF/") && !name.contains("/META-INF/");
    }

    private static String className(String entry) {
        return entry.substring(0, entry.length() - ".class".length());
    }

    private static void deleteQuietly(Path file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // The jar itself was never replaced.
        }
    }

    /** What the host has, as the mod's own classes and Retromod's index of the game jar answer it. */
    static final class HostIndex {

        /** One class's members and supertypes; {@code absent} when the host has no such game class. */
        record Shape(boolean absent, boolean isFinal, List<String> supertypes, Set<String> methods, Set<String> fields) {
            static final Shape ABSENT = new Shape(true, false, List.of(), Set.of(), Set.of());
        }

        private final Function<String, Shape> reader;
        private final Map<String, Shape> shapes = new HashMap<>();

        HostIndex(Function<String, Shape> reader) {
            this.reader = reader;
        }

        /** The index for one mod on {@code hostLoader}'s game, or null when Retromod has no index that can answer for it. */
        static HostIndex of(RetromodTransformer t, Function<String, byte[]> jarClasses, String hostLoader) {
            return of(t.getFuzzyResolver(), jarClasses, hostLoader);
        }

        /** The mod's own classes first, then the indexed game jar, then any other class Retromod can read. */
        static HostIndex of(FuzzyMethodResolver game, Function<String, byte[]> jarClasses, String hostLoader) {
            if (game == null || !game.isIndexed()) return null;
            // Forge and NeoForge patch the game's classes, so only their patched jar proves the host lacks a member.
            if (!showsLoaderPatches(game, hostLoader)) {
                noteVanillaIndex(hostLoader);
                return null;
            }
            return over(jarClasses, name -> {
                if (game.hasClass(name)) return shapeOf(game, name);
                // The index holds every class of the game jar, so a game class it lacks is gone from this host.
                if (name.startsWith("net/minecraft/")) return Shape.ABSENT;
                ClassNode other = ClassResourceInspector.read(name);
                return other == null ? null : shapeOf(other);
            });
        }

        /** Whether {@code game} was indexed from the jar {@code hostLoader} runs: its patched jar on Forge and NeoForge. */
        static boolean showsLoaderPatches(FuzzyMethodResolver game, String hostLoader) {
            String patchPackage = switch (hostLoader) {
                case "forge" -> "net/minecraftforge/";
                case "neoforge" -> "net/neoforged/";
                default -> null;
            };
            if (patchPackage == null) return true;
            // Both loaders put their extension interface on Item; a vanilla jar's Item has none.
            return game.directSupertypes("net/minecraft/world/item/Item").stream().anyMatch(type -> type.startsWith(patchPackage));
        }

        private static void noteVanillaIndex(String hostLoader) {
            if (!VANILLA_INDEX_NOTED.compareAndSet(false, true)) return;
            LOGGER.info("Retromod leaves old 26.1 references that this {} host lacks as they are: the indexed game jar is not "
                    + "the loader's patched one, so it cannot show what the loader adds. Offline, pass the loader's patched "
                    + "client as --mc-jar.", hostLoader);
        }

        /** The mod's own classes, then whatever {@code host} answers. */
        static HostIndex over(Function<String, byte[]> jarClasses, Function<String, Shape> host) {
            return new HostIndex(name -> {
                byte[] own = jarClasses.apply(name);
                return own != null ? shapeOf(readStructure(own)) : host.apply(name);
            });
        }

        private Shape shape(String name) {
            if (!shapes.containsKey(name)) shapes.put(name, reader.apply(name));
            return shapes.get(name);
        }

        boolean isFinal(String name) {
            Shape shape = shape(name);
            return shape != null && shape.isFinal();
        }

        /** The row for a reference the host lacks, looked up on its owner, then each supertype; null when it links or cannot be read. */
        OldShapeRows.Row missingRow(OldShapeRows.Kind kind, String owner, String name, String desc, OldShapeRows rows) {
            boolean field = kind == OldShapeRows.Kind.GET || kind == OldShapeRows.Kind.PUT || kind == OldShapeRows.Kind.GETSTATIC;
            String member = name + (field ? ":" : "") + desc;
            List<String> visited = new ArrayList<>();
            // Constructors belong to their exact class; every other member is looked up through all supertypes.
            ArrayDeque<String> work = new ArrayDeque<>(List.of(owner));
            Set<String> seen = new HashSet<>();
            while (!work.isEmpty()) {
                String type = work.poll();
                if (!seen.add(type)) continue;
                Shape shape = shape(type);
                // A class this index cannot read might still have the member, so such a reference is never relinked.
                if (shape == null || shape.absent() && !type.equals(owner)) return null;
                visited.add(type);
                if ((field ? shape.fields() : shape.methods()).contains(member)) return null;
                if (kind != OldShapeRows.Kind.NEW) work.addAll(shape.supertypes());
            }
            for (String type : visited) {
                OldShapeRows.Row row = rows.find(kind, type, name, desc);
                if (row != null) return row;
            }
            return null;
        }

        private static ClassNode readStructure(byte[] bytes) {
            ClassNode node = new ClassNode();
            new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }

        static Shape shapeOf(ClassNode node) {
            List<String> supertypes = new ArrayList<>();
            if (node.superName != null) supertypes.add(node.superName);
            supertypes.addAll(node.interfaces);
            Set<String> methods = new HashSet<>();
            for (MethodNode method : node.methods) methods.add(method.name + method.desc);
            Set<String> fields = new HashSet<>();
            for (FieldNode field : node.fields) fields.add(field.name + ":" + field.desc);
            return new Shape(false, (node.access & Opcodes.ACC_FINAL) != 0, supertypes, methods, fields);
        }

        private static Shape shapeOf(FuzzyMethodResolver game, String name) {
            Set<String> methods = new HashSet<>();
            for (FuzzyMethodResolver.MethodInfo method : game.getDeclaredMethods(name)) methods.add(method.name() + method.descriptor());
            for (FuzzyMethodResolver.MethodInfo constructor : game.getConstructors(name)) methods.add("<init>" + constructor.descriptor());
            Set<String> fields = new HashSet<>();
            for (FuzzyMethodResolver.FieldInfo field : game.getDeclaredFields(name)) fields.add(field.name() + ":" + field.descriptor());
            int access = game.classAccess(name);
            return new Shape(false, access != -1 && (access & Opcodes.ACC_FINAL) != 0, game.directSupertypes(name), methods, fields);
        }
    }
}
