#!/usr/bin/env python3
"""Resolve every applied mixin's targets, selectors, injection points, shadows, accessors and invokers on a host.

A sibling of mixin-method-breaks.py that goes past method names: it checks the target classes, each injector's
method selectors, its @At points (INVOKE, INVOKE_ASSIGN, INVOKE_STRING, FIELD, NEW, CONSTANT, with ordinals and
slices), @Inject handler layouts, MixinExtras @Definition members, @Shadow fields and methods, @Overwrite,
@Accessor and @Invoker. Only mixins a loader's metadata declares are checked, nested jars included.

Run the raw jars on the old host and the translated jars on the new one, then pair the two outputs: a row that is OK
on the old host and not on the new one is a mixin the update broke. Both sides must use the same names.

Usage: python3 mixin-host-check.py --loader fabric|neoforge <host.jar,host.jar,...> <mod.jar or dir>... > rows.tsv
"""
import io
import json
import os
import re
import struct
import sys
import zipfile

HEADER = "jar\tconfig\tside\tmixin\tkind\telement\ttarget\tdetail\tstatus\trequire\tnote\ttarget_index"
MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;"
PSEUDO = "Lorg/spongepowered/asm/mixin/Pseudo;"
SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;"
UNIQUE = "Lorg/spongepowered/asm/mixin/Unique;"
OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;"
ACCESSOR = "Lorg/spongepowered/asm/mixin/gen/Accessor;"
INVOKER = "Lorg/spongepowered/asm/mixin/gen/Invoker;"
COERCE = "Lorg/spongepowered/asm/mixin/injection/Coerce;"
DEFINITION = "Lcom/llamalad7/mixinextras/expression/Definition;"
DEFINITIONS = "Lcom/llamalad7/mixinextras/expression/Definitions;"
CALLBACKS = ("org/spongepowered/asm/mixin/injection/callback/CallbackInfo",
             "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable")
INJECTORS = {
    "Lorg/spongepowered/asm/mixin/injection/Inject;": "Inject",
    "Lorg/spongepowered/asm/mixin/injection/Redirect;": "Redirect",
    "Lorg/spongepowered/asm/mixin/injection/ModifyArg;": "ModifyArg",
    "Lorg/spongepowered/asm/mixin/injection/ModifyArgs;": "ModifyArgs",
    "Lorg/spongepowered/asm/mixin/injection/ModifyVariable;": "ModifyVariable",
    "Lorg/spongepowered/asm/mixin/injection/ModifyConstant;": "ModifyConstant",
    "Lcom/llamalad7/mixinextras/injector/wrapoperation/WrapOperation;": "WrapOperation",
    "Lcom/llamalad7/mixinextras/injector/ModifyExpressionValue;": "ModifyExpressionValue",
    "Lcom/llamalad7/mixinextras/injector/ModifyReturnValue;": "ModifyReturnValue",
    "Lcom/llamalad7/mixinextras/injector/ModifyReceiver;": "ModifyReceiver",
    "Lcom/llamalad7/mixinextras/injector/wrapmethod/WrapMethod;": "WrapMethod",
    "Lcom/llamalad7/mixinextras/injector/WrapWithCondition;": "WrapWithCondition",
    "Lcom/llamalad7/mixinextras/injector/v2/WrapWithCondition;": "WrapWithCondition",
}
HOST_PREFIXES = ("net/minecraft/", "com/mojang/", "net/fabricmc/", "net/neoforged/")
ACC_STATIC, ACC_INTERFACE, ACC_ABSTRACT, ACC_SYNTHETIC = 0x0008, 0x0200, 0x0400, 0x1000


# ---- class files ------------------------------------------------------------------------------------------------

class Enum:
    """An enum annotation value."""
    def __init__(self, desc, value):
        self.desc, self.value = desc, value

    def __str__(self):
        return self.value


class ClassRef:
    """A class annotation value, as a descriptor."""
    def __init__(self, desc):
        self.desc = desc

    def internal(self):
        d = self.desc
        return d[1:-1] if d.startswith("L") and d.endswith(";") else d


class Annotation:
    def __init__(self, desc, values):
        self.desc, self.values = desc, values

    def get(self, key, default=None):
        return self.values.get(key, default)


class Member:
    def __init__(self, access, name, desc):
        self.access, self.name, self.desc = access, name, desc
        self.annotations = []
        self.param_annotations = {}
        self.code = None
        self._insns = None

    def ann(self, desc):
        for a in self.annotations:
            if a.desc == desc:
                return a
        return None


