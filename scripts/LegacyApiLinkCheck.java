/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Checks that the rebuilt classes link on real host jars: host members exist and are accessible, and abstract methods are implemented. */
public class LegacyApiLinkCheck {

    record Member(String name, String desc, int access) {
        boolean has(int flag) {
            return (access & flag) != 0;
        }

        boolean isStatic() {
            return has(Opcodes.ACC_STATIC);
        }
    }

    record HostClass(String name, int access, String superName, String[] interfaces, List<Member> methods, List<Member> fields) {
        boolean isInterface() {
            return (access & Opcodes.ACC_INTERFACE) != 0;
        }
    }

    /** A member found the way the JVM resolves it, with the class that declares it. */
    record Found(HostClass owner, Member member) {}

    private final List<ZipFile> jars = new ArrayList<>();
    private final Map<String, HostClass> cache = new HashMap<>();
    private final Map<String, String> renames = new HashMap<>();
    // Retromod's own classes in the checked folder, so the hierarchy of a rebuilt class can be walked too.
    private final Map<String, byte[]> rebuilt = new HashMap<>();
    // Access a host loader widens at runtime, keyed by class, "class.field" or "class.method(desc)".
    private final Map<String, Integer> widened = new HashMap<>();

    // Run after mvn package: java -cp ~/.m2/repository/org/ow2/asm/asm/9.11.1/asm-9.11.1.jar scripts/LegacyApiLinkCheck.java
    // target/legacyapi-classes <minecraft-client-patched.jar> <neoforge-universal.jar> [more jars]. The folder may also hold a
    // translated jar's extracted classes, whose embedded copies of the rebuilt classes are then checked as the mod ships them.
    public static void main(String[] args) throws IOException {
        LegacyApiLinkCheck check = new LegacyApiLinkCheck();
        // Each leading --rename old=new checks the classes as Retromod embeds them on a host that moved old to new,
        // such as NeoForge 26.4.0.34's client/gui/GuiLayer to client/gui/HudLayer.
        int first = 0;
        while (first + 1 < args.length && args[first].equals("--rename")) {
            String[] move = args[first + 1].split("=", 2);
            check.renames.put(move[0], move[1]);
            first += 2;
        }
        args = java.util.Arrays.copyOfRange(args, first, args.length);
        for (int i = 1; i < args.length; i++) {
            ZipFile jar = new ZipFile(args[i]);
            check.jars.add(jar);
            check.readWideners(jar);
        }
        // Retromod's own classes are indexed by the names they carry, which an embedded copy changes.
        List<byte[]> checked = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of(args[0]))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).toList()) {
                byte[] bytes = Files.readAllBytes(file);
                String name = new ClassReader(bytes).getClassName();
                if (!name.startsWith("com/retromod/")) continue;
                check.rebuilt.put(name, bytes);
                if (name.contains("com/retromod/legacyapi/")) checked.add(bytes);
            }
        }
        Set<String> problems = new TreeSet<>();
        for (byte[] bytes : checked) check.checkClass(bytes, problems);
        problems.forEach(System.out::println);
        Map<String, Integer> kinds = new TreeMap<>();
        for (String problem : problems) kinds.merge(kind(problem), 1, Integer::sum);
        System.out.println("# " + checked.size() + " rebuilt classes, " + problems.size() + " problems " + kinds);
        System.exit(problems.isEmpty() ? 0 : 1);
    }

    private static String kind(String problem) {
        String word = problem.substring(problem.indexOf(": ") + 2).split(" ")[0];
        return word.equals("missing") || word.equals("access") || word.equals("abstract") ? word : "other";
    }

    private void checkClass(byte[] bytes, Set<String> problems) {
        ClassReader reader = new ClassReader(bytes);
        String self = reader.getClassName();
        // Supertypes outside Retromod must be host types of the right kind.
        if (reader.getSuperName() != null && isHost(reader.getSuperName())) requireClass(self, moved(reader.getSuperName()), false, problems);
        for (String iface : reader.getInterfaces()) if (isHost(iface)) requireClass(self, moved(iface), true, problems);
        // A concrete class must implement each abstract method its supertypes declare on this host.
        if ((reader.getAccess() & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0) checkAbstract(self, problems);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String mName, String mDesc, boolean itf) {
                        checkMethod(self, owner, mName, mDesc, itf, opcode == Opcodes.INVOKESTATIC, problems);
                    }

                    @Override
                    public void visitFieldInsn(int opcode, String owner, String fName, String fDesc) {
                        checkField(self, owner, fName, fDesc, opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC, problems);
                    }

                    @Override
                    public void visitTypeInsn(int opcode, String type) {
                        checkType(self, Type.getObjectType(type), problems);
                    }

                    @Override
                    public void visitMultiANewArrayInsn(String desc, int dims) {
                        checkType(self, Type.getType(desc), problems);
                    }

                    @Override
                    public void visitLdcInsn(Object value) {
                        if (value instanceof Type type && type.getSort() != Type.METHOD) checkType(self, type, problems);
                        if (value instanceof Handle handle) checkHandle(self, handle, problems);
                    }

                    // A method reference resolves its target, and a lambda's interface must be one the class can name.
                    @Override
                    public void visitInvokeDynamicInsn(String iName, String iDesc, Handle bootstrap, Object... args) {
                        for (Object arg : args) if (arg instanceof Handle handle) checkHandle(self, handle, problems);
                        if (bootstrap.getOwner().equals("java/lang/invoke/LambdaMetafactory")) {
                            checkType(self, Type.getReturnType(iDesc), problems);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG);
    }

    private void checkMethod(String self, String oldOwner, String name, String oldDesc, boolean itf, boolean isStatic,
            Set<String> problems) {
        if (!isHost(oldOwner)) return;
        String owner = moved(oldOwner);
        String desc = movedDesc(oldDesc);
        HostClass host = load(owner);
        if (host == null) {
            problems.add(self + ": missing class " + owner);
            return;
        }
        if (host.isInterface() != itf) problems.add(self + ": " + owner + " interface flag differs for " + name);
        Found found = findMethod(host, name, desc, itf);
        if (found == null || found.member().isStatic() != isStatic) {
            problems.add(self + ": missing " + (isStatic ? "static " : "") + owner + "." + name + desc);
            return;
        }
        checkAccess(self, host, found, name + desc, problems);
    }

    private void checkField(String self, String oldOwner, String name, String oldDesc, boolean isStatic, Set<String> problems) {
        if (!isHost(oldOwner)) return;
        String owner = moved(oldOwner);
        String desc = movedDesc(oldDesc);
        HostClass host = load(owner);
        Found found = host == null ? null : findField(host, name, desc);
        if (found == null || found.member().isStatic() != isStatic) {
            problems.add(self + ": missing " + (isStatic ? "static " : "") + owner + "." + name + ":" + desc);
            return;
        }
        checkAccess(self, host, found, name + ":" + desc, problems);
    }

    private void checkHandle(String self, Handle handle, Set<String> problems) {
        int tag = handle.getTag();
        boolean isStatic = tag == Opcodes.H_INVOKESTATIC || tag == Opcodes.H_GETSTATIC || tag == Opcodes.H_PUTSTATIC;
        if (tag <= Opcodes.H_PUTSTATIC) checkField(self, handle.getOwner(), handle.getName(), handle.getDesc(), isStatic, problems);
        else checkMethod(self, handle.getOwner(), handle.getName(), handle.getDesc(), handle.isInterface(), isStatic, problems);
    }

    // A class an instruction names, or an array's element class, must exist and be one the rebuilt class can access.
    private void checkType(String self, Type type, Set<String> problems) {
        if (type.getSort() == Type.ARRAY) type = type.getElementType();
        if (type.getSort() != Type.OBJECT || !isHost(type.getInternalName())) return;
        String name = moved(type.getInternalName());
        HostClass host = load(name);
        if (host == null) problems.add(self + ": missing class " + name);
        else if (!accessible(self, host)) problems.add(self + ": access class " + name + " is not public");
    }

    private void requireClass(String self, String name, boolean expectInterface, Set<String> problems) {
        HostClass host = load(name);
        if (host == null) problems.add(self + ": missing supertype " + name);
        else if (host.isInterface() != expectInterface) problems.add(self + ": supertype " + name + " interface flag differs");
        else if (!accessible(self, host)) problems.add(self + ": access supertype " + name + " is not public");
    }

    // The JVM checks the class the instruction names first, then the member by its own access.
    private void checkAccess(String self, HostClass named, Found found, String member, Set<String> problems) {
        if (!accessible(self, named)) {
            problems.add(self + ": access class " + named.name() + " is not public");
            return;
        }
        Member target = found.member();
        String declaring = found.owner().name();
        if (target.has(Opcodes.ACC_PUBLIC) || samePackage(self, declaring) && !target.has(Opcodes.ACC_PRIVATE)) return;
        if (target.has(Opcodes.ACC_PRIVATE)) {
            problems.add(self + ": access private " + declaring + "." + member);
        } else if (!target.has(Opcodes.ACC_PROTECTED)) {
            problems.add(self + ": access package-private " + declaring + "." + member);
        } else if (!isSubclass(self, declaring)
                // A protected instance member also needs a named class on the rebuilt class's own line of descent.
                || !target.isStatic() && !isSubclass(self, named.name()) && !isSubclass(named.name(), self)) {
            problems.add(self + ": access protected " + declaring + "." + member + " outside a subclass");
        }
    }

    private boolean accessible(String self, HostClass target) {
        return (target.access() & Opcodes.ACC_PUBLIC) != 0 || samePackage(self, target.name());
    }

    private static boolean samePackage(String a, String b) {
        return a.substring(0, Math.max(0, a.lastIndexOf('/'))).equals(b.substring(0, Math.max(0, b.lastIndexOf('/'))));
    }

    private boolean isSubclass(String type, String ancestor) {
        for (HostClass c = load(type); c != null; c = superclass(c)) {
            if (c.name().equals(ancestor)) return true;
        }
        return false;
    }

    /** Reports each abstract method of the class's supertypes on this host that nothing in its hierarchy implements. */
    private void checkAbstract(String self, Set<String> problems) {
        HostClass type = load(self);
        if (type == null) return;
        Map<String, String> needed = new LinkedHashMap<>();
        collectAbstract(type, needed, new HashSet<>());
        for (Map.Entry<String, String> method : needed.entrySet()) {
            if (!implemented(type, method.getKey())) {
                problems.add(self + ": abstract " + method.getValue() + "." + method.getKey() + " is not implemented");
            }
        }
    }

    // Every abstract method each supertype declares, by name and descriptor, with the first type that declares it.
    private void collectAbstract(HostClass type, Map<String, String> needed, Set<String> seen) {
        if (!seen.add(type.name())) return;
        for (Member method : type.methods()) {
            if (method.has(Opcodes.ACC_ABSTRACT)) needed.putIfAbsent(method.name() + method.desc(), type.name());
        }
        HostClass parent = superclass(type);
        if (parent != null) collectAbstract(parent, needed, seen);
        for (String iface : type.interfaces()) {
            HostClass host = load(iface);
            if (host != null) collectAbstract(host, needed, seen);
        }
    }

    // As the JVM selects: the first instance declaration up the superclass chain, else exactly one maximally specific default.
    private boolean implemented(HostClass type, String key) {
        for (HostClass c = type; c != null; c = superclass(c)) {
            Member own = declared(c.methods(), key);
            if (own != null && !own.isStatic() && !own.has(Opcodes.ACC_PRIVATE)) return !own.has(Opcodes.ACC_ABSTRACT);
        }
        Map<String, Member> declarations = new HashMap<>();
        for (HostClass c = type; c != null; c = superclass(c)) interfaceDeclarations(c, key, declarations, new HashSet<>());
        Set<String> specific = new HashSet<>(declarations.keySet());
        for (String iface : declarations.keySet()) specific.removeAll(superinterfaces(iface));
        return specific.stream().filter(iface -> !declarations.get(iface).has(Opcodes.ACC_ABSTRACT)).count() == 1;
    }

    private void interfaceDeclarations(HostClass type, String key, Map<String, Member> found, Set<String> seen) {
        for (String iface : type.interfaces()) {
            HostClass host = load(iface);
            if (host == null || !seen.add(iface)) continue;
            Member own = declared(host.methods(), key);
            if (own != null && !own.isStatic() && !own.has(Opcodes.ACC_PRIVATE)) found.put(iface, own);
            interfaceDeclarations(host, key, found, seen);
        }
    }

    private Set<String> superinterfaces(String iface) {
        Set<String> all = new HashSet<>();
        HostClass host = load(iface);
        if (host == null) return all;
        for (String parent : host.interfaces()) {
            all.add(parent);
            all.addAll(superinterfaces(parent));
        }
        return all;
    }

    private static Member declared(List<Member> members, String key) {
        for (Member m : members) if (key.equals(m.name() + m.desc())) return m;
        return null;
    }

    private HostClass superclass(HostClass type) {
        return type.superName() == null ? null : load(type.superName());
    }

    private String moved(String name) {
        return renames.getOrDefault(name, name);
    }

    private String movedDesc(String desc) {
        for (Map.Entry<String, String> move : renames.entrySet()) desc = desc.replace("L" + move.getKey() + ";", "L" + move.getValue() + ";");
        return desc;
    }

    // Retromod's own helpers, such as LegacyLog, are embedded beside the rebuilt classes and tested on their own.
    private static boolean isHost(String owner) {
        return !owner.startsWith("java/") && !owner.startsWith("com/retromod/") && !owner.startsWith("[");
    }

    /** The method the JVM resolves: the class and its superclasses, an interface's Object methods, then superinterfaces. */
    private Found findMethod(HostClass host, String name, String desc, boolean itf) {
        String key = name + desc;
        Member own = declared(host.methods(), key);
        if (own != null) return new Found(host, own);
        if (name.equals("<init>")) return null;
        if (itf) {
            HostClass object = load("java/lang/Object");
            Member inherited = object == null ? null : declared(object.methods(), key);
            if (inherited != null && inherited.has(Opcodes.ACC_PUBLIC) && !inherited.isStatic()) return new Found(object, inherited);
        } else {
            for (HostClass c = superclass(host); c != null; c = superclass(c)) {
                Member inherited = declared(c.methods(), key);
                if (inherited != null) return new Found(c, inherited);
            }
        }
        // Superinterfaces last, where private and static methods are not inherited.
        Set<String> seen = new HashSet<>();
        for (HostClass c = host; c != null; c = superclass(c)) {
            Found found = fromInterfaces(c, key, seen);
            if (found != null) return found;
        }
        return null;
    }

    private Found fromInterfaces(HostClass type, String key, Set<String> seen) {
        for (String iface : type.interfaces()) {
            HostClass host = load(iface);
            if (host == null || !seen.add(iface)) continue;
            Member own = declared(host.methods(), key);
            if (own != null && !own.isStatic() && !own.has(Opcodes.ACC_PRIVATE)) return new Found(host, own);
            Found deeper = fromInterfaces(host, key, seen);
            if (deeper != null) return deeper;
        }
        return null;
    }

    /** The field the JVM resolves: the class, then its superinterfaces, then its superclass. */
    private Found findField(HostClass host, String name, String desc) {
        Member own = declared(host.fields(), name + desc);
        if (own != null) return new Found(host, own);
        for (String iface : host.interfaces()) {
            HostClass parent = load(iface);
            Found found = parent == null ? null : findField(parent, name, desc);
            if (found != null) return found;
        }
        HostClass parent = superclass(host);
        return parent == null ? null : findField(parent, name, desc);
    }

    private HostClass load(String name) {
        if (cache.containsKey(name)) return cache.get(name);
        HostClass found = null;
        byte[] own = rebuilt.get(name);
        byte[] bytes = own != null ? own : read(name);
        if (bytes != null) found = parse(bytes, own != null);
        else if (name.startsWith("java/")) found = jdkClass(name);
        cache.put(name, found);
        return found;
    }

    private HostClass jdkClass(String name) {
        try (InputStream in = ClassLoader.getPlatformClassLoader().getResourceAsStream(name + ".class")) {
            if (in != null) return parse(in.readAllBytes(), false);
        } catch (IOException ignored) {
        }
        try {
            Class<?> type = Class.forName(name.replace('/', '.'), false, ClassLoader.getPlatformClassLoader());
            byte[] bytes = type.getModule().getResourceAsStream(name + ".class").readAllBytes();
            return parse(bytes, false);
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] read(String name) {
        for (ZipFile jar : jars) {
            ZipEntry entry = jar.getEntry(name + ".class");
            if (entry == null) continue;
            try (InputStream in = jar.getInputStream(entry)) {
                return in.readAllBytes();
            } catch (IOException e) {
                return null;
            }
        }
        return null;
    }

    // A rebuilt class is read under the names the embedder gives it on this host, a host class with the access its loader widens.
    private HostClass parse(byte[] bytes, boolean isRebuilt) {
        ClassReader reader = new ClassReader(bytes);
        String self = reader.getClassName();
        List<Member> methods = new ArrayList<>();
        List<Member> fields = new ArrayList<>();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String sig, String[] ex) {
                if (isRebuilt) methods.add(new Member(name, movedDesc(desc), access));
                else methods.add(new Member(name, desc, widen(access, self + "." + name + desc, self + ".*()")));
                return null;
            }

            @Override
            public FieldVisitor visitField(int access, String name, String desc, String sig, Object value) {
                if (isRebuilt) fields.add(new Member(name, movedDesc(desc), access));
                else fields.add(new Member(name, desc, widen(access, self + "." + name, self + ".*")));
                return null;
            }
        }, ClassReader.SKIP_CODE);
        String[] interfaces = reader.getInterfaces().clone();
        for (int i = 0; i < interfaces.length; i++) interfaces[i] = moved(interfaces[i]);
        String parent = reader.getSuperName() == null ? null : moved(reader.getSuperName());
        int access = isRebuilt ? reader.getAccess() : widen(reader.getAccess(), self, self);
        return new HostClass(self, access, parent, interfaces, methods, fields);
    }

    private int widen(int access, String key, String wildcard) {
        Integer level = widened.containsKey(key) ? widened.get(key) : widened.get(wildcard);
        if (level == null || (access & Opcodes.ACC_PUBLIC) != 0) return access;
        return access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED) | level;
    }

    // Forge and NeoForge access transformers and Fabric access wideners in the host jars open classes and members at runtime.
    private void readWideners(ZipFile jar) throws IOException {
        for (ZipEntry entry : Collections.list(jar.entries())) {
            String name = entry.getName();
            boolean transformer = name.equals("META-INF/accesstransformer.cfg");
            boolean widener = name.endsWith(".accesswidener") || name.endsWith(".classtweaker");
            if (!transformer && !widener || name.startsWith("META-INF/jars/")) continue;
            String text;
            try (InputStream in = jar.getInputStream(entry)) {
                text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            for (String line : text.split("\n")) {
                String[] parts = line.replaceAll("#.*", "").trim().split("\\s+");
                if (transformer) readTransformer(parts);
                else readWidener(parts);
            }
        }
    }

    // public|protected[-f] a.b.C [member]: a method is name(desc), a field its name, * every field and *() every method.
    private void readTransformer(String[] parts) {
        if (parts.length < 2) return;
        int level = parts[0].startsWith("public") ? Opcodes.ACC_PUBLIC : parts[0].startsWith("protected") ? Opcodes.ACC_PROTECTED : 0;
        if (level == 0) return;
        String owner = parts[1].replace('.', '/');
        widened.merge(parts.length == 2 ? owner : owner + "." + parts[2], level, Math::min);
    }

    // accessible|extendable class a/b/C, or method|field a/b/C name desc; an extendable member opens to subclasses only.
    private void readWidener(String[] parts) {
        if (parts.length < 3) return;
        String access = parts[0].replace("transitive-", "");
        if (!access.equals("accessible") && !access.equals("extendable")) return;
        boolean member = !parts[1].equals("class");
        int level = access.equals("extendable") && member ? Opcodes.ACC_PROTECTED : Opcodes.ACC_PUBLIC;
        if (!member) widened.merge(parts[2], level, Math::min);
        else if (parts.length >= 5) {
            widened.merge(parts[2] + "." + parts[3] + (parts[1].equals("method") ? parts[4] : ""), level, Math::min);
        }
    }
}
