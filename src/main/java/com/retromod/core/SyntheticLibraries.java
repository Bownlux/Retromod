/*
 * Retromod - lets a translated jar reuse the stand-in classes of the libraries it builds on.
 * Copyright (c) 2026 Bownlux. MIT License.
 */
package com.retromod.core;

import com.retromod.shim.forge.ServerClientStandIns;
import com.retromod.util.ZipSecurity;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Translated jars that a jar being translated may link against.
 *
 * <p>{@link SyntheticEmbedder} gives each translated jar its own copy of every stand-in class it
 * uses, in a package named after that jar. A library's members then carry the library's copy in
 * their descriptors, while an addon built on the library calls them with its own copy. The two
 * never match, so the addon fails with {@code NoSuchMethodError} although both jars translated
 * cleanly: a 1.12 addon passing its {@code Material} to a core mod's block constructor did.
 *
 * <p>An addon therefore reuses the library's copy of each stand-in that crosses into the library:
 * one named by a library member the addon uses or overrides, or one a library class it extends is
 * built on. Every class that copy links to comes along. Everything else stays the addon's own,
 * including each core mod's 1.12 lifecycle classes, which every {@code @Mod} class names but no
 * addon calls. A copy is not reused when an addon class left behind in the same package uses one
 * of its package-private or protected members, because the two would no longer share a package.
 *
 * <p>An addon can hand one stand-in to two libraries that each took their own copy. It then keeps
 * one copy and converts the value where it calls or overrides the other library, through small
 * adapters of its own (see {@code StandInAdapters}). No library changes for it. The link file
 * lists each such library copy as {@code crosses <copy>}, so the addon goes stale when one moves
 * or a new one appears.
 *
 * <p>The copies a jar reuses are listed in {@link #LINKS_ENTRY}, so a cache can tell when they
 * are gone or when a library arrived after the jar was translated. A copy it takes from a jar it
 * bundles is listed as {@code bundled <copy>}, so an addon calling it can take the same copy.
 * A library mod the jar declares as required that no indexed jar held is listed as
 * {@code unread <mod id>}, so the jar goes stale once one arrives and its mixin check can read it.
 * Libraries must be translated before the jars that use them; {@link #librariesFirst} orders a
 * batch by class references, because 1.12 metadata usually declares no dependencies at all.
 */
public final class SyntheticLibraries {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    /** Lists, one per line, the stand-in copies a translated jar reuses from other jars. */
    public static final String LINKS_ENTRY = "META-INF/retromod-synthetic-links.txt";
    /** Marks a link line naming a library's copy the jar hands a stand-in to while it uses another copy. */
    static final String CROSSES = "crosses ";
    /** Marks a link line naming a copy that a jar this jar bundles holds, which this jar's classes use. */
    static final String BUNDLED = "bundled ";
    /** Marks a link line naming a required library mod that no indexed jar held when this jar was translated. */
    static final String UNREAD = "unread ";
    private static final int MAX_BUNDLE_DEPTH = 4;

    /** A library the jar hands a stand-in to that took another copy: its classes, the stand-in and its copy. */
    record OtherCopy(Set<String> libraryClasses, String standIn, String copy) {}

    /** No libraries: every jar keeps its own copies, as before libraries were indexed. */
    public static final SyntheticLibraries NONE = new SyntheticLibraries(true);

    private static final int MAX_ARCHIVE_ENTRIES = 100_000;
    private static final long MAX_LINKS_BYTES = 1024 * 1024;
    private static final int MAX_GROUP = 4096;
    private static final int MAX_HIERARCHY_DEPTH = 64;

    private final boolean frozen;
    private final List<Library> libraries = new ArrayList<>();
    /** The library that defines each class. A jar added later wins, as an updated library should. */
    private final Map<String, Library> classOwners = new HashMap<>();
    /** The library that physically holds each relocated stand-in. */
    private final Map<String, Library> copyOwners = new HashMap<>();

    private SyntheticLibraries(boolean frozen) {
        this.frozen = frozen;
    }

    /** An empty index to fill with {@link #add} while a batch is translated. */
    public static SyntheticLibraries create() {
        return new SyntheticLibraries(false);
    }

    /**
     * Every jar in a folder such as {@code mods/}, as libraries for the jars translated into it.
     * Jars that were never translated hold no stand-ins and only make their classes known.
     */
    public static SyntheticLibraries ofFolder(Path folder) {
        SyntheticLibraries libraries = create();
        if (folder == null || !Files.isDirectory(folder)) return libraries;
        try (var jars = Files.list(folder)) {
            jars.filter(jar -> jar.getFileName().toString().endsWith(".jar"))
                    .filter(jar -> Files.isRegularFile(jar, LinkOption.NOFOLLOW_LINKS))
                    .sorted()
                    .forEach(libraries::add);
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not list {} for libraries: {}", folder, e.toString());
        }
        return libraries;
    }

    /**
     * Indexes a translated jar. Only its entry names and link list are read now; its classes are
     * read when a later jar links to it. A jar that cannot be read is left out.
     */
    public synchronized void add(Path translatedJar) {
        if (frozen || translatedJar == null) return;
        try {
            index(Library.read(translatedJar));
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not index {} as a library: {}", translatedJar.getFileName(), e.toString());
        }
    }

    private void index(Library library) {
        libraries.add(library);
        for (String className : library.classes) classOwners.put(className, library);
        for (String relocated : library.copies) copyOwners.put(relocated, library);
        // A bundled copy stays with the jar that holds it, not a later jar (such as an old translation) that only lists it.
        for (String relocated : library.bundled) copyOwners.putIfAbsent(relocated, library);
    }

    /** A new index of this one's jars, then {@code later}'s, whose classes and copies win where both have one. */
    public SyntheticLibraries plus(SyntheticLibraries later) {
        SyntheticLibraries combined = create();
        for (SyntheticLibraries source : List.of(this, later)) {
            synchronized (source) {
                for (Library library : source.libraries) combined.index(library);
            }
        }
        return combined;
    }

    /** True when no jar has been indexed, so no stand-in can be reused. */
    public synchronized boolean isEmpty() {
        return libraries.isEmpty();
    }

    /**
     * The stand-ins a jar should take from its libraries instead of embedding its own copies.
     *
     * @param jarClasses   the jar's own classes, naming stand-ins by their registered names
     * @param wanted       registered stand-in names the jar references
     * @param localStandIn bytes of a stand-in the jar would embed itself, by registered name
     * @return stand-in name to the relocated name in a library, closed over what those copies use
     */
    synchronized Map<String, String> borrowable(Map<String, byte[]> jarClasses, Set<String> wanted,
            Function<String, byte[]> localStandIn) {
        if (libraries.isEmpty() || wanted.isEmpty() || jarClasses.isEmpty()) return Map.of();
        return borrowFrom(crossings(jarClasses, wanted), wanted, localStandIn);
    }

    /** The stand-ins a jar hands to each library it links to, in index order, read once per jar. */
    private Map<Library, Set<String>> crossings(Map<String, byte[]> jarClasses, Set<String> wanted) {
        Map<Library, Set<String>> crossings = new LinkedHashMap<>();
        for (Library library : linkedLibraries(jarClasses)) {
            Set<String> crossing = crossingStandIns(jarClasses, library, wanted);
            if (!crossing.isEmpty()) crossings.put(library, crossing);
        }
        return crossings;
    }

    /** The copies a jar borrows, given what it hands to each library. */
    private Map<String, String> borrowFrom(Map<Library, Set<String>> crossings, Set<String> wanted,
            Function<String, byte[]> localStandIn) {
        // Each stand-in's copies by name, so the jar picks the same one whatever order the index has.
        Map<String, TreeMap<String, Library>> offers = new TreeMap<>();
        crossings.forEach((library, crossing) -> {
            for (String standIn : crossing) {
                String copy = library.provided.get(standIn);
                if (copy != null) offers.computeIfAbsent(standIn, any -> new TreeMap<>()).putIfAbsent(copy, library);
            }
        });
        Map<String, String> borrowed = new TreeMap<>();
        Map<String, ClassNode> copies = new HashMap<>();
        for (Map.Entry<String, TreeMap<String, Library>> offer : offers.entrySet()) {
            String standIn = offer.getKey();
            if (borrowed.containsKey(standIn)) continue;
            for (Library library : offer.getValue().values()) {
                Map<String, String> group = borrowedGroup(standIn, library, wanted, borrowed,
                        localStandIn, copies);
                if (group != null) {
                    borrowed.putAll(group);
                    break;
                }
                LOGGER.debug("Keeping a local copy of {}: the copy in {} cannot be linked whole",
                        standIn, library.jar.getFileName());
            }
        }
        return borrowed;
    }

    /** The libraries a jar hands a stand-in to whose copy differs from the one in {@code jarCopies}. */
    synchronized List<OtherCopy> otherCopies(Map<String, byte[]> jarClasses, Set<String> wanted,
            Map<String, String> jarCopies) {
        if (libraries.isEmpty() || wanted.isEmpty() || jarClasses.isEmpty()) return List.of();
        return othersFrom(crossings(jarClasses, wanted), jarCopies);
    }

    private static List<OtherCopy> othersFrom(Map<Library, Set<String>> crossings, Map<String, String> jarCopies) {
        List<OtherCopy> others = new ArrayList<>();
        crossings.forEach((library, crossing) -> {
            for (String standIn : crossing) {
                String copy = library.provided.get(standIn);
                if (copy != null && !copy.equals(jarCopies.get(standIn))) {
                    others.add(new OtherCopy(library.classes, standIn, copy));
                }
            }
        });
        return others;
    }

    /** Whether an indexed jar holds the relocated class {@code relocated}. */
    synchronized boolean holdsCopy(String relocated) {
        return copyOwners.containsKey(relocated);
    }

    /** The bytes of a relocated class some indexed jar holds, or null. */
    synchronized byte[] heldCopyBytes(String relocated) {
        return copyBytes(relocated);
    }

    /**
     * Whether a translated jar should be translated again against the libraries indexed now: a
     * copy it reuses or converts to is gone, it holds its own copy of a stand-in it would now take
     * from a library, that library's copy moved, it hands a stand-in to a library whose copy it
     * does not convert to yet, a top-level jar now replaces a jar it bundles and took a copy from,
     * or a required library mod it was translated without is now indexed.
     */
    public synchronized boolean isStale(Path translatedJar) {
        if (frozen || translatedJar == null) return false;
        try {
            Library self = Library.read(translatedJar);
            if (anyIndexed(self.unread)) return true;
            for (String relocated : self.borrowed.values()) {
                if (!copyOwners.containsKey(relocated)) return true;
            }
            for (String relocated : self.crossed) {
                if (!copyOwners.containsKey(relocated)) return true;
            }
            if (self.provided.isEmpty()) return false;
            if (self.bundled.isEmpty()) return !libraries.isEmpty() && linksMoved(self, BundledJars.NONE);
            // A jar that took copies from the jars it bundles is linked with them under this index, as the embed linked it.
            try (ZipFile zip = new ZipFile(translatedJar.toFile()); BundledJars bundled = BundledJars.inJar(zip)) {
                return bundled.under(this).linksMoved(self, bundled);
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not check the links of {}: {}", translatedJar.getFileName(), e.toString());
            return false;
        }
    }

    /** Whether an indexed jar now names a required library mod {@code translatedJar} was translated without. */
    public synchronized boolean requiredLibraryArrived(Path translatedJar) {
        if (frozen || translatedJar == null) return false;
        // Only the jar's link file is read, so a check of every translated jar is cheap.
        return anyIndexed(unreadLibraries(translatedJar));
    }

    /** The required library mods {@code translatedJar}'s link file names as unread; none when it cannot be read. */
    public static Set<String> unreadLibraries(Path translatedJar) {
        Set<String> unread = new TreeSet<>();
        if (translatedJar == null) return unread;
        try (ZipFile zip = new ZipFile(translatedJar.toFile())) {
            readLinks(zip, line -> {
                if (line.startsWith(UNREAD)) addUnread(unread, line);
            });
        } catch (IOException | RuntimeException e) {
            LOGGER.debug("Could not read the links of {}: {}", translatedJar.getFileName(), e.toString());
        }
        return unread;
    }

    // A jar translated without one of these read none of its classes, so one arriving can change its translation.
    private boolean anyIndexed(Set<String> unread) {
        for (String modId : unread) {
            if (providesMod(modId)) return true;
        }
        return false;
    }

    /** Rewrites the unread lines of an extracted jar's link file to name exactly {@code unread}, keeping its other lines. */
    public static void recordUnreadLibraries(Path modDir, java.util.Collection<String> unread) throws IOException {
        Path links = ZipSecurity.safeResolve(modDir, LINKS_ENTRY);
        byte[] existing = null;
        if (Files.isRegularFile(links, LinkOption.NOFOLLOW_LINKS)) {
            try (InputStream in = Files.newInputStream(links)) {
                existing = ZipSecurity.safeReadAllBytes(in, MAX_LINKS_BYTES);
            } catch (IOException tooLarge) {
                // A link file no reader accepts is replaced by this translation's own lines.
                existing = new byte[0];
            }
        }
        byte[] updated = withUnread(existing, unread);
        if (updated == existing) return;
        if (updated == null) {
            Files.delete(links);
            return;
        }
        Files.createDirectories(links.getParent());
        Files.write(links, updated);
    }

    /** A link file with its unread lines replaced by {@code unread}; {@code links} when neither names any, null when it empties. */
    static byte[] withUnread(byte[] links, java.util.Collection<String> unread) {
        StringBuilder kept = new StringBuilder();
        boolean hadUnread = false;
        if (links != null) {
            for (String line : new String(links, StandardCharsets.UTF_8).split("\n")) {
                // A jar translated again, or one that shipped a link file, must not keep another translation's list.
                if (line.trim().startsWith(UNREAD)) {
                    hadUnread = true;
                } else if (!line.isBlank()) {
                    kept.append(line).append('\n');
                }
            }
        }
        // A jar that names none and had none keeps its file as it was, or has none.
        if (!hadUnread && unread.isEmpty()) return links;
        for (String modId : new TreeSet<>(unread)) {
            // An id with a line break or other odd characters would read back as other lines, so it is left out.
            if (DeclaredMods.isPlainId(modId)) kept.append(UNREAD).append(modId).append('\n');
        }
        return kept.length() == 0 ? null : kept.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Whether linking {@code self} against this index would take other copies, or cross to a copy it does not convert to. */
    private synchronized boolean linksMoved(Library self, BundledJars bundled) throws IOException {
        Map<String, byte[]> classes = self.ownClassesWithoutRelocation();
        // The crossings are worked out once and serve every check below.
        Map<Library, Set<String>> crossings = crossings(classes, self.provided.keySet());
        if (crossings.isEmpty() && self.bundled.isEmpty()) return false;

        Map<String, String> ownCopies = new HashMap<>();
        for (String relocated : self.copies) ownCopies.put(standInOf(relocated), relocated);
        Function<String, byte[]> localStandIn = standIn -> {
            String relocated = ownCopies.get(standIn);
            if (relocated == null) return null;
            try {
                byte[] bytes = self.read(relocated + ".class");
                return bytes == null ? null : withoutRelocation(bytes);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        };
        Map<String, String> now = borrowFrom(crossings, self.provided.keySet(), localStandIn);
        for (Map.Entry<String, String> link : now.entrySet()) {
            if (ownCopies.containsKey(link.getKey())) return true;
            String had = self.borrowed.get(link.getKey());
            if (had != null && !had.equals(link.getValue())) return true;
        }
        // A copy taken from a bundled jar stays only while the jar would take it now; a top-level copy of that jar replaces it.
        for (String relocated : self.bundled) {
            if (!relocated.equals(now.get(standInOf(relocated)))) return true;
        }
        // Every outside copy the jar was translated against is listed, so a new one means stale.
        for (OtherCopy other : othersFrom(crossings, self.provided)) {
            if (!self.crossed.contains(other.copy()) && !bundled.holdsCopy(other.copy())) return true;
        }
        return false;
    }

    /** Whether an indexed library has a class file for {@code internalName}, read from its entry names alone. */
    public synchronized boolean defines(String internalName) {
        return classOwners.containsKey(internalName);
    }

    /** The mod ids of the library that defines {@code internalName}, or none when no library defines it. */
    synchronized Set<String> modIdsDefining(String internalName) {
        Library library = classOwners.get(internalName);
        return library == null ? Set.of() : library.modIds;
    }

    /** Whether an indexed jar names {@code modId} as its own or provides it. */
    synchronized boolean providesMod(String modId) {
        for (Library library : libraries) {
            if (library.modIds.contains(modId)) return true;
        }
        return false;
    }

    /** Whether this is {@link #NONE}, which stands for a path that indexes no libraries at all. */
    boolean indexesNothing() {
        return frozen;
    }

    /** A class defined by an indexed library, or null when no library defines it. */
    public synchronized byte[] classBytes(String internalName) {
        Library library = classOwners.get(internalName);
        if (library == null) return null;
        try {
            return library.read(internalName + ".class");
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * The libraries {@code jar}'s own classes reference or that hold a library mod its metadata
     * requires, each as its file name and the SHA-256 of its translated file, or empty when there
     * are none. A translation that read those libraries stays valid only while they are the same files.
     */
    public synchronized String fingerprint(Path jar) throws IOException {
        if (frozen || libraries.isEmpty() || jar == null) return "";
        Map<String, byte[]> classes = new HashMap<>();
        Library.read(jar).forEachOwnClass(classes::put);
        Set<Library> referenced = new HashSet<>(linkedLibraries(classes));
        // The mixin link check reads a required library mod even where no class constant names it.
        Set<String> required = DeclaredMods.ofJar(jar).required();
        StringBuilder out = new StringBuilder();
        for (Library library : libraries) {
            if (!referenced.contains(library) && Collections.disjoint(library.modIds, required)) continue;
            if (out.length() > 0) out.append(',');
            // Only plain characters, so the value can sit in a manifest and compare exactly.
            out.append(library.jar.getFileName().toString().replaceAll("[^A-Za-z0-9._+-]", "_"))
                    .append('=').append(sha256(library.jar));
        }
        return out.toString();
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            for (int read; (read = in.read(buffer)) != -1; ) digest.update(buffer, 0, read);
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is not available", e);
        }
    }

    /**
     * Orders jars so each comes after the jars whose classes it references, keeping the given
     * order otherwise. A cycle is broken where the given order meets it. A jar that cannot be read
     * keeps its place.
     */
    public static <T> List<T> librariesFirst(List<T> jars, Function<T, Path> pathOf) {
        if (jars == null || jars.size() < 2) return jars;
        List<Set<String>> defined = new ArrayList<>();
        List<Set<String>> referenced = new ArrayList<>();
        for (T jar : jars) {
            Set<String> classes = new HashSet<>();
            Set<String> references = new HashSet<>();
            try {
                Library library = Library.read(pathOf.apply(jar));
                classes.addAll(library.classes);
                library.forEachOwnClass((name, bytes) -> references.addAll(constantPoolClasses(bytes)));
            } catch (IOException | RuntimeException e) {
                LOGGER.debug("Could not read {} to order it: {}", jar, e.toString());
            }
            defined.add(classes);
            referenced.add(references);
        }
        List<T> ordered = new ArrayList<>(jars.size());
        boolean[] placed = new boolean[jars.size()];
        boolean[] visiting = new boolean[jars.size()];
        for (int i = 0; i < jars.size(); i++) {
            place(i, jars, defined, referenced, placed, visiting, ordered);
        }
        return ordered;
    }

    private static <T> void place(int index, List<T> jars, List<Set<String>> defined,
            List<Set<String>> referenced, boolean[] placed, boolean[] visiting, List<T> ordered) {
        if (placed[index] || visiting[index]) return;
        visiting[index] = true;
        for (int other = 0; other < jars.size(); other++) {
            if (other != index && !Collections.disjoint(referenced.get(index), defined.get(other))) {
                place(other, jars, defined, referenced, placed, visiting, ordered);
            }
        }
        visiting[index] = false;
        placed[index] = true;
        ordered.add(jars.get(index));
    }

    /** The libraries defining a class the jar references, in the order they were indexed. */
    private List<Library> linkedLibraries(Map<String, byte[]> jarClasses) {
        Set<Library> linked = new HashSet<>();
        for (byte[] bytes : jarClasses.values()) {
            for (String reference : constantPoolClasses(bytes)) {
                if (jarClasses.containsKey(reference)) continue;
                Library owner = classOwners.get(reference);
                if (owner != null) linked.add(owner);
            }
        }
        List<Library> ordered = new ArrayList<>();
        for (Library library : libraries) {
            if (linked.contains(library)) ordered.add(library);
        }
        return ordered;
    }

    /**
     * Stand-ins that cross between the jar and one library: named by a member the jar uses on a
     * library class, or on its own class built on one; named by a method such a class declares,
     * which may override a library method; a supertype of a library class the jar extends; or named
     * by the generic signature of a library class the jar uses or extends, or of a member it uses.
     */
    private Set<String> crossingStandIns(Map<String, byte[]> jarClasses, Library library,
            Set<String> wanted) {
        Map<String, List<String>> supertypes = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : jarClasses.entrySet()) {
            ClassReader reader = new ClassReader(entry.getValue());
            List<String> types = new ArrayList<>();
            if (reader.getSuperName() != null) types.add(reader.getSuperName());
            types.addAll(List.of(reader.getInterfaces()));
            supertypes.put(entry.getKey(), types);
        }
        Set<String> builtOnLibrary = new HashSet<>();
        Set<String> libraryAncestors = new TreeSet<>();
        for (String className : jarClasses.keySet()) {
            Set<String> reached = libraryTypesAbove(className, supertypes, library);
            if (!reached.isEmpty()) {
                builtOnLibrary.add(className);
                libraryAncestors.addAll(reached);
            }
        }

        Set<String> crossing = new TreeSet<>();
        Function<String, Boolean> crosses = owner ->
                library.classes.contains(owner) || builtOnLibrary.contains(owner);
        // Library classes the jar names, with the members it uses on each, for their generic signatures.
        Map<String, Set<String>> usedMembers = new TreeMap<>();
        for (String ancestor : libraryAncestors) usedMembers.put(ancestor, new HashSet<>());
        for (Map.Entry<String, byte[]> entry : jarClasses.entrySet()) {
            boolean onLibrary = builtOnLibrary.contains(entry.getKey());
            new ClassReader(entry.getValue()).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor,
                        String signature, String[] exceptions) {
                    boolean mayOverride = onLibrary && !name.startsWith("<")
                            && (access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == 0;
                    if (mayOverride) addTypes(descriptor, wanted, crossing);
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitFieldInsn(int opcode, String owner, String fieldName,
                                String fieldDescriptor) {
                            if (crosses.apply(owner)) addTypes(fieldDescriptor, wanted, crossing);
                            noteUse(owner, fieldName + fieldDescriptor);
                        }

                        @Override
                        public void visitMethodInsn(int opcode, String owner, String methodName,
                                String methodDescriptor, boolean isInterface) {
                            if (crosses.apply(owner)) addTypes(methodDescriptor, wanted, crossing);
                            noteUse(owner, methodName + methodDescriptor);
                        }

                        @Override
                        public void visitInvokeDynamicInsn(String indyName, String indyDescriptor,
                                Handle bootstrap, Object... arguments) {
                            for (Object argument : arguments) {
                                if (argument instanceof Handle handle && crosses.apply(handle.getOwner())) {
                                    addTypes(handle.getDesc(), wanted, crossing);
                                    noteUse(handle.getOwner(), handle.getName() + handle.getDesc());
                                }
                            }
                        }

                        private void noteUse(String owner, String member) {
                            if (library.classes.contains(owner)) {
                                usedMembers.computeIfAbsent(owner, any -> new HashSet<>()).add(member);
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }

        // An erased descriptor can name only Object where the library's generic signature names a
        // stand-in: an event built on Event<BlockColor, Block> takes register(Object, Object[]).
        usedMembers.forEach((type, members) -> addSignatureTypes(library, type, members, wanted, crossing));

        // A class built on a library class is also an instance of whatever that class extends.
        ArrayDeque<String> pending = new ArrayDeque<>(libraryAncestors);
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty() && seen.size() < MAX_HIERARCHY_DEPTH * 4) {
            String type = pending.poll();
            if (!seen.add(type)) continue;
            byte[] bytes = classBytesOf(library, type);
            if (bytes == null) continue;
            ClassReader reader = new ClassReader(withoutRelocation(bytes));
            List<String> parents = new ArrayList<>(List.of(reader.getInterfaces()));
            if (reader.getSuperName() != null) parents.add(reader.getSuperName());
            for (String parent : parents) {
                if (wanted.contains(parent)) crossing.add(parent);
                if (library.classes.contains(parent)) pending.add(parent);
            }
        }
        return crossing;
    }

    /**
     * Adds the stand-ins named by the generic signatures of a library class and its library
     * supertypes, and of the members the jar uses on it, wherever in that chain they are declared.
     */
    private static void addSignatureTypes(Library library, String type, Set<String> members,
            Set<String> wanted, Set<String> into) {
        ArrayDeque<String> pending = new ArrayDeque<>(List.of(type));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty() && seen.size() < MAX_HIERARCHY_DEPTH) {
            String current = pending.poll();
            if (!seen.add(current)) continue;
            byte[] bytes = classBytesOf(library, current);
            if (bytes == null) continue;
            // Read under the registered names, which is how the wanted stand-ins are named.
            new ClassReader(withoutRelocation(bytes)).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, String signature, String superName,
                        String[] interfaces) {
                    if (signature != null) signatureTypes(signature, wanted, into);
                    if (superName != null && library.classes.contains(superName)) pending.add(superName);
                    for (String parent : interfaces) {
                        if (library.classes.contains(parent)) pending.add(parent);
                    }
                }

                @Override
                public FieldVisitor visitField(int access, String name, String descriptor,
                        String signature, Object value) {
                    if (signature != null && members.contains(name + descriptor)) {
                        signatureTypes(signature, wanted, into);
                    }
                    return null;
                }

                @Override
                public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                        String[] exceptions) {
                    if (signature != null && members.contains(name + descriptor)) {
                        signatureTypes(signature, wanted, into);
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
    }

    /** Adds every wanted stand-in a generic signature names, type arguments and bounds included. */
    private static void signatureTypes(String signature, Set<String> wanted, Set<String> into) {
        try {
            new SignatureReader(signature).accept(new SignatureVisitor(Opcodes.ASM9) {
                private String current;

                @Override
                public void visitClassType(String name) {
                    current = name;
                    if (wanted.contains(name)) into.add(name);
                }

                @Override
                public void visitInnerClassType(String name) {
                    current = current + "$" + name;
                    if (wanted.contains(current)) into.add(current);
                }
            });
        } catch (RuntimeException malformed) {
            // A signature ASM cannot read names nothing this check can use.
        }
    }

    /** The library classes directly above a jar class, through the jar's own classes. */
    private static Set<String> libraryTypesAbove(String className, Map<String, List<String>> supertypes,
            Library library) {
        Set<String> reached = new TreeSet<>();
        ArrayDeque<String> pending = new ArrayDeque<>(supertypes.getOrDefault(className, List.of()));
        Set<String> seen = new HashSet<>();
        while (!pending.isEmpty() && seen.size() < MAX_HIERARCHY_DEPTH) {
            String type = pending.poll();
            if (!seen.add(type)) continue;
            if (library.classes.contains(type)) {
                reached.add(type);
            } else if (supertypes.containsKey(type)) {
                pending.addAll(supertypes.get(type));
            }
        }
        return reached;
    }

    private static byte[] classBytesOf(Library library, String className) {
        try {
            return library.read(className + ".class");
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * A library's copy of a stand-in with everything it links to, plus any stand-in the jar would
     * otherwise keep in the same package that relies on package access to them. Null when the
     * library cannot supply all of it, so the jar keeps its own copy.
     */
    private Map<String, String> borrowedGroup(String standIn, Library library, Set<String> wanted,
            Map<String, String> borrowed, Function<String, byte[]> localStandIn,
            Map<String, ClassNode> copies) {
        String relocated = library.provided.get(standIn);
        Map<String, String> group = relocated == null ? null : copyClosure(relocated, copies);
        for (int round = 0; group != null && round < MAX_GROUP; round++) {
            String stranded = strandedLocal(group, wanted, borrowed, localStandIn, copies);
            if (stranded == null) break;
            String strandedCopy = library.provided.get(stranded);
            Map<String, String> more = strandedCopy == null ? null : copyClosure(strandedCopy, copies);
            if (more == null || conflicts(more, group)) return null;
            group.putAll(more);
        }
        if (group == null || conflicts(group, borrowed)) return null;
        // A generated base grows the constructors of each jar that extends it, so a library's copy
        // can lack ones the jar calls; then the jar keeps its own.
        if (lacksLocalMethods(group, localStandIn, copies)) return null;
        return group;
    }

    /** Whether a library copy in {@code group} lacks a method the jar's own copy of that stand-in declares. */
    private boolean lacksLocalMethods(Map<String, String> group, Function<String, byte[]> localStandIn,
            Map<String, ClassNode> copies) {
        for (Map.Entry<String, String> entry : group.entrySet()) {
            byte[] local = localStandIn.apply(entry.getKey());
            ClassNode copy = local == null ? null : copyNode(entry.getValue(), copies);
            if (copy == null) continue;
            Set<String> offered = new HashSet<>();
            for (MethodNode method : copy.methods) offered.add(method.name + withoutClientStandIns(method.desc));
            ClassNode own = new ClassNode();
            new ClassReader(local).accept(own, ClassReader.SKIP_CODE);
            for (MethodNode method : own.methods) {
                boolean visible = (method.access & Opcodes.ACC_PRIVATE) == 0;
                if (visible && !offered.contains(method.name + withoutClientStandIns(method.desc))) return true;
            }
        }
        return false;
    }

    /**
     * A stand-in the jar would keep that shares a package with a borrowed one and uses its
     * package-private or protected members, or overrides its package-private methods. Split
     * across two jars those accesses fail with {@code IllegalAccessError}.
     */
    private String strandedLocal(Map<String, String> group, Set<String> wanted,
            Map<String, String> borrowed, Function<String, byte[]> localStandIn,
            Map<String, ClassNode> copies) {
        for (String local : new TreeSet<>(wanted)) {
            if (group.containsKey(local) || borrowed.containsKey(local)) continue;
            String localPackage = packageOf(local);
            boolean sharesPackage = group.keySet().stream().anyMatch(s -> packageOf(s).equals(localPackage));
            if (!sharesPackage) continue;
            byte[] bytes = localStandIn.apply(local);
            if (bytes != null && reachesHiddenMembers(bytes, localPackage, group, copies)) return local;
        }
        return null;
    }

    private boolean reachesHiddenMembers(byte[] localBytes, String localPackage,
            Map<String, String> group, Map<String, ClassNode> copies) {
        Function<String, ClassNode> sameVisibilityScope = owner ->
                group.containsKey(owner) && packageOf(owner).equals(localPackage)
                        ? copyNode(group.get(owner), copies) : null;
        boolean[] hidden = {false};
        new ClassReader(localBytes).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public void visit(int version, int access, String name, String signature,
                    String superName, String[] interfaces) {
                List<String> parents = new ArrayList<>();
                if (superName != null) parents.add(superName);
                if (interfaces != null) parents.addAll(List.of(interfaces));
                for (String parent : parents) {
                    ClassNode node = sameVisibilityScope.apply(parent);
                    if (node != null && (!isPublic(node.access) || hasPackagePrivateMethod(node))) {
                        hidden[0] = true;
                    }
                }
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitTypeInsn(int opcode, String type) {
                        checkClass(type);
                    }

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String fieldName,
                            String fieldDescriptor) {
                        checkMember(owner, fieldName, fieldDescriptor, false);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String methodName,
                            String methodDescriptor, boolean isInterface) {
                        checkMember(owner, methodName, methodDescriptor, true);
                    }

                    @Override
                    public void visitLdcInsn(Object value) {
                        if (value instanceof Type type && type.getSort() == Type.OBJECT) {
                            checkClass(type.getInternalName());
                        }
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String indyName, String indyDescriptor,
                            Handle bootstrap, Object... arguments) {
                        for (Object argument : arguments) {
                            if (argument instanceof Handle handle) {
                                checkMember(handle.getOwner(), handle.getName(), handle.getDesc(),
                                        handle.getTag() >= Opcodes.H_INVOKEVIRTUAL);
                            }
                        }
                    }
                };
            }

            private void checkClass(String type) {
                ClassNode node = sameVisibilityScope.apply(type);
                if (node != null && !isPublic(node.access)) hidden[0] = true;
            }

            private void checkMember(String owner, String name, String descriptor, boolean method) {
                ClassNode node = sameVisibilityScope.apply(owner);
                if (node == null) return;
                if (!isPublic(node.access)) {
                    hidden[0] = true;
                    return;
                }
                Integer access = method ? methodAccess(node, name, descriptor)
                        : fieldAccess(node, name, descriptor);
                if (access != null && !isPublic(access)) hidden[0] = true;
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return hidden[0];
    }

    /**
     * A relocated copy and every relocated class it reaches, by stand-in name, read from the jars
     * that hold them. Null when one of them is not in any indexed jar, because a partial set would
     * mix two jars' copies of related classes.
     */
    private Map<String, String> copyClosure(String relocated, Map<String, ClassNode> copies) {
        Map<String, String> group = new LinkedHashMap<>();
        ArrayDeque<String> pending = new ArrayDeque<>(List.of(relocated));
        while (!pending.isEmpty()) {
            String next = pending.poll();
            String standIn = standInOf(next);
            if (standIn == null) return null;
            String previous = group.putIfAbsent(standIn, next);
            if (previous != null) {
                if (!previous.equals(next)) return null;
                continue;
            }
            if (group.size() > MAX_GROUP) return null;
            byte[] bytes = copyBytes(next);
            if (bytes == null) return null;
            for (String reference : SyntheticEmbedder.referencedClasses(bytes)) {
                // A library's client stand-ins stay its own; the borrowed copy still reaches them there.
                if (reference.startsWith(SyntheticEmbedder.PREFIX) && !isClientStandIn(reference)
                        && !group.containsValue(reference)) {
                    pending.add(reference);
                }
            }
        }
        return group;
    }

    private ClassNode copyNode(String relocated, Map<String, ClassNode> copies) {
        return copies.computeIfAbsent(relocated, name -> {
            byte[] bytes = copyBytes(name);
            if (bytes == null) return null;
            ClassNode node = new ClassNode();
            new ClassReader(withoutRelocation(bytes)).accept(node, ClassReader.SKIP_CODE);
            return node;
        });
    }

    private byte[] copyBytes(String relocated) {
        Library owner = copyOwners.get(relocated);
        if (owner == null) return null;
        try {
            return owner.read(relocated + ".class");
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static boolean conflicts(Map<String, String> group, Map<String, String> borrowed) {
        for (Map.Entry<String, String> entry : group.entrySet()) {
            String existing = borrowed.get(entry.getKey());
            if (existing != null && !existing.equals(entry.getValue())) return true;
        }
        return false;
    }

    private static boolean isPublic(int access) {
        return (access & Opcodes.ACC_PUBLIC) != 0;
    }

    private static boolean hasPackagePrivateMethod(ClassNode node) {
        int visibility = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE;
        return node.methods.stream().anyMatch(m -> (m.access & visibility) == 0
                && (m.access & Opcodes.ACC_STATIC) == 0 && !m.name.startsWith("<"));
    }

    private static Integer methodAccess(ClassNode node, String name, String descriptor) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(descriptor)) return method.access;
        }
        return null;
    }

    private static Integer fieldAccess(ClassNode node, String name, String descriptor) {
        for (FieldNode field : node.fields) {
            if (field.name.equals(name) && field.desc.equals(descriptor)) return field.access;
        }
        return null;
    }

    private static String packageOf(String internalName) {
        int slash = internalName.lastIndexOf('/');
        return slash < 0 ? "" : internalName.substring(0, slash);
    }

    /** Adds every wanted stand-in a field or method descriptor names. */
    private static void addTypes(String descriptor, Set<String> wanted, Set<String> into) {
        List<Type> types = new ArrayList<>();
        if (descriptor.startsWith("(")) {
            types.addAll(List.of(Type.getArgumentTypes(descriptor)));
            types.add(Type.getReturnType(descriptor));
        } else {
            types.add(Type.getType(descriptor));
        }
        for (Type type : types) {
            Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
            if (element.getSort() == Type.OBJECT && wanted.contains(element.getInternalName())) {
                into.add(element.getInternalName());
            }
        }
    }

    /** The registered stand-in name inside a relocated name, or null when it is not one. */
    static String standInOf(String relocated) {
        String inner = insideEmbeddedPackage(relocated);
        // A dedicated server's client stand-ins belong to one mod and are never shared.
        return inner == null || inner.startsWith(ServerClientStandIns.FOLDER) ? null : inner;
    }

    /**
     * A descriptor naming each client class itself instead of a jar's stand-in for it. A server's
     * library copy names its own stand-ins, while an addon's copy names the client class until its
     * stand-ins are added, or its own stand-ins after that.
     */
    static String withoutClientStandIns(String descriptor) {
        if (!descriptor.contains(ServerClientStandIns.FOLDER)) return descriptor;
        return CLIENT_STAND_IN_PREFIX.matcher(descriptor).replaceAll("");
    }

    private static final java.util.regex.Pattern CLIENT_STAND_IN_PREFIX = java.util.regex.Pattern.compile(
            java.util.regex.Pattern.quote(SyntheticEmbedder.PREFIX) + "[^/;]+/"
                    + java.util.regex.Pattern.quote(ServerClientStandIns.FOLDER));

    /** Whether a relocated name is one of a dedicated server's per-mod client stand-ins. */
    static boolean isClientStandIn(String relocated) {
        String inner = insideEmbeddedPackage(relocated);
        return inner != null && inner.startsWith(ServerClientStandIns.FOLDER);
    }

    /** The name after a jar's embedded package, or null when the name is not inside one. */
    private static String insideEmbeddedPackage(String relocated) {
        if (relocated == null || !relocated.startsWith(SyntheticEmbedder.PREFIX)) return null;
        String rest = relocated.substring(SyntheticEmbedder.PREFIX.length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash == rest.length() - 1) return null;
        return rest.substring(slash + 1);
    }

    /** A translated class with every relocated stand-in named by its registered name again. */
    static byte[] withoutRelocation(byte[] classBytes) {
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(classBytes).accept(new ClassRemapper(writer, new Remapper() {
            @Override
            public String map(String internalName) {
                String standIn = standInOf(internalName);
                return standIn == null ? internalName : standIn;
            }
        }), 0);
        return writer.toByteArray();
    }

    /** The link list a jar that reuses {@code borrowed} carries. */
    static byte[] linksFile(Map<String, String> borrowed) {
        return linksFile(borrowed, Set.of());
    }

    /** The link list of a jar that reuses {@code borrowed} and hands stand-ins to the copies {@code crossed}. */
    static byte[] linksFile(Map<String, String> borrowed, Set<String> crossed) {
        return linksFile(borrowed, crossed, Set.of());
    }

    /** The same, also naming the copies {@code bundled} that jars this one bundles hold. */
    static byte[] linksFile(Map<String, String> borrowed, Set<String> crossed, Set<String> bundled) {
        StringBuilder text = new StringBuilder();
        for (String relocated : new TreeSet<>(borrowed.values())) {
            text.append(relocated).append('\n');
        }
        for (String relocated : new TreeSet<>(crossed)) {
            text.append(CROSSES).append(relocated).append('\n');
        }
        for (String relocated : new TreeSet<>(bundled)) {
            text.append(BUNDLED).append(relocated).append('\n');
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Reads one trimmed line of a link file. */
    @FunctionalInterface
    private interface LinkLine {
        void accept(String line) throws IOException;
    }

    /** Hands each line of the jar's link file, trimmed, to {@code each}; a jar without one has none. */
    private static void readLinks(ZipFile zip, LinkLine each) throws IOException {
        ZipEntry links = zip.getEntry(LINKS_ENTRY);
        if (links == null || links.isDirectory()) return;
        try (InputStream in = zip.getInputStream(links)) {
            String text = new String(ZipSecurity.safeReadAllBytes(in, MAX_LINKS_BYTES), StandardCharsets.UTF_8);
            for (String line : text.split("\n")) each.accept(line.trim());
        }
    }

    /** Adds the mod id an {@code unread} line names. */
    private static void addUnread(Set<String> into, String line) {
        String modId = line.substring(UNREAD.length()).trim();
        if (!modId.isEmpty()) into.add(modId);
    }

    /** Class names in a class file's constant pool, element types for arrays. */
    private static Set<String> constantPoolClasses(byte[] classBytes) {
        Set<String> names = new HashSet<>();
        ClassReader reader;
        try {
            reader = new ClassReader(classBytes);
        } catch (RuntimeException e) {
            return names;
        }
        char[] buffer = new char[reader.getMaxStringLength()];
        for (int item = 1; item < reader.getItemCount(); item++) {
            int offset = reader.getItem(item);
            if (offset == 0 || reader.readByte(offset - 1) != 7) continue;
            String name = reader.readUTF8(offset, buffer);
            if (name == null) continue;
            int arrayEnd = name.lastIndexOf('[');
            if (arrayEnd >= 0) {
                if (name.length() < arrayEnd + 3 || name.charAt(arrayEnd + 1) != 'L') continue;
                name = name.substring(arrayEnd + 2, name.length() - 1);
            }
            names.add(name);
        }
        return names;
    }

    /** One translated jar, read lazily beyond its entry names. */
    private static final class Library {
        final Path jar;
        final Set<String> classes;
        /** Relocated stand-ins this jar holds. */
        final Set<String> copies;
        /** Stand-ins this jar reuses from other jars, to their relocated names. */
        final Map<String, String> borrowed;
        /** Every stand-in this jar links to, to the relocated name it uses. */
        final Map<String, String> provided;
        /** Library copies this jar hands stand-ins to while it uses other copies itself. */
        final Set<String> crossed;
        /** Copies held by jars this jar bundles that its own classes use, which travel inside this jar. */
        final Set<String> bundled;
        /** The mod ids this jar's metadata names as its own, with the ids it provides. */
        final Set<String> modIds;
        /** Required library mods no indexed jar held when this jar was translated. */
        final Set<String> unread;
        // The bundled copies' classes, read from inside this jar on first use.
        private Map<String, byte[]> bundledBytes;

        private Library(Path jar, Set<String> classes, Set<String> copies, Map<String, String> borrowed,
                Set<String> crossed, Set<String> bundled, Set<String> modIds, Set<String> unread) {
            this.jar = jar;
            this.classes = classes;
            this.copies = copies;
            this.borrowed = borrowed;
            this.crossed = crossed;
            this.bundled = bundled;
            this.modIds = modIds;
            this.unread = unread;
            Map<String, String> all = new HashMap<>();
            for (String relocated : bundled) all.put(standInOf(relocated), relocated);
            all.putAll(borrowed);
            for (String relocated : copies) all.put(standInOf(relocated), relocated);
            this.provided = all;
        }

        static Library read(Path jar) throws IOException {
            Objects.requireNonNull(jar, "jar");
            Set<String> classes = new HashSet<>();
            Set<String> copies = new HashSet<>();
            Map<String, String> borrowed = new HashMap<>();
            Set<String> crossed = new HashSet<>();
            Set<String> bundled = new HashSet<>();
            Set<String> unread = new HashSet<>();
            Set<String> modIds;
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                // Read once here, so a mod that requires this library can be matched to it by id.
                modIds = DeclaredMods.inZip(zip).ids();
                int count = 0;
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    if (++count > MAX_ARCHIVE_ENTRIES) {
                        throw new IOException("too many entries in " + jar.getFileName());
                    }
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !name.endsWith(".class") || name.startsWith("META-INF/")) {
                        continue;
                    }
                    String internalName = name.substring(0, name.length() - ".class".length());
                    if (internalName.startsWith(SyntheticEmbedder.PREFIX)) {
                        if (standInOf(internalName) != null) copies.add(internalName);
                    } else {
                        classes.add(internalName);
                    }
                }
                readLinks(zip, line -> {
                    if (line.startsWith(UNREAD)) {
                        addUnread(unread, line);
                        return;
                    }
                    String relocated = line;
                    boolean crosses = relocated.startsWith(CROSSES);
                    if (crosses) relocated = relocated.substring(CROSSES.length()).trim();
                    boolean inside = relocated.startsWith(BUNDLED);
                    if (inside) relocated = relocated.substring(BUNDLED.length()).trim();
                    String standIn = standInOf(relocated);
                    if (standIn == null) return;
                    ZipSecurity.safeEntryName(relocated + ".class");
                    if (crosses) {
                        crossed.add(relocated);
                    } else if (inside) {
                        bundled.add(relocated);
                    } else {
                        borrowed.put(standIn, relocated);
                    }
                });
            }
            return new Library(jar, classes, copies, borrowed, crossed, bundled, modIds, unread);
        }

        byte[] read(String entryName) throws IOException {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                ZipEntry entry = zip.getEntry(entryName);
                if (entry != null && !entry.isDirectory()) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        return ZipSecurity.safeReadAllBytes(in);
                    }
                }
            }
            // A copy this jar's classes take from a jar it bundles is read from inside that jar.
            if (bundled.isEmpty() || !entryName.endsWith(".class")) return null;
            String relocated = entryName.substring(0, entryName.length() - ".class".length());
            return bundled.contains(relocated) ? bundledBytes().get(relocated) : null;
        }

        private synchronized Map<String, byte[]> bundledBytes() throws IOException {
            if (bundledBytes != null) return bundledBytes;
            Map<String, byte[]> found = new HashMap<>();
            int[] entriesLeft = {MAX_ARCHIVE_ENTRIES};
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                for (Enumeration<? extends ZipEntry> entries = zip.entries();
                        entries.hasMoreElements() && found.size() < bundled.size(); ) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory() || !BundledJars.isBundledJar(entry.getName())) continue;
                    try (InputStream in = zip.getInputStream(entry)) {
                        collectBundled(in, found, 1, entriesLeft);
                    }
                }
            }
            bundledBytes = found;
            return found;
        }

        /** Reads the bundled copies this jar names out of one bundled jar, and the jars that jar bundles in turn. */
        private void collectBundled(InputStream jarStream, Map<String, byte[]> found, int depth, int[] entriesLeft)
                throws IOException {
            InputStream kept = new java.io.FilterInputStream(jarStream) {
                @Override
                public void close() {
                    // The reader of the jar around this one closes the stream.
                }
            };
            try (java.util.zip.ZipInputStream nested = new java.util.zip.ZipInputStream(kept)) {
                for (ZipEntry entry; found.size() < bundled.size() && (entry = nested.getNextEntry()) != null; ) {
                    if (--entriesLeft[0] < 0) {
                        throw new IOException("too many entries in the jars " + jar.getFileName() + " bundles");
                    }
                    String name = entry.getName();
                    if (entry.isDirectory()) continue;
                    if (name.endsWith(".class")) {
                        String relocated = name.substring(0, name.length() - ".class".length());
                        if (bundled.contains(relocated) && !found.containsKey(relocated)) {
                            found.put(relocated, ZipSecurity.safeReadAllBytes(nested, ZipSecurity.MAX_CLASS_ENTRY_SIZE));
                        }
                    } else if (depth < MAX_BUNDLE_DEPTH && BundledJars.isBundledJar(name)) {
                        collectBundled(nested, found, depth + 1, entriesLeft);
                    }
                }
            }
        }

        /** This jar's own classes, naming every stand-in by its registered name. */
        Map<String, byte[]> ownClassesWithoutRelocation() throws IOException {
            Map<String, byte[]> classes = new HashMap<>();
            forEachOwnClass((name, bytes) -> classes.put(name, withoutRelocation(bytes)));
            return classes;
        }

        void forEachOwnClass(java.util.function.BiConsumer<String, byte[]> action) throws IOException {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                int count = 0;
                for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                    if (++count > MAX_ARCHIVE_ENTRIES) return;
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !name.endsWith(".class") || name.startsWith("META-INF/")
                            || name.startsWith(SyntheticEmbedder.PREFIX)) {
                        continue;
                    }
                    try (InputStream in = zip.getInputStream(entry)) {
                        action.accept(name.substring(0, name.length() - ".class".length()),
                                ZipSecurity.safeReadAllBytes(in));
                    } catch (RuntimeException ignored) {
                        // One unreadable class must not hide the rest of the jar.
                    }
                }
            }
        }
    }
}