class ClassFile:
    def __init__(self, data, with_code=True):
        self.data = data
        self.cp = []
        p = self._read_pool()
        self.access, this_i, super_i = struct.unpack_from(">HHH", data, p)
        p += 6
        self.name = self.class_name(this_i)
        self.super = self.class_name(super_i) if super_i else None
        count = struct.unpack_from(">H", data, p)[0]
        p += 2
        self.interfaces = [self.class_name(struct.unpack_from(">H", data, p + 2 * i)[0]) for i in range(count)]
        p += 2 * count
        self.fields, p = self._members(p, False)
        self.methods, p = self._members(p, with_code)
        self.annotations, self.inner = [], []
        self.nest_members = 0
        count = struct.unpack_from(">H", data, p)[0]
        p += 2
        for _ in range(count):
            name_i, length = struct.unpack_from(">HI", data, p)
            p += 6
            attr = self.utf(name_i)
            if attr in ("RuntimeVisibleAnnotations", "RuntimeInvisibleAnnotations"):
                self.annotations += self._annotations(p)[0]
            elif attr == "InnerClasses":
                n = struct.unpack_from(">H", data, p)[0]
                for i in range(n):
                    inner_i, outer_i, _, _ = struct.unpack_from(">HHHH", data, p + 2 + 8 * i)
                    self.inner.append((self.class_name(inner_i), self.class_name(outer_i) if outer_i else None))
            elif attr == "NestMembers":
                self.nest_members = struct.unpack_from(">H", data, p)[0]
            p += length

    def _read_pool(self):
        data = self.data
        count = struct.unpack_from(">H", data, 8)[0]
        self.cp = [None] * count
        p, i = 10, 1
        while i < count:
            tag = data[p]
            if tag == 1:
                length = struct.unpack_from(">H", data, p + 1)[0]
                self.cp[i] = (1, data[p + 3:p + 3 + length].decode("utf-8", "replace"))
                p += 3 + length
            elif tag in (7, 8, 16, 19, 20):
                self.cp[i] = (tag, struct.unpack_from(">H", data, p + 1)[0])
                p += 3
            elif tag in (9, 10, 11, 12, 17, 18):
                self.cp[i] = (tag, struct.unpack_from(">HH", data, p + 1))
                p += 5
            elif tag == 3:
                self.cp[i] = (3, struct.unpack_from(">i", data, p + 1)[0])
                p += 5
            elif tag == 4:
                self.cp[i] = (4, struct.unpack_from(">f", data, p + 1)[0])
                p += 5
            elif tag == 5:
                self.cp[i] = (5, struct.unpack_from(">q", data, p + 1)[0])
                p += 9
                i += 1
            elif tag == 6:
                self.cp[i] = (6, struct.unpack_from(">d", data, p + 1)[0])
                p += 9
                i += 1
            elif tag == 15:
                self.cp[i] = (15, struct.unpack_from(">BH", data, p + 1))
                p += 4
            else:
                raise ValueError("constant pool tag %d" % tag)
            i += 1
        return p

    def utf(self, i):
        return self.cp[i][1]

    def class_name(self, i):
        return self.utf(self.cp[i][1])

    def member_ref(self, i):
        class_i, nat_i = self.cp[i][1]
        name_i, desc_i = self.cp[nat_i][1]
        return self.class_name(class_i), self.utf(name_i), self.utf(desc_i)

    def _members(self, p, with_code):
        data = self.data
        count = struct.unpack_from(">H", data, p)[0]
        p += 2
        out = []
        for _ in range(count):
            access, name_i, desc_i, attrs = struct.unpack_from(">HHHH", data, p)
            p += 8
            m = Member(access, self.utf(name_i), self.utf(desc_i))
            for _ in range(attrs):
                attr_i, length = struct.unpack_from(">HI", data, p)
                p += 6
                attr = self.utf(attr_i)
                if attr in ("RuntimeVisibleAnnotations", "RuntimeInvisibleAnnotations"):
                    m.annotations += self._annotations(p)[0]
                elif attr in ("RuntimeVisibleParameterAnnotations", "RuntimeInvisibleParameterAnnotations"):
                    n = data[p]
                    q = p + 1
                    for k in range(n):
                        anns, q = self._annotations(q)
                        m.param_annotations.setdefault(k, []).extend(anns)
                elif attr == "Code" and with_code:
                    code_length = struct.unpack_from(">I", data, p + 4)[0]
                    m.code = (p + 8, code_length)
                p += length
            out.append(m)
        return out, p

    def _annotations(self, p):
        n = struct.unpack_from(">H", self.data, p)[0]
        p += 2
        out = []
        for _ in range(n):
            a, p = self._annotation(p)
            out.append(a)
        return out, p

    def _annotation(self, p):
        type_i, pairs = struct.unpack_from(">HH", self.data, p)
        p += 4
        values = {}
        for _ in range(pairs):
            name_i = struct.unpack_from(">H", self.data, p)[0]
            value, p = self._element(p + 2)
            values[self.utf(name_i)] = value
        return Annotation(self.utf(type_i), values), p

    def _element(self, p):
        tag = chr(self.data[p])
        p += 1
        if tag in "BCDFIJSZ":
            i = struct.unpack_from(">H", self.data, p)[0]
            return self.cp[i][1], p + 2
        if tag == "s":
            return self.utf(struct.unpack_from(">H", self.data, p)[0]), p + 2
        if tag == "e":
            t, v = struct.unpack_from(">HH", self.data, p)
            return Enum(self.utf(t), self.utf(v)), p + 4
        if tag == "c":
            return ClassRef(self.utf(struct.unpack_from(">H", self.data, p)[0])), p + 2
        if tag == "@":
            return self._annotation(p)
        if tag == "[":
            n = struct.unpack_from(">H", self.data, p)[0]
            p += 2
            items = []
            for _ in range(n):
                v, p = self._element(p)
                items.append(v)
            return items, p
        raise ValueError("annotation tag " + tag)

    def instructions(self, m):
        """The method's interesting instructions: (index, kind, a, b, c) for calls, fields, new and constants."""
        if m._insns is not None:
            return m._insns
        out = []
        if m.code is None:
            m._insns = out
            return out
        data = self.data
        start, length = m.code
        p, end, index = start, start + length, 0
        while p < end:
            op = data[p]
            pc = p - start
            if op in (182, 183, 184, 185):
                out.append((index, "invoke", op) + self.member_ref(struct.unpack_from(">H", data, p + 1)[0]))
                p += 5 if op == 185 else 3
            elif op in (178, 179, 180, 181):
                out.append((index, "field", op) + self.member_ref(struct.unpack_from(">H", data, p + 1)[0]))
                p += 3
            elif op == 187:
                out.append((index, "new", op, self.class_name(struct.unpack_from(">H", data, p + 1)[0]), None, None))
                p += 3
            elif op in (18, 19, 20):
                i = data[p + 1] if op == 18 else struct.unpack_from(">H", data, p + 1)[0]
                tag, value = self.cp[i]
                if tag == 8:
                    value = ("str", self.utf(value))
                elif tag == 7:
                    value = ("class", self.utf(value))
                else:
                    value = ({3: "int", 4: "float", 5: "long", 6: "double"}.get(tag, "other"), value)
                out.append((index, "const", op, value, None, None))
                p += 2 if op == 18 else 3
            elif op in (16, 17):
                value = struct.unpack_from(">b", data, p + 1)[0] if op == 16 else struct.unpack_from(">h", data, p + 1)[0]
                out.append((index, "const", op, ("int", value), None, None))
                p += 2 if op == 16 else 3
            elif 1 <= op <= 15:
                value = {1: ("null", None), 9: ("long", 0), 10: ("long", 1), 11: ("float", 0.0), 12: ("float", 1.0),
                         13: ("float", 2.0), 14: ("double", 0.0), 15: ("double", 1.0)}.get(op, ("int", op - 3))
                out.append((index, "const", op, value, None, None))
                p += 1
            elif op == 170:
                q = p + 1 + (3 - pc % 4)
                low, high = struct.unpack_from(">ii", data, q + 4)
                p = q + 12 + 4 * (high - low + 1)
            elif op == 171:
                q = p + 1 + (3 - pc % 4)
                pairs = struct.unpack_from(">i", data, q + 4)[0]
                p = q + 8 + 8 * pairs
            elif op == 196:
                p += 6 if data[p + 1] == 132 else 4
            else:
                p += OP_LENGTH[op]
            index += 1
        m._insns = out
        return out


