/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** Keeps a mod's overrides, mixin shadows and calls of the members whose registry provider 26.4 widened to {@code HolderGetter.Provider} working. */
public final class LegacyProviderOverride264Adapter {

    private static final Logger LOGGER = LoggerFactory.getLogger("retromod-provider-override");

    public static final String FLAG = "provider-override-264";
    /** The release that widened the provider. */
    static final String VERSION = "26.4";
    static final String PROVIDER = "Lnet/minecraft/core/HolderLookup$Provider;";
    static final String GETTER_PROVIDER = "Lnet/minecraft/core/HolderGetter$Provider;";
    /** The rebuilt class that turns the provider a 26.4 caller passes back into a lookup provider. */
    static final String PROVIDERS = RebuiltApiClasses.ROOT + "minecraft/core/LegacyLookupProviders";
    static final String AS_LOOKUP = "(" + GETTER_PROVIDER + "Ljava/lang/String;)" + PROVIDER;
    static final String TAG_INPUT = "net/minecraft/world/level/storage/TagValueInput";
    static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    static final String UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;";
    static final String SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;";

    /** A member a mod can override, by the type that declares it, its name and its 26.3 descriptor. */
    record Member(String owner, String name, String oldDesc) {
        String newDesc() {
            return oldDesc.replace(PROVIDER, GETTER_PROVIDER);
        }

        /** Whether only the parameters widened, so a call keeps the result type the code after it expects. */
        boolean keepsReturn() {
            return Type.getReturnType(oldDesc).equals(Type.getReturnType(newDesc()));
        }

        /** The old call an error names, such as {@code BlockEntity.getUpdateTag}. */
        String call() {
            return owner.substring(owner.lastIndexOf('/') + 1) + "." + name;
        }
    }

    // The members of LegacyHostMembers264's table a mod can override, the rest being static, final or constructors,
    // and ValueInput.lookup, whose result 26.4 widened the same way. Read from the 26.3 and 26.4 jars.
    static final List<Member> MEMBERS = List.of(
            new Member("net/minecraft/world/level/block/entity/BlockEntity", "getUpdateTag",
                    "(" + PROVIDER + ")Lnet/minecraft/nbt/CompoundTag;"),
            new Member("net/minecraft/client/player/inventory/Hotbar", "load", "(" + PROVIDER + ")Ljava/util/List;"),
            new Member("net/minecraft/core/Cloner", "clone", "(Ljava/lang/Object;" + PROVIDER + PROVIDER + ")Ljava/lang/Object;"),
            new Member("net/minecraft/util/RegistryContextSwapper", "swapTo",
                    "(Lcom/mojang/serialization/Codec;Ljava/lang/Object;" + PROVIDER + ")Lcom/mojang/serialization/DataResult;"),
            new Member("net/minecraft/world/level/storage/ValueInput", "lookup", "()" + PROVIDER));

    private LegacyProviderOverride264Adapter() {}

