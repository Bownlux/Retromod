/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the Forge branch of a jar built for Forge and NeoForge: the classes naming Forge that NeoForge never loads. */
final class NeoForgeReach {

    private static final String FORGE_ROOT = "net/minecraftforge/";
    private static final String FORGE_MOD = "Lnet/minecraftforge/fml/common/Mod;";
    private static final long MAX_ENTRY_BYTES = 4L << 20;
    // Annotations no loader or mod scan loads a class for: compiler, nullness and language markers, the other
    // loaders' own annotations, and Mixin's, whose classes are reached through the configs that list them.
    private static final String[] INERT_ANNOTATIONS = {
            "Ljava/", "Ljavax/", "Ljdk/", "Lkotlin/", "Lscala/", "Lorg/jetbrains/", "Lorg/intellij/",
            "Lorg/jspecify/", "Lorg/checkerframework/", "Ledu/umd/", "Llombok/", "Lcom/google/",
            "Lnet/minecraft/", "Lcom/mojang/", "Lnet/minecraftforge/", "Lnet/fabricmc/", "Lorg/quiltmc/",
            "Lorg/spongepowered/", "Lcom/llamalad7/"};
    // Interfaces whose service files only Forge, Fabric or Quilt read.
    private static final String[] OTHER_LOADER_SERVICES = {FORGE_ROOT, "net/fabricmc/", "org/quiltmc/"};
    // Resource files that name another loader's entry points, which NeoForge never reads.
    private static final Set<String> OTHER_LOADER_METADATA = Set.of(ForgeTomlChoice.FORGE_TOML, "fabric.mod.json",
            "quilt.mod.json", "mcmod.info", "META-INF/MANIFEST.MF");
    private static final Set<String> TEXT_RESOURCES = Set.of("json", "json5", "txt", "toml", "properties", "cfg",
            "conf", "yml", "yaml");
    private static final Pattern DESCRIPTOR_TYPE = Pattern.compile("L([^;<>\\[\\s]+)[;<]");
    // A class name in a data file, dotted as plugin lists write it or slashed as NeoForge's enum extensions do.
    private static final Pattern CLASS_NAME = Pattern.compile("[A-Za-z_$][\\w$]*(?:[./][A-Za-z_$][\\w$]*)+");
    private static final Pattern TOML_CONFIG = Pattern.compile("(?m)^\\s*config\\s*=\\s*[\"']([^\"']+)[\"']");

    private NeoForgeReach() {}

    /** The classes that name Forge and that NeoForge never reaches, or none when the jar is not also built for Forge. */
    static Set<String> forgeBranch(JarFile jar, boolean manifestConfigsLoad) throws IOException {
        // NeoForge reads the jar through its neoforge.mods.toml, so the reach follows that file.
        if (!ForgeTomlChoice.NEOFORGE_TOML.equals(ForgeTomlChoice.metadataEntry(jar))) return Set.of();
        boolean forgeToml = jar.getEntry(ForgeTomlChoice.FORGE_TOML) != null;
        // A plain byte search settles most NeoForge-only jars before any class is parsed.
        if (!forgeToml && !spellsForgeMod(jar)) return Set.of();
        Map<String, ClassFacts> classes = readClasses(jar);
        if (classes == null) return Set.of();
        // Only a jar that also carries Forge metadata or Forge's entry annotation has a Forge branch. A NeoForge
        // library's other classes may be called by other mods, which no scan of this jar can see.
        boolean builtForForge = forgeToml
                || classes.values().stream().anyMatch(facts -> facts.annotations.contains(FORGE_MOD));
        if (!builtForForge) return Set.of();
        Set<String> reached = reach(classes, roots(jar, classes, manifestConfigsLoad), services(jar));
        Set<String> branch = new HashSet<>();
        classes.forEach((name, facts) -> {
            if (!reached.contains(name) && facts.namesForge()) branch.add(name);
        });
        return Collections.unmodifiableSet(branch);
    }