def _op_lengths():
    lengths = [1] * 256
    for op in (16, 18, 21, 22, 23, 24, 25, 54, 55, 56, 57, 58, 169, 188):
        lengths[op] = 2
    for op in (17, 19, 20, 132, 153, 154, 155, 156, 157, 158, 159, 160, 161, 162, 163, 164, 165, 166, 167, 168,
               178, 179, 180, 181, 182, 183, 184, 187, 189, 192, 193, 198, 199):
        lengths[op] = 3
    lengths[197] = 4
    for op in (185, 186, 200, 201):
        lengths[op] = 5
    return lengths


OP_LENGTH = _op_lengths()


def arg_types(desc):
    """Parameter descriptors of a method descriptor."""
    out, i = [], 1
    while desc[i] != ")":
        j = i
        while desc[j] == "[":
            j += 1
        if desc[j] == "L":
            j = desc.index(";", j)
        out.append(desc[i:j + 1])
        i = j + 1
    return out


def return_type(desc):
    return desc[desc.index(")") + 1:]


# ---- host --------------------------------------------------------------------------------------------------------

class Host:
    def __init__(self, jars):
        self.where = {}
        self.cache = {}
        for jar in jars.split(","):
            z = zipfile.ZipFile(jar)
            for n in z.namelist():
                if n.endswith(".class"):
                    self.where.setdefault(n[:-6], z)

    def get(self, name):
        if name is None:
            return None
        if name not in self.cache:
            z = self.where.get(name)
            try:
                self.cache[name] = ClassFile(z.read(name + ".class")) if z else None
            except Exception:
                self.cache[name] = None
        return self.cache[name]

    def has_member(self, owner, name, desc, method):
        seen, queue = set(), [owner]
        while queue:
            c = queue.pop(0)
            if c in seen:
                continue
            seen.add(c)
            node = self.get(c)
            if node is None:
                continue
            for m in (node.methods if method else node.fields):
                if m.name == name and (desc is None or m.desc == desc):
                    return True
            if node.super:
                queue.append(node.super)
            queue.extend(node.interfaces)
        return False