    /** Adds the rebuilt provider helper, turns the pass on and keeps old TagValueInput.lookup calls; the 26.4 shim calls it. */
    public static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, PROVIDERS);
        t.enablePostProcess(FLAG);
        // A call that names TagValueInput takes no ValueInput redirect. The helper hands the old caller a lookup
        // provider, even from an input made with a provider that cannot list registries.
        t.registerReturnAdapterRedirect(TAG_INPUT, "lookup", "()" + PROVIDER, "lookup", "()" + GETTER_PROVIDER,
                PROVIDERS, "inputLookup", "(" + GETTER_PROVIDER + ")" + PROVIDER);
    }

    /** Post-remap pass for a mod built for {@code modVersion}, or null when unknown. Returns the original array when nothing changes. */
    public static byte[] apply(byte[] classBytes, String modVersion) {
        return apply(classBytes, modVersion, RetromodTransformer::currentJarClassInheritsFrom,
                RetromodTransformer::readJarOrLibraryClassRemapped);
    }

    /** The same pass, where {@code inheritsFrom} proves a supertype and {@code classes} reads a mod or library class as remapped. */
    public static byte[] apply(byte[] classBytes, String modVersion, BiPredicate<String, String> inheritsFrom,
            Function<String, byte[]> classes) {
        if (classBytes == null || !namesAnOldForm(classBytes)) return classBytes;
        // A mod built for 26.4 already writes the new forms.
        if (modVersion != null && RetromodVersion.compareMcVersions(modVersion, VERSION) >= 0) return classBytes;
        try {
            ClassNode node = new ClassNode();
            new ClassReader(classBytes).accept(node, 0);
            // Shadows first, so the call and override passes below no longer see an old form the mixin declares.
            int changes = retypeShadows(node, inheritsFrom);
            changes += widenCalls(node, inheritsFrom, classes) + addNewOverrides(node, inheritsFrom, classes);
            if (changes == 0) return classBytes;
            // Only descriptors change and the added methods never branch, so the frames the class has stay right.
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            LOGGER.debug("Gave {} old registry provider call(s), shadow(s) or override(s) in {} the 26.4 form",
                    changes, node.name);
            return writer.toByteArray();
        } catch (RuntimeException e) {
            LOGGER.debug("Old registry provider adaptation skipped ({}); left unchanged", e.toString());
            return classBytes;
        }
    }

    // Mixin attaches a @Shadow by its name and descriptor in the target class, never through the refmap, and a game
    // target declares only the 26.4 form. So a class mixin's old-form shadow takes the new form, and the mixin's own
    // calls and method references to it follow. Only parameters widen here, so the arguments already fit. A member
    // whose result widened, ValueInput.lookup, keeps its old shadow: the code after each call expects the old result.
    private static int retypeShadows(ClassNode node, BiPredicate<String, String> inheritsFrom) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0 || !StaticFieldIdStamper.isMixin(node)) return 0;
        List<String> targets = mixinTargets(node);
        Set<String> retyped = new HashSet<>();
        for (MethodNode method : node.methods) {
            Member member = member(method.name, method.desc);
            if (member == null || !member.keepsReturn() || (method.access & Opcodes.ACC_STATIC) != 0
                    || annotation(method.visibleAnnotations, SHADOW) == null
                    || declares(node, method.name, member.newDesc())
                    || !onlyGameTargets(targets, member, node, inheritsFrom)) {
                continue;
            }
            retyped.add(method.name + method.desc);
            method.desc = member.newDesc();
            if (method.signature != null) method.signature = method.signature.replace(PROVIDER, GETTER_PROVIDER);
        }
        if (retyped.isEmpty()) return 0;
        int changes = retyped.size();
        // Then the mixin's own calls and method references to each retyped shadow.
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(node.name)
                        && retyped.contains(call.name + call.desc)) {
                    call.desc = call.desc.replace(PROVIDER, GETTER_PROVIDER);
                    changes++;
                } else if (insn instanceof InvokeDynamicInsnNode indy) {
                    changes += retypeHandles(indy, node.name, retyped);
                }
            }
        }
        return changes;
    }

    /** Points each method reference of {@code indy} to a retyped shadow of {@code owner} at its new form. */
    private static int retypeHandles(InvokeDynamicInsnNode indy, String owner, Set<String> retyped) {
        int changes = 0;
        for (int i = 0; i < indy.bsmArgs.length; i++) {
            if (indy.bsmArgs[i] instanceof Handle handle && handle.getOwner().equals(owner)
                    && retyped.contains(handle.getName() + handle.getDesc())) {
                // The lambda's own parameter types stay old: an old provider still fits the wider parameter.
                indy.bsmArgs[i] = new Handle(handle.getTag(), owner, handle.getName(),
                        handle.getDesc().replace(PROVIDER, GETTER_PROVIDER), handle.isInterface());
                changes++;
            }
        }
        return changes;
    }

    /** Whether every target of the mixin is a game class under the member's owner, where only the 26.4 form exists. */
    private static boolean onlyGameTargets(List<String> targets, Member member, ClassNode mixin,
            BiPredicate<String, String> inheritsFrom) {
        for (String target : targets) {
            if (!isGameType(target) || !inherits(target, member.owner(), mixin, inheritsFrom)) return false;
        }
        return !targets.isEmpty();
    }

    // A call the shared redirects left on an old form, such as a super call through ChestBlockEntity or a call a
    // later pass wrote, takes the 26.4 form when no class on its way still declares the old one. Only parameters
    // widen here, so the arguments already on the stack fit.
    private static int widenCalls(ClassNode node, BiPredicate<String, String> inheritsFrom,
            Function<String, byte[]> classes) {
        int changes = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions == null) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call) || call.getOpcode() == Opcodes.INVOKESTATIC) continue;
                Member member = member(call.name, call.desc);
                if (member == null || !member.keepsReturn() || !inherits(call.owner, member.owner(), node, inheritsFrom)
                        || declaredOnTheWay(call.owner, member, node, classes)) {
                    continue;
                }
                call.desc = member.newDesc();
                changes++;
            }
        }
        return changes;
    }

    // An old override gets the 26.4 form, which the game calls. A class mixin carries both forms into its targets, and
    // an interface, accessor mixins included, is left to the classes that implement it.
    private static int addNewOverrides(ClassNode node, BiPredicate<String, String> inheritsFrom,
            Function<String, byte[]> classes) {
        if ((node.access & Opcodes.ACC_INTERFACE) != 0) return 0;
        boolean mixin = StaticFieldIdStamper.isMixin(node);
        List<MethodNode> added = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) != 0) continue;
            Member member = member(method.name, method.desc);
            if (member == null || declares(node, method.name, member.newDesc())) continue;
            if (!mixin && inherits(node.name, member.owner(), node, inheritsFrom)) {
                // Virtual, so a subclass's own old override still answers.
                added.add(newOverride(node.name, method, member, Opcodes.ACC_PUBLIC | Opcodes.ACC_SYNTHETIC,
                        Opcodes.INVOKEVIRTUAL));
            } else if (mixin && mixinNeedsNewForm(node, method, member, inheritsFrom, classes)) {
                added.add(mixinOverride(node.name, method, member));
            }
        }
        node.methods.addAll(added);
        return added.size();
    }

    // A mixin's old method merges into each target, where 26.4 never calls it. The new form goes beside it when every
    // target is the game's, which has only the 26.4 forms, or a mod class with no old form on its way up. A mod class
    // that declares one is left as it is: its own new form calls the old method the mixin merged over it.
    private static boolean mixinNeedsNewForm(ClassNode mixin, MethodNode old, Member member,
            BiPredicate<String, String> inheritsFrom, Function<String, byte[]> classes) {
        if ((old.access & Opcodes.ACC_PUBLIC) == 0 || (old.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_SYNTHETIC)) != 0
                || !mergesAsPlainMethod(old)) {
            return false;
        }
        List<String> targets = mixinTargets(mixin);
        boolean overwrite = annotation(old.visibleAnnotations, OVERWRITE) != null;
        for (String target : targets) {
            if (!inherits(target, member.owner(), mixin, inheritsFrom)) return false;
            // An @Overwrite moves to the new form, which only the game's classes are known to declare.
            if (!isGameType(target) && (overwrite || declaredOnTheWay(target, member, mixin, classes))) return false;
        }
        return !targets.isEmpty();
    }

    /** The new form a class mixin carries, which Mixin merges the way it merged the old method in 26.3. */
    private static MethodNode mixinOverride(String mixin, MethodNode old, Member member) {
        // Public and not synthetic, so it is added to a target that lacks it and replaces the target's own, as the old
        // method replaced SignBlockEntity's. Mixin drops a synthetic public method the target already declares.
        // Non-virtual, so once merged it runs the target's merged old method, never a subclass override whose super
        // call would come back here.
        MethodNode method = newOverride(mixin, old, member, Opcodes.ACC_PUBLIC, Opcodes.INVOKESPECIAL);
        // Copied annotations keep @Unique and side stripping as they were. @Overwrite moves to the new form, the only
        // one the target still declares, and the old method merges beside it.
        method.visibleAnnotations = copy(old.visibleAnnotations);
        method.invisibleAnnotations = copy(old.invisibleAnnotations);
        if (old.visibleAnnotations != null) old.visibleAnnotations.removeIf(a -> a.desc.equals(OVERWRITE));
        return method;
    }

    /** Whether Mixin merges the method as an ordinary one: it carries no Mixin annotation but @Overwrite or @Unique. */
    private static boolean mergesAsPlainMethod(MethodNode method) {
        for (List<AnnotationNode> annotations : List.of(listOrEmpty(method.visibleAnnotations),
                listOrEmpty(method.invisibleAnnotations))) {
            for (AnnotationNode annotation : annotations) {
                boolean mixinApi = annotation.desc.startsWith("Lorg/spongepowered/")
                        || annotation.desc.startsWith("Lcom/llamalad7/");
                if (mixinApi && !annotation.desc.equals(OVERWRITE) && !annotation.desc.equals(UNIQUE)) return false;
            }
        }
        return true;
    }

    /** The internal names a {@code @Mixin} lists in {@code value} and {@code targets}. */
    private static List<String> mixinTargets(ClassNode mixin) {
        AnnotationNode annotation = annotation(mixin.invisibleAnnotations, MIXIN);
        if (annotation == null) annotation = annotation(mixin.visibleAnnotations, MIXIN);
        List<String> targets = new ArrayList<>();
        if (annotation == null || annotation.values == null) return targets;
        for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
            if (!(annotation.values.get(i + 1) instanceof List<?> values)) continue;
            for (Object value : values) {
                targets.add(value instanceof Type type ? type.getInternalName() : value.toString().replace('.', '/'));
            }
        }
        return targets;
    }

    private static AnnotationNode annotation(List<AnnotationNode> annotations, String desc) {
        for (AnnotationNode annotation : listOrEmpty(annotations)) {
            if (annotation.desc.equals(desc)) return annotation;
        }
        return null;
    }

    private static List<AnnotationNode> copy(List<AnnotationNode> annotations) {
        if (annotations == null) return null;
        List<AnnotationNode> copies = new ArrayList<>();
        for (AnnotationNode annotation : annotations) {
            AnnotationNode copy = new AnnotationNode(annotation.desc);
            annotation.accept(copy);
            copies.add(copy);
        }
        return copies;
    }

    private static List<AnnotationNode> listOrEmpty(List<AnnotationNode> annotations) {
        return annotations == null ? List.of() : annotations;
    }

    /** {@code name(new args)}, which hands each widened provider back as a lookup provider to the old override. */
    private static MethodNode newOverride(String owner, MethodNode old, Member member, int access, int invoke) {
        MethodNode method = new MethodNode(access, old.name, member.newDesc(), null, null);
        InsnList code = method.instructions;
        code.add(new VarInsnNode(Opcodes.ALOAD, 0));
        int slot = 1;
        for (Type argument : Type.getArgumentTypes(old.desc)) {
            code.add(new VarInsnNode(argument.getOpcode(Opcodes.ILOAD), slot));
            if (argument.getDescriptor().equals(PROVIDER)) {
                code.add(new LdcInsnNode(member.call()));
                code.add(new MethodInsnNode(Opcodes.INVOKESTATIC, PROVIDERS, "asLookup", AS_LOOKUP, false));
            }
            slot += argument.getSize();
        }
        code.add(new MethodInsnNode(invoke, owner, old.name, old.desc, false));
        // A widened result needs no cast: the old provider is a getter provider too.
        code.add(new InsnNode(Type.getReturnType(old.desc).getOpcode(Opcodes.IRETURN)));
        return method;
    }

    /** Whether {@code type} is, extends or implements {@code owner}; the class at hand answers from its own header first. */
    private static boolean inherits(String type, String owner, ClassNode self, BiPredicate<String, String> inheritsFrom) {
        if (type.equals(owner)) return true;
        if (type.equals(self.name) && (owner.equals(self.superName) || self.interfaces.contains(owner))) return true;
        return inheritsFrom.test(type, owner);
    }

    /** Whether {@code owner} or a type above it that is not the game's declares the old form; one that cannot be read may. */
    private static boolean declaredOnTheWay(String owner, Member member, ClassNode self, Function<String, byte[]> classes) {
        Set<String> seen = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>(List.of(owner));
        while (!pending.isEmpty() && seen.size() < 64) {
            String current = pending.pop();
            // The game's own classes have only the 26.4 forms.
            if (!seen.add(current) || isGameType(current)) continue;
            ClassNode type = current.equals(self.name) ? self : read(classes, current);
            if (type == null || declares(type, member.name(), member.oldDesc())) return true;
            if (type.superName != null) pending.push(type.superName);
            type.interfaces.forEach(pending::push);
        }
        return false;
    }

    private static boolean isGameType(String type) {
        return type.startsWith("net/minecraft/") || type.startsWith("com/mojang/") || type.startsWith("java/");
    }

    private static Member member(String name, String desc) {
        for (Member member : MEMBERS) {
            if (member.name().equals(name) && member.oldDesc().equals(desc)) return member;
        }
        return null;
    }

    private static ClassNode read(Function<String, byte[]> classes, String name) {
        byte[] bytes = classes == null ? null : classes.apply(name);
        if (bytes == null) return null;
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return node;
    }

    private static boolean declares(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (name.equals(method.name) && desc.equals(method.desc)) return true;
        }
        return false;
    }

    // A cheap scan of the raw bytes: a class that declares or calls an old form holds its descriptor as a constant.
    private static boolean namesAnOldForm(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        for (Member member : MEMBERS) {
            if (text.contains(member.oldDesc())) return true;
        }
        return false;
    }
}