    /** Whether NeoForge loads a NeoForge mod's manifest {@code MixinConfigs}: the host reads them, or Retromod lists them. */
    static boolean manifestConfigsLoad(String targetMcVersion, String modMcVersion) {
        // Through 1.21.8 NeoForge read the manifest itself; from 1.21.9 only the configs Retromod copies into the toml load.
        return !TomlMixinConfigs.appliesTo(targetMcVersion) || TomlMixinConfigs.listsFor(targetMcVersion, false, modMcVersion);
    }

    /** What one class names: its constant pool's types, the jar classes its strings name, and its class annotations. */
    private record ClassFacts(Set<String> types, List<String> strings, Set<String> annotations) {
        boolean namesForge() {
            for (String type : types) {
                if (type.startsWith(FORGE_ROOT)) return true;
            }
            return false;
        }
    }

    // Whether a class readClasses would parse spells Forge's @Mod; every class annotated with it does.
    private static boolean spellsForgeMod(JarFile jar) throws IOException {
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String path = entry.getName();
            if (!path.endsWith(".class") || path.startsWith("META-INF/") || entry.getSize() > MAX_ENTRY_BYTES) continue;
            try (InputStream in = jar.getInputStream(entry)) {
                String constants = new String(in.readNBytes((int) MAX_ENTRY_BYTES), StandardCharsets.ISO_8859_1);
                if (constants.contains(FORGE_MOD)) return true;
            }
        }
        return false;
    }

    private static Map<String, ClassFacts> readClasses(JarFile jar) throws IOException {
        Map<String, ClassFacts> classes = new HashMap<>();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String path = entry.getName();
            // A multi-release copy is an alternative body of a class already listed under its plain path.
            if (!path.endsWith(".class") || path.startsWith("META-INF/") || entry.getSize() > MAX_ENTRY_BYTES) continue;
            byte[] bytes;
            try (InputStream in = jar.getInputStream(entry)) {
                bytes = in.readNBytes((int) MAX_ENTRY_BYTES);
            }
            try {
                ClassReader reader = new ClassReader(bytes);
                classes.put(reader.getClassName(), facts(bytes, reader));
            } catch (RuntimeException unreadable) {
                // A class that cannot be read hides what it reaches, so nothing in the jar can be proven unreachable.
                return null;
            }
        }
        return classes;
    }

    private static ClassFacts facts(byte[] bytes, ClassReader reader) {
        Set<String> types = new HashSet<>();
        List<String> strings = new ArrayList<>();
        ConstantPool.read(bytes, types, strings);
        Set<String> annotations = new HashSet<>();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                annotations.add(descriptor);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new ClassFacts(types, strings, annotations);
    }

    // Where NeoForge starts loading the jar's classes.
    private static Set<String> roots(JarFile jar, Map<String, ClassFacts> classes, boolean manifestConfigsLoad)
            throws IOException {
        Set<String> roots = new HashSet<>();
        // Entry and subscriber classes, and any class another scan finds by its annotation (a plugin of another mod).
        classes.forEach((name, facts) -> {
            for (String annotation : facts.annotations) {
                if (!startsWithAny(annotation, INERT_ANNOTATIONS)) {
                    roots.add(name);
                    break;
                }
            }
        });
        // The mixins and plugin of each config the NeoForge toml lists, and of the manifest's where NeoForge loads those.
        Set<String> configs = new HashSet<>(tomlConfigs(read(jar, ForgeTomlChoice.NEOFORGE_TOML)));
        if (manifestConfigsLoad) configs.addAll(manifestConfigs(jar));
        for (String config : configs) roots.addAll(mixinConfigClasses(read(jar, config)));
        // Services of an interface the jar does not define are loaded by the game or another mod.
        services(jar).forEach((iface, implementations) -> {
            if (!classes.containsKey(iface) && !startsWithAny(iface, OTHER_LOADER_SERVICES)) roots.addAll(implementations);
        });
        // Classes named in the jar's own data files, such as a plugin list another mod reads.
        roots.addAll(namedInResources(jar, classes.keySet(), allMixinConfigs(jar, configs)));
        return roots;
    }

    // Everything a root names, followed through the jar, with each reached service interface's implementations.
    private static Set<String> reach(Map<String, ClassFacts> classes, Set<String> roots, Map<String, List<String>> services) {
        Set<String> reached = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>(roots);
        while (!pending.isEmpty()) {
            String name = pending.pop();
            ClassFacts facts = classes.get(name);
            if (facts == null || !reached.add(name)) continue;
            for (String type : facts.types) {
                if (classes.containsKey(type)) pending.push(type);
                List<String> implementations = services.get(type);
                if (implementations != null) implementations.forEach(pending::push);
            }
            // Reflection by name: a string that spells a jar class, with dots or slashes.
            for (String text : facts.strings) {
                String internal = text.replace('.', '/');
                if (classes.containsKey(internal)) pending.push(internal);
            }
        }
        return reached;
    }

    private static Map<String, List<String>> services(JarFile jar) throws IOException {
        Map<String, List<String>> services = new HashMap<>();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String path = entry.getName();
            if (!path.startsWith("META-INF/services/") || entry.isDirectory()) continue;
            String iface = path.substring("META-INF/services/".length()).replace('.', '/');
            List<String> implementations = new ArrayList<>();
            for (String line : read(jar, path).split("\\R")) {
                String implementation = line.replaceFirst("#.*", "").trim();
                if (!implementation.isEmpty()) implementations.add(implementation.replace('.', '/'));
            }
            services.put(iface, implementations);
        }
        return services;
    }

    private static List<String> tomlConfigs(String toml) {
        List<String> configs = new ArrayList<>();
        Matcher config = TOML_CONFIG.matcher(toml);
        while (config.find()) configs.add(config.group(1).trim());
        return configs;
    }

    private static List<String> manifestConfigs(JarFile jar) throws IOException {
        Manifest manifest = jar.getManifest();
        String value = manifest == null ? null : manifest.getMainAttributes().getValue(new Attributes.Name("MixinConfigs"));
        List<String> configs = new ArrayList<>();
        if (value == null) return configs;
        for (String part : value.split(",")) {
            if (!part.isBlank()) configs.add(part.trim());
        }
        return configs;
    }

    // Every mixin config any loader's metadata names, so their plugin names are not read as data that names a class.
    private static Set<String> allMixinConfigs(JarFile jar, Set<String> neoForgeConfigs) throws IOException {
        Set<String> configs = new HashSet<>(neoForgeConfigs);
        configs.addAll(tomlConfigs(read(jar, ForgeTomlChoice.FORGE_TOML)));
        configs.addAll(manifestConfigs(jar));
        String fabric = read(jar, "fabric.mod.json");
        if (!fabric.isEmpty()) {
            try {
                JsonElement mixins = JsonParser.parseString(fabric).getAsJsonObject().get("mixins");
                if (mixins != null && mixins.isJsonArray()) {
                    for (JsonElement mixin : mixins.getAsJsonArray()) {
                        if (mixin.isJsonPrimitive()) configs.add(mixin.getAsString());
                        else if (mixin.isJsonObject() && mixin.getAsJsonObject().has("config")) {
                            configs.add(mixin.getAsJsonObject().get("config").getAsString());
                        }
                    }
                }
            } catch (RuntimeException unreadable) {
                // An unreadable fabric.mod.json lists nothing.
            }
        }
        return configs;
    }

    private static List<String> mixinConfigClasses(String json) {
        List<String> classes = new ArrayList<>();
        if (json.isEmpty()) return classes;
        try {
            JsonObject config = JsonParser.parseString(json).getAsJsonObject();
            String pkg = config.has("package") ? config.get("package").getAsString().replace('.', '/') : "";
            if (config.has("plugin")) classes.add(config.get("plugin").getAsString().replace('.', '/'));
            for (String side : new String[] {"mixins", "client", "server"}) {
                JsonElement list = config.get(side);
                if (list == null || !list.isJsonArray()) continue;
                for (JsonElement mixin : (JsonArray) list) {
                    String name = mixin.getAsString().replace('.', '/');
                    classes.add(pkg.isEmpty() ? name : pkg + "/" + name);
                }
            }
        } catch (RuntimeException unreadable) {
            // A config Mixin cannot read applies nothing either.
        }
        return classes;
    }

    private static Set<String> namedInResources(JarFile jar, Set<String> classNames, Set<String> mixinConfigs)
            throws IOException {
        Set<String> named = new HashSet<>();
        Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            JarEntry entry = entries.nextElement();
            String path = entry.getName();
            if (entry.isDirectory() || entry.getSize() > MAX_ENTRY_BYTES || !isDataFile(path)) continue;
            if (OTHER_LOADER_METADATA.contains(path) || mixinConfigs.contains(path) || path.contains("refmap")) continue;
            Matcher name = CLASS_NAME.matcher(read(jar, path));
            while (name.find()) {
                String internal = name.group().replace('.', '/');
                if (classNames.contains(internal)) named.add(internal);
            }
        }
        return named;
    }

    // Text files outside the asset and data packs, where plugin lists and similar class names live.
    private static boolean isDataFile(String path) {
        if (path.startsWith("assets/") || path.startsWith("data/") || path.startsWith("META-INF/services/")) return false;
        int dot = path.lastIndexOf('.');
        return dot > 0 && TEXT_RESOURCES.contains(path.substring(dot + 1).toLowerCase(java.util.Locale.ROOT));
    }

    private static String read(JarFile jar, String path) throws IOException {
        JarEntry entry = jar.getJarEntry(path);
        if (entry == null || entry.isDirectory()) return "";
        try (InputStream in = jar.getInputStream(entry)) {
            return new String(in.readNBytes((int) MAX_ENTRY_BYTES), StandardCharsets.UTF_8);
        }
    }

    private static boolean startsWithAny(String text, String[] prefixes) {
        for (String prefix : prefixes) {
            if (text.startsWith(prefix)) return true;
        }
        return false;
    }

    /** Reads the class names and strings a class file's constant pool holds. */
    static final class ConstantPool {
        private ConstantPool() {}

        static void read(byte[] bytes, Set<String> types, List<String> strings) {
            int count = u2(bytes, 8);
            String[] utf8 = new String[count];
            int[] classIndexes = new int[count];
            int[] stringIndexes = new int[count];
            int classCount = 0;
            int stringCount = 0;
            int offset = 10;
            for (int index = 1; index < count; index++) {
                int tag = bytes[offset] & 0xFF;
                switch (tag) {
                    case 1 -> {
                        int length = u2(bytes, offset + 1);
                        // Modified UTF-8 reads as UTF-8 for every name a class can have.
                        utf8[index] = new String(bytes, offset + 3, length, StandardCharsets.UTF_8);
                        offset += 3 + length;
                    }
                    case 7 -> {
                        classIndexes[classCount++] = u2(bytes, offset + 1);
                        offset += 3;
                    }
                    case 8 -> {
                        stringIndexes[stringCount++] = u2(bytes, offset + 1);
                        offset += 3;
                    }
                    case 16, 19, 20 -> offset += 3;
                    case 15 -> offset += 4;
                    case 3, 4, 9, 10, 11, 12, 17, 18 -> offset += 5;
                    case 5, 6 -> {
                        offset += 9;
                        index++;
                    }
                    default -> throw new IllegalArgumentException("constant pool tag " + tag);
                }
            }
            for (int i = 0; i < classCount; i++) {
                String name = utf8[classIndexes[i]];
                if (name != null) types.add(name.startsWith("[") ? name.replaceFirst("^\\[+L?", "").replace(";", "") : name);
            }
            // Types inside descriptors and signatures: fields, methods and generic arguments the class mentions.
            for (String text : utf8) {
                if (text == null || text.indexOf('L') < 0 || text.indexOf(';') < 0) continue;
                Matcher type = DESCRIPTOR_TYPE.matcher(text);
                while (type.find()) types.add(type.group(1));
            }
            for (int i = 0; i < stringCount; i++) {
                String text = utf8[stringIndexes[i]];
                if (text != null) strings.add(text);
            }
        }

        private static int u2(byte[] bytes, int offset) {
            return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
        }
    }
}