# ---- selectors and points ----------------------------------------------------------------------------------------

class Selector:
    def __init__(self, text):
        s = text.strip()
        self.regex = s.startswith("/") or " " in s or s.startswith("@")
        self.owner = self.name = self.desc = None
        self.many = False
        if self.regex:
            return
        paren, semi = s.find("("), s.find(";")
        if s.startswith("L") and semi > 0 and (paren < 0 or semi < paren):
            self.owner, s = s[1:semi], s[semi + 1:]
        else:
            dot = s.rfind(".", 0, paren if paren >= 0 else len(s))
            if dot > 0:
                self.owner, s = s[:dot].replace(".", "/"), s[dot + 1:]
        paren, colon = s.find("("), s.find(":")
        if paren >= 0:
            name, self.desc = s[:paren], s[paren:]
        elif colon >= 0:
            name, self.desc = s[:colon], s[colon + 1:]
        else:
            name = s
        # Without a quantifier a member selector takes only the first match, as Mixin's SELECT_MEMBER does.
        self.many = name.endswith("*") or name.endswith("+") or bool(re.search(r"\{(\d*,\d*|[2-9]\d*)\}$", name))
        name = re.sub(r"\{[^}]*\}$", "", name)
        if name.endswith("*") or name.endswith("+"):
            name = name[:-1]
        self.name = name

    def matches(self, owner, name, desc):
        if self.desc is not None and self.desc != desc:
            return False
        if self.owner is not None and owner is not None and self.owner != owner:
            return False
        return not self.name or self.name == "*" or self.name == name


class At:
    def __init__(self, a):
        self.value = str(a.get("value", ""))
        self.target = a.get("target") or ""
        self.ordinal = a.get("ordinal", -1)
        self.opcode = a.get("opcode", -1)
        self.args = [str(x) for x in (a.get("args") or [])]
        self.slice = a.get("slice", "") or ""

    def describe(self):
        return self.value + (":" + self.target if self.target else "") + ("#%d" % self.ordinal if self.ordinal >= 0 else "") \
            + (",".join(self.args) if self.args else "")


def const_matches(value, keys, from_args):
    kind, v = value
    for key, want in keys.items():
        if key == "intValue":
            return kind == "int" and v == int(str(want).strip())
        if key == "longValue":
            return kind == "long" and v == int(str(want).strip().rstrip("Ll"))
        if key == "floatValue":
            return kind == "float" and abs(v - float(str(want).strip().rstrip("Ff"))) < 1e-7
        if key == "doubleValue":
            return kind == "double" and v == float(str(want).strip().rstrip("Dd"))
        if key == "stringValue":
            return kind == "str" and v == str(want)
        if key == "nullValue":
            return kind == "null"
        if key == "classValue":
            w = want.desc if isinstance(want, ClassRef) else str(want).replace(".", "/")
            return kind == "class" and (v == w or "L" + v + ";" == w)
    return False


def point_hits(host_class, m, at, lo, hi):
    """Instruction indexes the point matches in [lo, hi], or None when its kind is not understood."""
    kind = at.value
    if kind in ("HEAD", "TAIL", "RETURN"):
        return [0]
    if kind in ("CTOR_HEAD", "MIXINEXTRAS:CTOR_HEAD"):
        return [0] if m.name == "<init>" else []
    insns = host_class.instructions(m)
    if kind in ("INVOKE", "INVOKE_ASSIGN", "INVOKE_STRING", "FIELD"):
        if not at.target:
            return None
        s = Selector(at.target)
        if s.regex:
            return None
        want = "invoke" if kind != "FIELD" else "field"
        # Only a field point filters by opcode; Mixin ignores it on a call.
        return [i for (i, k, op, o, n, d) in insns if k == want and lo <= i <= hi and s.matches(o, n, d)
                and (want == "invoke" or at.opcode < 0 or at.opcode == op)]
    if kind == "NEW":
        cls = at.target
        if not cls:
            for a in at.args:
                if a.startswith("class="):
                    cls = a[6:]
        if not cls:
            return None
        ctor = None
        if cls.startswith("("):
            close = cls.index(")")
            ctor, cls = cls[:close + 1] + "V", cls[close + 1:]
        if cls.startswith("L") and cls.endswith(";"):
            cls = cls[1:-1]
        cls = cls.replace(".", "/")
        has_ctor = ctor is None or any(k == "invoke" and n == "<init>" and o == cls and d == ctor for (i, k, op, o, n, d) in insns)
        return [i for (i, k, op, o, n, d) in insns if k == "new" and o == cls and lo <= i <= hi and has_ctor]
    if kind == "CONSTANT":
        keys = {}
        for a in at.args:
            if "=" in a:
                key, val = a.split("=", 1)
                keys[key] = val
        if not keys:
            return None
        return [i for (i, k, op, value, _, _) in insns if k == "const" and lo <= i <= hi and const_matches(value, keys, True)]
    return None


# ---- the check ---------------------------------------------------------------------------------------------------

class Check:
    def __init__(self, host, loader, out):
        self.host, self.loader, self.out = host, loader, out
        self.target_index = 0

    def emit(self, jar, cfg, side, mixin, kind, element, target, detail, status, require, note):
        clean = lambda s: (s or "").replace("\t", " ").replace("\n", " ")
        self.out.write("\t".join([jar, cfg, side, mixin, kind, element, target, clean(detail), status, require, clean(note),
                                  str(self.target_index)]) + "\n")

    def scan_archive(self, label, data, depth):
        z = zipfile.ZipFile(io.BytesIO(data))
        names = set(z.namelist())
        # Nested jars carry their own configs, so each is checked as its own archive.
        for n in sorted(names):
            if depth < 2 and n.endswith(".jar") and n.startswith("META-INF/"):
                try:
                    self.scan_archive(label + "!" + n.rsplit("/", 1)[-1], z.read(n), depth + 1)
                except Exception as e:
                    sys.stderr.write("skip nested %s!%s: %s\n" % (label, n, e))
        referenced = None
        for config in self.config_names(z, names):
            if config not in names:
                continue
            cfg = lenient_json(z.read(config).decode("utf-8", "replace"))
            if not isinstance(cfg, dict) or "package" not in cfg:
                continue
            pkg = cfg["package"]
            inj = cfg.get("injectors") if isinstance(cfg.get("injectors"), dict) else {}
            label_cfg = "%s|required=%s|defaultRequire=%s%s" % (config, json.dumps(cfg.get("required", "-")),
                                                                inj.get("defaultRequire", "-"), "|plugin" if cfg.get("plugin") else "")
            for side in ("mixins", "client", "server"):
                for name in cfg.get(side) or []:
                    internal = (pkg + "." + name).replace(".", "/")
                    if internal + ".class" not in names:
                        continue
                    if referenced is None:
                        referenced = self.referenced_owners(z, names)
                    try:
                        mixin = ClassFile(z.read(internal + ".class"))
                    except Exception:
                        continue
                    self.check_mixin(label, label_cfg, side, mixin, referenced)

    def config_names(self, z, names):
        out = []
        if self.loader == "fabric":
            if "fabric.mod.json" in names:
                try:
                    meta = json.loads(z.read("fabric.mod.json").decode("utf-8", "replace"), strict=False)
                    for entry in meta.get("mixins") or []:
                        out.append(entry if isinstance(entry, str) else entry.get("config"))
                except Exception:
                    pass
            return [c for c in out if c]
        if "META-INF/neoforge.mods.toml" in names:
            text = z.read("META-INF/neoforge.mods.toml").decode("utf-8", "replace")
            out += re.findall(r'\[\[mixins\]\][^\[]*?config\s*=\s*"([^"]+)"', text, re.S)
        if "META-INF/MANIFEST.MF" in names:
            m = re.search(r"^MixinConfigs:\s*(.+?)$", z.read("META-INF/MANIFEST.MF").decode("utf-8", "replace").replace("\r\n ", "")
                          .replace("\n ", ""), re.M)
            if m:
                out += [c.strip() for c in m.group(1).split(",") if c.strip()]
        return out

    def referenced_owners(self, z, names):
        """Every class a class of the jar calls on or casts to (casts approximated by class constants)."""
        owners = set()
        for n in names:
            if not n.endswith(".class"):
                continue
            try:
                data = z.read(n)
                c = ClassFile(data, with_code=False)
            except Exception:
                continue
            # A class's own name, superclass and interfaces are declarations, not uses.
            declared = {c.name, c.super, *c.interfaces}
            for entry in c.cp:
                if entry and entry[0] == 7 and c.utf(entry[1]) not in declared:
                    owners.add(c.utf(entry[1]))
        return owners

    def check_mixin(self, jar, cfg, side, mixin, referenced):
        ann = next((a for a in mixin.annotations if a.desc == MIXIN), None)
        if ann is None:
            return
        pseudo = any(a.desc == PSEUDO for a in mixin.annotations)
        targets = [v.internal() for v in ann.get("value", []) if isinstance(v, ClassRef)]
        for t in ann.get("targets", []) or []:
            t = str(t)
            if t.startswith("L") and t.endswith(";"):
                t = t[1:-1]
            targets.append(t.replace(".", "/"))
        is_interface = bool(mixin.access & ACC_INTERFACE)
        kind = "interface" if is_interface else "class"
        # Interfaces the mixin adds that the mod itself uses: a dropped mixin makes casts to them throw.
        ducks = [i for i in mixin.interfaces if self.host.get(i) is None and i in referenced]
        called = is_interface and mixin.name in referenced
        note = ("duck=" + "+".join(ducks) if ducks else "") + ("called" if called else "")
        for self.target_index, target in enumerate(targets):
            t = self.host.get(target)
            if t is None:
                ours = target.startswith(HOST_PREFIXES)
                self.emit(jar, cfg, side, mixin.name, "MIXIN", "@Mixin", target, kind,
                          "FOREIGN" if pseudo or not ours else "MISS_CLASS", "-", note)
                continue
            self.emit(jar, cfg, side, mixin.name, "MIXIN", "@Mixin", target, kind, "OK", "-", note)
            for f in mixin.fields:
                self.check_field(jar, cfg, side, mixin, f, t)
            for m in mixin.methods:
                self.check_method(jar, cfg, side, mixin, m, t)

    def check_field(self, jar, cfg, side, mixin, f, target):
        shadow = f.ann(SHADOW)
        if shadow is None:
            if f.ann(UNIQUE):
                self.emit(jar, cfg, side, mixin.name, "FALLBACK", f.name + ":" + f.desc, target.name, "", "OK", "-", "unique")
            return
        name = strip_prefix(f.name, shadow)
        ok = any(x.name == name and x.desc == f.desc for x in target.fields)
        note = "" if ok else ("type-changed" if any(x.name == name for x in target.fields) else "")
        self.emit(jar, cfg, side, mixin.name, "SHADOW_FIELD", f.name + ":" + f.desc, target.name, name,
                  "OK" if ok else "MISS_MEMBER", "-", note)

    def check_method(self, jar, cfg, side, mixin, m, target):
        element = m.name + m.desc
        descs = [a.desc for a in m.annotations]
        # A body Retromod gave an accessor or shadow whose member is gone: say what it calls instead.
        unique = UNIQUE in descs
        if ACCESSOR not in descs and INVOKER not in descs and not m.access & ACC_ABSTRACT and \
                (unique or (m.access & ACC_SYNTHETIC and mixin.access & ACC_INTERFACE)):
            calls = ""
            for (i, k, op, o, n, d) in mixin.instructions(m):
                if k == "invoke" and o.startswith("com/retromod/"):
                    calls = o + "." + n
            self.emit(jar, cfg, side, mixin.name, "FALLBACK", element, target.name, calls, "OK", "-", "unique" if unique else "")
        for a in m.annotations:
            if a.desc == SHADOW:
                name = strip_prefix(m.name, a)
                ok = any(x.name == name and x.desc == m.desc for x in target.methods)
                note = "" if ok else ("desc-changed" if any(x.name == name for x in target.methods) else "")
                self.emit(jar, cfg, side, mixin.name, "SHADOW_METHOD", element, target.name, name, "OK" if ok else "MISS_MEMBER", "-", note)
            elif a.desc == OVERWRITE:
                ok = any(x.name == m.name and x.desc == m.desc for x in target.methods)
                self.emit(jar, cfg, side, mixin.name, "OVERWRITE", element, target.name, m.name, "OK" if ok else "MISS_MEMBER", "-", "")
            elif a.desc == ACCESSOR:
                self.check_accessor(jar, cfg, side, mixin, m, a, target)
            elif a.desc == INVOKER:
                self.check_invoker(jar, cfg, side, mixin, m, a, target)
            elif a.desc == DEFINITION:
                self.check_definition(jar, cfg, side, mixin, m, a, target)
            elif a.desc == DEFINITIONS:
                for d in a.get("value", []):
                    if isinstance(d, Annotation):
                        self.check_definition(jar, cfg, side, mixin, m, d, target)
            elif a.desc in INJECTORS:
                self.check_injector(jar, cfg, side, mixin, m, a, INJECTORS[a.desc], target)

    def check_accessor(self, jar, cfg, side, mixin, m, a, target):
        name = a.get("value") or inflect(m.name)
        args, ret = arg_types(m.desc), return_type(m.desc)
        field_desc = args[-1] if ret == "V" and args else ret
        ok = name is not None and any(x.name == name and x.desc == field_desc for x in target.fields)
        note = "" if ok or name is None else ("type-changed" if any(x.name == name for x in target.fields) else "")
        self.emit(jar, cfg, side, mixin.name, "ACCESSOR", m.name + m.desc, target.name, "%s:%s" % (name, field_desc),
                  "OK" if ok else "MISS_MEMBER", "-", note)

    def check_invoker(self, jar, cfg, side, mixin, m, a, target):
        name = a.get("value")
        simple = re.split(r"[/$]", target.name)[-1]
        # A factory invoker names the constructor or the target's simple name, as Mixin's InvokerInfo decides.
        if name:
            factory = name in ("<init>", simple)
        else:
            mm = ACCESSOR_NAME.match(m.name)
            factory = bool(mm and mm.group(1) in ("new", "create") and mm.group(2) == simple)
            name = "<init>" if factory else inflect(m.name)
        if factory:
            name = "<init>"
        desc = m.desc[:m.desc.index(")") + 1] + "V" if factory else m.desc
        ok = name is not None and any(x.name == name and x.desc == desc for x in target.methods)
        note = "" if ok or name is None else ("desc-changed" if any(x.name == name for x in target.methods) else "")
        self.emit(jar, cfg, side, mixin.name, "INVOKER", m.name + m.desc, target.name, "%s%s" % (name, desc),
                  "OK" if ok else "MISS_MEMBER", "-", note)

    def check_definition(self, jar, cfg, side, mixin, m, a, target):
        for key in ("method", "field"):
            for text in a.get(key, []) or []:
                s = Selector(str(text))
                if s.regex or s.owner is None or not s.owner.startswith(HOST_PREFIXES):
                    continue
                ok = self.host.get(s.owner) is not None and self.host.has_member(s.owner, s.name, s.desc, key == "method")
                self.emit(jar, cfg, side, mixin.name, "DEFINITION", m.name + m.desc, target.name, str(text),
                          "OK" if ok else "MISS_POINT", "-", "")

    def check_injector(self, jar, cfg, side, mixin, handler, a, injector, target):
        require = str(a.get("require")) if a.get("require") is not None else "-"
        allow = "allow=%s" % a.get("allow") if a.get("allow") is not None else ""
        element = handler.name + handler.desc
        selectors = [str(s) for s in a.get("method", []) or []]
        for d in a.get("target", []) or []:
            if isinstance(d, Annotation):
                owner = d.get("owner")
                if owner is None or (isinstance(owner, ClassRef) and owner.internal() == target.name):
                    selectors.append(str(d.get("value", "")))
        methods, regex = [], False
        for sel in selectors:
            s = Selector(sel)
            # A MixinSquared selector names another mixin's handler, which no host has.
            if s.regex:
                regex = True
                continue
            for tm in target.methods:
                if s.matches(target.name, tm.name, tm.desc):
                    if tm not in methods:
                        methods.append(tm)
                    if not s.many:
                        break
        detail = ",".join(selectors)
        if not methods:
            note = "regex" if regex else ""
            if not regex:
                for sel in selectors:
                    s = Selector(sel)
                    if s.desc is not None and any(x.name == s.name for x in target.methods):
                        note = "desc-changed"
            self.emit(jar, cfg, side, mixin.name, injector, element, target.name, detail, "UNKNOWN" if regex else "MISS_METHOD",
                      require, note)
            return
        # Only when no selected method fits is the mismatch decisive; a wildcard may also select bridges.
        if injector == "Inject" and not any(inject_fits(handler, tm) for tm in methods):
            self.emit(jar, cfg, side, mixin.name, injector, element, target.name,
                      detail + " " + methods[0].name + methods[0].desc, "MISS_DESC", require, "")
            return
        at = a.get("at")
        ats = [At(x) for x in (at if isinstance(at, list) else [at]) if isinstance(x, Annotation)]
        constants = a.get("constant")
        constants = [c for c in (constants if isinstance(constants, list) else [constants]) if isinstance(c, Annotation)]
        slices = {}
        sl = a.get("slice")
        for s in (sl if isinstance(sl, list) else [sl]):
            if isinstance(s, Annotation):
                slices[s.get("id", "") or ""] = (At(s.get("from")) if isinstance(s.get("from"), Annotation) else None,
                                                  At(s.get("to")) if isinstance(s.get("to"), Annotation) else None)
        if not ats and not constants:
            # WrapMethod wraps the whole method.
            self.emit(jar, cfg, side, mixin.name, injector, element, target.name, detail, "OK", require, allow)
            return
        for i, point in enumerate(ats):
            total, unknown, slice_note = 0, False, ""
            for tm in methods:
                lo, hi = 0, 10 ** 9
                bounds = slices.get(point.slice)
                if bounds:
                    frm, to = bounds
                    if frm is not None:
                        hits = point_hits(target, tm, frm, 0, 10 ** 9)
                        if hits is None:
                            unknown = True
                        else:
                            n = frm.ordinal if frm.ordinal >= 0 else 0
                            if len(hits) > n:
                                lo = hits[n]
                            else:
                                slice_note = "slice-from-miss"
                    if to is not None:
                        hits = point_hits(target, tm, to, 0, 10 ** 9)
                        if hits is None:
                            unknown = True
                        else:
                            n = to.ordinal if to.ordinal >= 0 else 0
                            if len(hits) > n:
                                hi = hits[n]
                            else:
                                slice_note, hi = "slice-to-miss", lo
                hits = point_hits(target, tm, point, lo, hi)
                if hits is None:
                    unknown = True
                elif point.ordinal >= 0:
                    total += 1 if len(hits) > point.ordinal else 0
                else:
                    total += len(hits)
            status = "UNKNOWN" if unknown else ("OK" if total > 0 else "MISS_POINT")
            self.emit(jar, cfg, side, mixin.name, injector, "%s@%d" % (element, i), target.name, detail + " " + point.describe(),
                      status, require, ("%s %s n=%d" % (slice_note, allow, total)).strip())
        for i, c in enumerate(constants):
            keys = dict(c.values)
            ordinal = keys.pop("ordinal", -1)
            total = 0
            for tm in methods:
                n = sum(1 for (j, k, op, value, _, _) in target.instructions(tm) if k == "const" and const_matches(value, keys, False))
                total += (1 if n > ordinal else 0) if ordinal >= 0 else n
            self.emit(jar, cfg, side, mixin.name, injector, "%s@c%d" % (element, i), target.name,
                      detail + " " + ",".join("%s=%s" % (k, getattr(v, "desc", v)) for k, v in keys.items()),
                      "OK" if total > 0 else "MISS_POINT", require, "n=%d" % total)


ACCESSOR_NAME = re.compile(r"^(get|is|set|call|invoke|new|create)(([A-Z])(.*?))(_\$md.*)?$")


def lenient_json(text):
    """Parses a config the way Mixin's lenient Gson does: comments and trailing commas are allowed."""
    try:
        return json.loads(text, strict=False)
    except Exception:
        pass
    text = re.sub(r'("(?:\\.|[^"\\])*")|//[^\n]*|/\*.*?\*/', lambda m: m.group(1) or "", text, flags=re.S)
    text = re.sub(r",(\s*[}\]])", r"\1", text)
    try:
        return json.loads(text, strict=False)
    except Exception:
        return None


def inflect(method_name):
    """The member name Mixin infers from an accessor or invoker method name."""
    m = ACCESSOR_NAME.match(method_name)
    if not m:
        return None
    part = m.group(2)
    return part if part.upper() == part else part[0].lower() + part[1:]


def strip_prefix(name, shadow):
    prefix = shadow.get("prefix", "shadow$")
    return name[len(prefix):] if name.startswith(prefix) else name


def inject_fits(handler, target):
    """True when an @Inject handler's parameters before its callback are all or none of the target's."""
    h, t = arg_types(handler.desc), arg_types(target.desc)
    callback = next((i for i, x in enumerate(h) if x[1:-1] in CALLBACKS), -1)
    if callback <= 0:
        return True
    if callback != len(t):
        return False
    for i, (a, b) in enumerate(zip(h, t)):
        # A @Coerce parameter accepts a subtype, so only an exact mismatch of the others is decisive.
        coerced = any(x.desc == COERCE for x in handler.param_annotations.get(i, []))
        if a != b and not (coerced and a.startswith("L") and b.startswith("L")):
            return False
    return True


def main():
    args = sys.argv[1:]
    loader = "fabric"
    if args and args[0] == "--loader":
        loader, args = args[1], args[2:]
    host = Host(args[0])
    check = Check(host, loader, sys.stdout)
    sys.stdout.write(HEADER + "\n")
    jars = []
    for path in args[1:]:
        if os.path.isdir(path):
            jars += sorted(os.path.join(path, f) for f in os.listdir(path) if f.endswith(".jar"))
        else:
            jars.append(path)
    for jar in jars:
        try:
            with open(jar, "rb") as f:
                check.scan_archive(os.path.basename(jar), f.read(), 0)
        except Exception as e:
            sys.stderr.write("skip %s: %s\n" % (jar, e))


if __name__ == "__main__":
    main()
