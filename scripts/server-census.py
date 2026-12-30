#!/usr/bin/env python3
"""Runs a mod set on a headless old server (the oracle) and on a new one, then blames each failure on a mod.

A link check says which references resolve. This census says what a real server does with the same mods: whether it
reaches Done, which mod stops it, and which ERROR and WARN lines are new compared with the old game. Usage, the
output columns and the NeoForge and Forge extension points are in scripts/server-census.md.

  python3 scripts/server-census.py plan    --old <server> --new <server> [options]
  python3 scripts/server-census.py run     --old <server> --new <server> --work <dir> [--mode all|each|bisect]
  python3 scripts/server-census.py analyze --log <console.log> [--oracle <console.log>] --mods <dir or jar>...
  python3 scripts/server-census.py report  --work <dir>
"""
import argparse
import collections
import fnmatch
import io
import json
import os
import re
import shlex
import shutil
import signal
import socket
import subprocess
import sys
import time
import zipfile

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PROBE_SOURCE_DIR = os.path.join(SCRIPT_DIR, "server-census-probe")

# Mod ids every run loads without testing them: the loader's API, Retromod and language adapters.
DEFAULT_BASE = ("fabric-api", "fabric", "retromod", "fabric-language-*")
# Ids the loader provides itself, so no jar has to.
BUILTIN_IDS = {"minecraft", "java", "fabricloader", "fabric-loader", "mixinextras"}
# Mods left out unless --allow names them.
DEFAULT_DENY = {"e4mc": "opens a public network tunnel when a server starts"}
# Console commands sent after Done. Text after " => " is a pattern to wait for before the next command.
DEFAULT_SMOKE = (
    "summon minecraft:pig 0 70 0",
    "summon minecraft:zombie 3 70 3",
    "summon minecraft:villager 5 70 5",
    "forceload add 0 0",
    "tick sprint 400 => Sprint completed",
    "reload",
    "save-all => Saved the game",
)
# Packages many mods bundle or that belong to the game and loader; a frame there names no mod.
SHARED_PACKAGES = (
    "java.", "javax.", "jdk.", "sun.", "kotlin.", "kotlinx.", "com.google.", "org.apache.", "io.netty.", "it.unimi.",
    "org.jetbrains.", "org.intellij.", "org.slf4j.", "org.objectweb.", "org.spongepowered.", "com.llamalad7.",
    "net.fabricmc.loader.", "net.minecraft.", "com.mojang.", "org.lwjgl.", "org.joml.", "com.electronwill.",
)
# Throwables that mean code could not link to a member or class.
LINKAGE = re.compile(r"(NoSuch(Method|Field)Error|NoClassDefFoundError|AbstractMethodError|"
                     r"IncompatibleClassChangeError|IllegalAccessError|VerifyError)")
# Fatal states. A run's status is the earliest one its log shows; this order breaks ties on one line.
SEVERITY = ("resolution", "start_crash", "watchdog", "run_crash", "timeout", "stop_hang", "exit", "expect_failed")

# Console line shapes: log records (with or without a logger name), Done, stack traces and thread dumps.
RECORD = re.compile(r"^\[(?P<time>[0-9:.]+)\] \[(?P<thread>.*?)/(?P<level>TRACE|DEBUG|INFO|WARN|ERROR|FATAL)\]"
                    r"(?: \((?P<logger>[^()]*)\))?:(?: (?P<msg>.*))?$")
DONE = re.compile(r"Done \(\d+(?:[.,]\d+)?s\)! For help")
MAIN_THREADS = re.compile(r"^\[[0-9:.]+\] \[(?:main|Server thread)/")
# Lines after which a server is going down on its own, so the runner only waits for it to exit.
FATAL_MARKERS = ("Failed to start the minecraft server", "Incompatible mods found!", "Considering it to be crashed",
                 'Exception in thread "main"')
HEADER = re.compile(r"^(?P<indent>\t*)(?P<rel>Caused by: |Suppressed: )?(?:Exception in thread \"[^\"]*\" )?"
                    r"(?P<type>[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)+)(?:: ?(?P<msg>.*))?$")
THROWABLE_NAME = re.compile(r"(?:Error|Exception|Throwable)(?:\$[\w$]+)?$")
MORE = re.compile(r"^\.\.\. \d+ (?:more|common frames omitted)$")
THREAD_HEAD = re.compile(r'^"(?P<name>[^"]+)"(?: |$)')
# Text in error messages that names a mod, a mixin config, a merged mixin handler or a class.
FROM_MOD = re.compile(r"from mod ([A-Za-z0-9_.\-]+)")
CONFIG_NAME = re.compile(r"([A-Za-z0-9_.\-/]+\.json)")
MOD_PAREN = re.compile(r"Mod '([^']*)' \(([A-Za-z0-9_.\-]+)\)")
PROVIDED_BY = re.compile(r"provided by '([A-Za-z0-9_.\-]+)'")
HANDLER = re.compile(r"\$[a-z]{3}\d{3}\$([a-z0-9_.\-]+)\$")
NAMED_CLASS = re.compile(r"(?:class|Could not initialize class|Mixin transformation of|accessor mixin|mixin) "
                         r"([A-Za-z_$][\w$]*(?:[./][A-Za-z_$][\w$]*)+)")
MENTIONED_CLASS = re.compile(r"\b((?:[a-z_][\w]*[./]){2,}[A-Z][\w$]*)")
RESOURCE_ID = re.compile(r"(?<![\w.:/\-])[a-z_][a-z0-9_.\-]*:[a-z0-9_.\-]+(?:/[a-z0-9_.\-]+)*(?![\w.])")


# ---- mod jars -------------------------------------------------------------------------------------------------------

class ModJar:
    """A mod jar and the metadata the census reads from it."""

    def __init__(self, path):
        self.path = os.path.abspath(path)
        self.file = os.path.basename(path)
        self.mod_id = None
        self.version = ""
        self.name = ""
        self.environment = "*"
        self.ids = set()
        self.depends = set()
        self.configs = set()
        self.classes = set()
        self.translated = False

    def to_json(self):
        return {"file": self.file, "path": self.path, "id": self.mod_id, "version": self.version, "name": self.name,
                "environment": self.environment, "translated": self.translated, "depends": sorted(self.depends)}


def lenient_json(text):
    """Parses JSON that may hold comments or trailing commas, as some fabric.mod.json files do."""
    try:
        return json.loads(text, strict=False)
    except ValueError:
        pass
    # Drop comments and trailing commas outside strings, then try once more.
    out, i, in_str = [], 0, False
    while i < len(text):
        c = text[i]
        if in_str:
            out.append(c)
            if c == "\\" and i + 1 < len(text):
                out.append(text[i + 1])
                i += 1
            elif c == '"':
                in_str = False
        elif c == '"':
            in_str = True
            out.append(c)
        elif text.startswith("//", i):
            while i < len(text) and text[i] != "\n":
                i += 1
            continue
        elif text.startswith("/*", i):
            end = text.find("*/", i + 2)
            i = len(text) if end < 0 else end + 2
            continue
        else:
            out.append(c)
        i += 1
    cleaned = re.sub(r",(\s*[}\]])", r"\1", "".join(out))
    try:
        return json.loads(cleaned, strict=False)
    except ValueError:
        return None


def read_text(path):
    with open(path, encoding="utf-8", errors="replace") as fh:
        return fh.read()


def _entry_text(zf, name):
    try:
        return zf.read(name).decode("utf-8", "replace")
    except KeyError:
        return None


def read_fabric_jar(path):
    """Reads a Fabric mod jar, nested jars included; returns None for anything that is not a Fabric mod."""
    try:
        with zipfile.ZipFile(path) as zf:
            text = _entry_text(zf, "fabric.mod.json")
            meta = lenient_json(text) if text else None
            if not isinstance(meta, dict) or not meta.get("id"):
                return None
            jar = ModJar(path)
            jar.mod_id = str(meta["id"])
            jar.version = str(meta.get("version", ""))
            jar.name = str(meta.get("name", "") or jar.mod_id)
            jar.environment = str(meta.get("environment", "*") or "*")
            depends = meta.get("depends") or {}
            jar.depends = {str(k) for k in (depends if isinstance(depends, (dict, list)) else [])}
            # Retromod stamps its manifest keys or embeds its helpers under com/retromod/embedded/.
            manifest = _entry_text(zf, "META-INF/MANIFEST.MF") or ""
            jar.translated = "\nRetromod-" in "\n" + manifest or any(
                n.startswith("com/retromod/embedded/") for n in zf.namelist())
            _collect_contents(jar, zf, meta, 0)
            return jar
    except (OSError, zipfile.BadZipFile, ValueError):
        return None


def _collect_contents(jar, zf, meta, depth):
    """Adds the ids, mixin configs and classes of one jar level, then of its nested jars."""
    if isinstance(meta, dict) and meta.get("id"):
        jar.ids.add(str(meta["id"]))
        jar.ids.update(str(p) for p in (meta.get("provides") or []) if isinstance(p, str))
        for entry in meta.get("mixins") or []:
            config = entry.get("config") if isinstance(entry, dict) else entry
            if isinstance(config, str):
                jar.configs.add(config)
    for name in zf.namelist():
        if name.endswith(".class") and not name.startswith("META-INF/"):
            cls = name[:-6].replace("/", ".")
            if not cls.startswith(SHARED_PACKAGES) and not cls.endswith(("module-info", "package-info")):
                jar.classes.add(cls)
        elif name.startswith("META-INF/jars/") and name.endswith(".jar") and depth < 4:
            try:
                nested = zipfile.ZipFile(io.BytesIO(zf.read(name)))
            except (zipfile.BadZipFile, ValueError, KeyError):
                continue
            with nested:
                text = _entry_text(nested, "fabric.mod.json")
                _collect_contents(jar, nested, lenient_json(text) if text else None, depth + 1)


def list_jars(path):
    """Jar paths in a folder (not recursive), or the one jar given."""
    if os.path.isfile(path):
        return [os.path.abspath(path)]
    if not os.path.isdir(path):
        return []
    return sorted(os.path.join(path, n) for n in os.listdir(path) if n.endswith(".jar") and not n.startswith("."))


def initials(name):
    words = re.findall(r"[A-Za-z0-9]+", name or "")
    return "".join(w[0] for w in words).lower() if len(words) >= 2 else None


class ModIndex:
    """Maps classes, packages, mod ids, mixin configs and names to the jar that ships them."""

    def __init__(self, jars, base_files=()):
        self.jars = {j.file: j for j in jars}
        self.base = set(base_files)
        self.by_class = {}
        self.by_package = collections.defaultdict(set)
        self.by_id = {}
        self.by_config = {}
        self.by_tag = {}
        # Own ids win over the ids a jar provides or nests.
        for j in jars:
            self.by_id.setdefault(j.mod_id, j.file)
        for j in jars:
            for mod_id in j.ids:
                self.by_id.setdefault(mod_id, j.file)
            for cls in j.classes:
                self.by_class.setdefault(cls, set()).add(j.file)
                self.by_package[cls.rpartition(".")[0]].add(j.file)
            for config in j.configs:
                self.by_config.setdefault(config, j.file)
                self.by_config.setdefault(config.rsplit("/", 1)[-1], j.file)
        # Log tags like [REI] or [voicechat] name a mod by id, name or the initials of its name.
        counts = collections.Counter()
        tags = []
        for j in jars:
            for tag in {j.mod_id.lower(), j.name.lower(), j.name.lower().replace(" ", ""), initials(j.name)}:
                if tag and len(tag) >= 2:
                    tags.append((tag, j.file))
                    counts[tag] += 1
        for tag, file in tags:
            if counts[tag] == 1:
                self.by_tag[tag] = file

    def is_tested(self, file):
        return file is not None and file not in self.base

    def owner_of_class(self, name):
        name = name.replace("/", ".")
        while True:
            files = self.by_class.get(name)
            if files:
                return self._pick(files)
            if "$" not in name:
                return None
            name = name.rsplit("$", 1)[0]

    def owner_of_package(self, name):
        parts = name.split(".")
        for size in range(len(parts), 1, -1):
            files = self.by_package.get(".".join(parts[:size]))
            if files and len(files) == 1:
                return next(iter(files))
        return None

    def owner_of_id(self, mod_id):
        return self.by_id.get(mod_id)

    def owner_of_tag(self, tag):
        tag = tag.strip().lower()
        if tag in ("stdout", "stderr"):
            return None
        hit = self.by_tag.get(tag)
        if hit is None:
            head = re.split(r"[-\s:/]", tag, maxsplit=1)[0]
            hit = self.by_tag.get(head)
        return hit

    def owner_of_logger(self, logger):
        if not logger:
            return None
        if "." in logger and not logger.startswith(SHARED_PACKAGES):
            return self.owner_of_class(logger) or self.owner_of_package(logger)
        return self.owner_of_tag(logger)

    def _pick(self, files):
        tested = sorted(f for f in files if f not in self.base)
        return tested[0] if tested else sorted(files)[0]


# ---- log parsing ----------------------------------------------------------------------------------------------------

class Throwable:
    """An exception from a printed stack trace, with its frames, causes and suppressed exceptions."""

    def __init__(self, kind, message, line_no):
        self.kind = kind
        self.message = message or ""
        self.line_no = line_no
        self.frames = []
        self.cause = None
        self.suppressed = []

    def chain(self):
        out, node = [], self
        while node is not None and len(out) < 64:
            out.append(node)
            node = node.cause
        return out

    def short(self):
        """The deepest cause as 'Type: message', which is usually the real error."""
        deepest = self.chain()[-1]
        text = deepest.kind.rsplit(".", 1)[-1]
        return (text + ": " + deepest.message).strip()[:300] if deepest.message else text


class Record:
    """One log line with its level, thread and message, and the raw lines printed after it."""

    def __init__(self, line_no, time_text, thread, level, logger, message):
        self.line_no = line_no
        self.time = time_text
        self.thread = thread
        self.level = level
        self.logger = logger or ""
        self.message = message or ""
        self.extra = []
        self.throwables = []


def parse_frame(line):
    """Returns (class, method, source) for an 'at ...' stack line, without loader, module and hidden-class parts."""
    text = line.strip()
    if not text.startswith("at "):
        return None
    body = text[3:]
    paren = body.find("(")
    if paren < 0:
        return None
    head = re.sub(r"/0x[0-9a-fA-F]+", "", body[:paren]).rsplit("/", 1)[-1]
    if "." not in head:
        return None
    cls, method = head.rsplit(".", 1)
    return cls, method, body[paren + 1:].rstrip(")")


def parse_header(line):
    m = HEADER.match(line)
    if not m or not THROWABLE_NAME.search(m.group("type")):
        return None
    return len(m.group("indent")), m.group("rel"), m.group("type"), m.group("msg")


def parse_throwables(numbered_lines):
    """Builds exception trees from stack trace lines: causes chain at one indent, suppressed ones a tab deeper."""
    roots, at_indent, last = [], {}, None
    for line_no, raw in numbered_lines:
        line = raw.rstrip("\r\n")
        stripped = line.strip()
        if stripped.startswith("at ") and last is not None:
            frame = parse_frame(stripped)
            if frame:
                last.frames.append(frame)
            continue
        if last is not None and MORE.match(stripped):
            continue
        head = parse_header(line)
        if head is None:
            at_indent, last = {}, None
            continue
        indent, relation, kind, message = head
        node = Throwable(kind, message, line_no)
        if relation == "Caused by: " and indent in at_indent:
            at_indent[indent].cause = node
        elif relation == "Suppressed: " and indent - 1 in at_indent:
            at_indent[indent - 1].suppressed.append(node)
        else:
            roots.append(node)
            at_indent = {}
        at_indent[indent] = node
        for deeper in [k for k in at_indent if k > indent]:
            del at_indent[deeper]
        last = node
    return roots


def parse_records(lines):
    """Splits a console log into records; lines without a log prefix belong to the record before them."""
    records = []
    current = Record(0, "", "", "RAW", "", "")
    for line_no, line in enumerate(lines, 1):
        m = RECORD.match(line)
        if m:
            if current.extra or current.level != "RAW":
                records.append(current)
            msg = m.group("msg") or ""
            # System.out and System.err come through log4j with a stream tag; the tag names no mod.
            msg = re.sub(r"^\[(?:STDOUT|STDERR)\]: ", "", msg)
            current = Record(line_no, m.group("time"), m.group("thread"), m.group("level"), m.group("logger"), msg)
        else:
            current.extra.append((line_no, line))
    if current.extra or current.level != "RAW":
        records.append(current)
    for rec in records:
        head = [(rec.line_no, rec.message)] if parse_header(rec.message) else []
        rec.throwables = parse_throwables(head + rec.extra)
    return records


def parse_thread_dumps(lines, start=0):
    """Thread name to frames from thread dumps after a line; a later dump of the same thread replaces an earlier one."""
    threads, current = collections.OrderedDict(), None
    for line in lines[start:]:
        head = THREAD_HEAD.match(line)
        if head:
            current = head.group("name")
            threads[current] = []
            continue
        if current is None:
            continue
        frame = parse_frame(line)
        if frame:
            threads[current].append(frame)
        elif line.strip().startswith(("java.lang.Thread.State", "- ")) or not line.strip():
            continue
        else:
            current = None
    return threads


# ---- attribution ----------------------------------------------------------------------------------------------------

def blame(file, how, detail):
    return {"mod": file, "how": how, "detail": (detail or "")[:300]}


def blame_text(text, index, strong_only=False):
    """Finds a mod named in message text: 'from mod', mixin configs, class names, then tags and mentions."""
    if not text:
        return None
    for m in FROM_MOD.finditer(text):
        hit = index.owner_of_id(m.group(1))
        if hit:
            return blame(hit, "names its mod", m.group(0))
    for m in CONFIG_NAME.finditer(text):
        hit = index.by_config.get(m.group(1)) or index.by_config.get(m.group(1).rsplit("/", 1)[-1])
        if hit:
            return blame(hit, "names its mixin config", m.group(1))
    for m in NAMED_CLASS.finditer(text):
        hit = index.owner_of_class(m.group(1))
        if hit:
            return blame(hit, "names its class", m.group(1))
    for m in MOD_PAREN.finditer(text):
        hit = index.owner_of_id(m.group(2))
        if hit:
            return blame(hit, "names its mod", m.group(0))
    if strong_only:
        return None
    tag = re.match(r"^\[([^\]]{2,40})\]", text)
    if tag and index.owner_of_tag(tag.group(1)):
        return blame(index.owner_of_tag(tag.group(1)), "log tag", "[" + tag.group(1) + "]")
    for m in MENTIONED_CLASS.finditer(text):
        hit = index.owner_of_class(m.group(1))
        if hit:
            return blame(hit, "mentions its class", m.group(1))
    return None


def blame_frames(frames, index):
    """The innermost mod on a stack: a mod class or a mixin handler merged into a game class; tested mods first."""
    fallback = None
    for cls, method, _ in frames:
        handler = HANDLER.search(method)
        hit = index.owner_of_id(handler.group(1)) if handler else None
        how = "mixin handler on the stack" if hit else None
        if not hit and not cls.startswith(SHARED_PACKAGES):
            hit = index.owner_of_class(cls)
            how = "class on the stack"
        if not hit:
            continue
        found = blame(hit, how, cls + "." + method)
        if index.is_tested(hit):
            return found
        fallback = fallback or found
    return fallback


def blame_chain(root, index):
    """Blames one exception chain: text that names a mod in any cause first, then the deepest cause's frames."""
    chain = root.chain()
    for node in reversed(chain):
        hit = blame_text(node.message, index, strong_only=True)
        if hit:
            return hit
    fallback = None
    for node in reversed(chain):
        hit = blame_frames(node.frames, index)
        if hit and index.is_tested(hit["mod"]):
            return hit
        fallback = fallback or hit
    for node in chain:
        m = PROVIDED_BY.search(node.message)
        if m and index.owner_of_id(m.group(1)):
            hit = blame(index.owner_of_id(m.group(1)), "entrypoint provider", m.group(0))
            if index.is_tested(hit["mod"]) or fallback is None:
                return hit
    return fallback


def blame_record(rec, index):
    """Blames one log record: a mod its message names, then its stack, then weaker hints and its logger name."""
    # A mixin failure names its mod in the message, while the stack shows whichever mod loaded the target first.
    hit = blame_text(rec.message, index, strong_only=True)
    if hit:
        return hit
    for root in rec.throwables:
        hit = blame_chain(root, index)
        if hit:
            return hit
    hit = blame_text(rec.message, index)
    if hit:
        return hit
    owner = index.owner_of_logger(rec.logger)
    return blame(owner, "logger name", rec.logger) if owner else None


# ---- run analysis ---------------------------------------------------------------------------------------------------

def failure(kind, hit, summary, line_no, victim=None, suspects=None):
    out = {"kind": kind, "mod": hit["mod"] if hit else None, "how": hit["how"] if hit else "unattributed",
           "evidence": hit["detail"] if hit else "", "summary": (summary or "")[:300], "line": line_no}
    if victim and hit and victim != hit["mod"]:
        out["victim"] = victim
    # A failure inside Retromod's own classes, embedded or not, is a Retromod bug rather than a mod gap.
    if "com.retromod." in out["evidence"]:
        out["retromod_code"] = True
    if suspects:
        out["suspects"] = suspects
    return out


def _victim(root, index):
    """The tested mod whose code was running when another mod's failure surfaced, from the stack or the provider."""
    # The outermost mod frame is the code that called in, such as the entrypoint that was running.
    for node in root.chain():
        hit = blame_frames(list(reversed(node.frames)), index)
        if hit and index.is_tested(hit["mod"]):
            return hit["mod"]
    m = PROVIDED_BY.search(root.message)
    return index.owner_of_id(m.group(1)) if m else None


def _chain_failures(kind, root, index):
    """One failure for the exception chain and one for each exception Fabric gathered as suppressed."""
    out = [failure(kind, blame_chain(root, index), root.short(), root.line_no, _victim(root, index))]
    for node in root.chain():
        for extra in node.suppressed:
            out.append(failure(kind, blame_chain(extra, index), extra.short(), extra.line_no, _victim(extra, index)))
    return out


def _resolution_failures(rec, index):
    out = []
    for line_no, line in [(rec.line_no, rec.message)] + rec.extra:
        if "Mod '" not in line or not re.search(r"requires|incompatible|conflicts|breaks", line):
            continue
        m = MOD_PAREN.search(line)
        hit = index.owner_of_id(m.group(2)) if m else None
        out.append(failure("resolution", blame(hit, "named by the loader", m.group(0)) if hit else None,
                           line.strip(), line_no))
    return out or [failure("resolution", None, rec.message, rec.line_no)]


def _linkage_suspects(records, before_line, index):
    """Tested mods whose code hit a linkage error earlier in the log, often on a worker thread a hang waits for."""
    found = []
    for rec in records:
        if rec.line_no >= before_line:
            break
        for root in rec.throwables:
            if any(LINKAGE.search(n.kind) for n in root.chain()):
                hit = blame_chain(root, index)
                if hit and index.is_tested(hit["mod"]) and hit["mod"] not in found:
                    found.append(hit["mod"])
    return found


def _hang_failure(kind, frames_by_thread, records, line_no, index, summary):
    """Blames a hang on the innermost tested-mod frame of the server thread, or of main before the server starts."""
    hit, where = None, ""
    for name in ("Server thread", "main"):
        frames = frames_by_thread.get(name)
        if not frames:
            continue
        found = blame_frames(frames, index)
        if found and index.is_tested(found["mod"]):
            found["detail"] = name + ": " + found["detail"]
            hit = found
            break
        where = where or name + " at " + ", ".join(c + "." + m for c, m, _ in frames[:3])
    # Other threads stay out: an idle mod thread in a dump says nothing about what the server waits for.
    out = failure(kind, hit, summary, line_no, suspects=_linkage_suspects(records, line_no, index))
    if hit is None and where:
        out["evidence"] = where
    return out


def is_ok(result):
    return result.get("status") == "ok"


def analyze_lines(lines, index, expect=None, exit_info=None):
    """Reads one console log: how far the server got, its fatal failures, and its first error."""
    exit_info = exit_info or {}
    records = parse_records(lines)
    done_line = next((i + 1 for i, line in enumerate(lines) if DONE.search(line)), None)
    events = []

    # Fatal states the log states outright.
    for rec in records:
        msg = rec.message
        if msg.startswith("Incompatible mods found!") or (
                rec.level == "RAW" and any("incompatible" in t.message.lower() for t in rec.throwables)):
            events.append((rec.line_no, "resolution", _resolution_failures(rec, index)))
        elif "Failed to start the minecraft server" in msg:
            fails = [f for root in rec.throwables for f in _chain_failures("start_crash", root, index)]
            events.append((rec.line_no, "start_crash", fails or [failure("start_crash", None, msg, rec.line_no)]))
        elif "Encountered an unexpected exception" in msg or "Exception in server tick loop" in msg:
            fails = [f for root in rec.throwables for f in _chain_failures("run_crash", root, index)]
            events.append((rec.line_no, "run_crash", fails or [failure("run_crash", None, msg, rec.line_no)]))
        elif "Considering it to be crashed" in msg:
            watchdog = next((t for t in rec.throwables if t.message.startswith("Watchdog")), None)
            frames = {"Server thread": watchdog.frames} if watchdog else parse_thread_dumps(lines, rec.line_no)
            events.append((rec.line_no, "watchdog",
                           [_hang_failure("watchdog", frames, records, rec.line_no, index, msg)]))
        # A crash in the launcher's main thread prints no log prefix at all.
        for line_no, line in rec.extra:
            if line.startswith('Exception in thread "main"'):
                roots = [t for t in rec.throwables if t.line_no == line_no]
                fails = [f for root in roots for f in _chain_failures("start_crash", root, index)]
                events.append((line_no, "start_crash", fails or [failure("start_crash", None, line, line_no)]))

    # Fatal states only the runner saw: no Done in time, no exit after stop, or a bad exit code.
    if exit_info.get("timeout"):
        dump = parse_thread_dumps(lines, exit_info.get("dump_line", 0))
        events.append((len(lines), "timeout", [_hang_failure("timeout", dump, records, len(lines), index,
                                                             str(exit_info.get("limit", "no Done in time")))]))
    if exit_info.get("stop_hang"):
        dump = parse_thread_dumps(lines, exit_info.get("dump_line", 0))
        events.append((len(lines), "stop_hang", [_hang_failure("stop_hang", dump, records, len(lines), index,
                                                               "did not exit after stop")]))
    if not events and done_line is None and exit_info.get("exited"):
        events.append((len(lines), "exit", [failure("exit", None, "exited with code %s before Done"
                                                     % exit_info.get("code"), len(lines))]))

    expect_ok = None
    if expect:
        expect_ok = any(_expect_match(expect, line) for line in lines)
        if not expect_ok and not events:
            events.append((len(lines), "expect_failed", [failure("expect_failed", None, "missing: " + expect, 0)]))

    events.sort(key=lambda e: (e[0], SEVERITY.index(e[1])))
    status = events[0][1] if events else ("ok" if done_line else "exit")
    failures = [f for _, _, fs in events for f in fs]
    first_error = next((r for r in records if r.level in ("ERROR", "FATAL")), None)
    return {
        "status": status,
        "done": done_line is not None,
        "failures": failures,
        "expect_ok": expect_ok,
        "first_error": describe_record(first_error, index) if first_error else None,
        "levels": dict(collections.Counter(r.level for r in records if r.level in ("WARN", "ERROR", "FATAL"))),
    }, records


def _expect_match(expect, line):
    if expect.startswith("re:"):
        return re.search(expect[3:], line) is not None
    return expect in line


def describe_record(rec, index):
    hit = blame_record(rec, index)
    text = rec.message
    if rec.throwables:
        text = (text + " | " + rec.throwables[0].short()).strip(" |")
    return {"line": rec.line_no, "level": rec.level, "text": text[:400], "mod": hit["mod"] if hit else None,
            "how": hit["how"] if hit else "unattributed"}


# ---- templates and the oracle diff ----------------------------------------------------------------------------------

def normalize(text):
    """Removes run-specific details (hashes, numbers, ids, paths) so the same problem on two runs compares equal."""
    s = re.sub(r"@[0-9a-fA-F]{4,}\b", "@#", text)
    s = re.sub(r"\b0x[0-9a-fA-F]+\b", "0x#", s)
    s = re.sub(r"\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b", "<uuid>", s)
    s = re.sub(r"\$[a-z]{3}\d{3}\$", "$mixin$", s)
    s = re.sub(r"(?<![\w])(?:/[\w.\-+@]+){2,}/?", "<path>", s)
    s = RESOURCE_ID.sub("<id>", s)
    s = re.sub(r"(?<![\w.])\d+(?:[.,]\d+)*", "#", s)
    return re.sub(r"\s+", " ", s).strip()[:400]


def classify(rec):
    """Sorts WARN and ERROR records into kinds; None for anything quieter."""
    if rec.level not in ("WARN", "ERROR", "FATAL"):
        return None
    msg = rec.message
    if "retromod/stripped/" in msg:
        return "mixin_stripped"
    if (msg.startswith("Mixin apply") or "Critical injection failure" in msg
            or any("spongepowered" in n.kind for t in rec.throwables for n in t.chain())):
        return "mixin_failed"
    if msg.startswith("@Mixin target ") and "was not found" in msg:
        return "mixin_target_missing"
    if msg.startswith("Error loading class: "):
        return "class_probe"
    if msg.startswith("Reference map ") and "could not be read" in msg:
        return "refmap"
    if rec.throwables:
        return "exception"
    return "log"


def template_key(rec, kind):
    text = rec.message
    if rec.throwables:
        text += " | " + rec.throwables[0].short()
    return "%s\t%s\t%s" % (kind, rec.level, normalize(text))


def template_counts(records, index):
    """Counts each normalized WARN and ERROR template, with its first record and the mod it points at."""
    counts, first = collections.Counter(), {}
    for rec in records:
        kind = classify(rec)
        if kind is None:
            continue
        key = template_key(rec, kind)
        counts[key] += 1
        if key not in first:
            hit = blame_record(rec, index)
            first[key] = {"line": rec.line_no, "example": (rec.message + (" | " + rec.throwables[0].short()
                                                                          if rec.throwables else ""))[:400],
                          "mod": hit["mod"] if hit else None}
    return counts, first


def diff_templates(new_counts, new_first, old_counts, old_first):
    """Compares template counts: new (only on the new game), more (at least twice as often), same, or gone."""
    rows = []
    for key in sorted(set(new_counts) | set(old_counts)):
        kind, level, text = key.split("\t", 2)
        n, o = new_counts.get(key, 0), old_counts.get(key, 0)
        if n and not o:
            status = "new"
        elif o and not n:
            status = "gone"
        elif n >= 2 * o and n - o >= 3:
            status = "more"
        else:
            status = "same"
        first = new_first.get(key) or old_first.get(key) or {}
        rows.append({"kind": kind, "level": level, "status": status, "new": n, "old": o, "template": text,
                     "example": first.get("example", ""), "mod": first.get("mod"), "line": first.get("line")})
    return rows


def first_new_error(records, rows):
    """The first ERROR record whose template the oracle does not show as often."""
    changed = {(r["kind"], r["level"], r["template"]) for r in rows if r["status"] in ("new", "more")}
    for rec in records:
        kind = classify(rec)
        if kind and rec.level in ("ERROR", "FATAL"):
            parts = tuple(template_key(rec, kind).split("\t", 2))
            if parts in changed:
                return rec
    return None


# ---- loaders --------------------------------------------------------------------------------------------------------

class FabricProfile:
    """Reads fabric.mod.json and starts a Fabric dedicated server headless."""
    name = "fabric"
    builtin_ids = BUILTIN_IDS

    def read_mod(self, path):
        return read_fabric_jar(path)

    def launch(self, server_dir, game_dir, cache_dir):
        """Java options, classpath and main class for one server folder; raises CensusError for an unknown layout."""
        props = ["-DbundlerRepoDir=" + cache_dir]
        lib = os.path.join(server_dir, "lib")
        game_txt = os.path.join(server_dir, "game.jar.txt")
        # Layout 1: loader libraries in lib/ and the vanilla server jar named in game.jar.txt.
        if os.path.isdir(lib) and os.path.isfile(game_txt):
            game_jar = read_text(game_txt).strip()
            game_jar = game_jar if os.path.isabs(game_jar) else os.path.join(server_dir, game_jar)
            jars = list_jars(lib)
            main = "net.fabricmc.loader.impl.launch.knot.KnotServer"
            if not any(_has_class(j, main) for j in jars):
                main = "net.fabricmc.loader.launch.knot.KnotServer"
            return props + ["-Dfabric.gameJarPath=" + game_jar, "-cp", os.pathsep.join(jars), main, "nogui"]
        # Layout 2: the Fabric installer's server folder with fabric-server-launch.jar.
        launch_jar = os.path.join(server_dir, "fabric-server-launch.jar")
        if os.path.isfile(launch_jar):
            server_jar = "server.jar"
            settings = os.path.join(server_dir, "fabric-server-launcher.properties")
            if os.path.isfile(settings):
                for line in read_text(settings).splitlines():
                    if line.startswith("serverJar="):
                        server_jar = line.split("=", 1)[1].strip()
            server_jar = server_jar if os.path.isabs(server_jar) else os.path.join(server_dir, server_jar)
            with open(os.path.join(game_dir, "fabric-server-launcher.properties"), "w") as fh:
                fh.write("serverJar=" + server_jar.replace("\\", "/") + "\n")
            return props + ["-Dfabric.gameJarPath=" + server_jar, "-jar", launch_jar, "nogui"]
        raise CensusError("%s is not a Fabric server folder the census can start: it needs lib/ with "
                          "game.jar.txt, or fabric-server-launch.jar from the Fabric installer" % server_dir)


class ForgeFamilyProfile:
    """Placeholder for NeoForge and Forge; scripts/server-census.md lists what each one still needs."""

    def __init__(self, name):
        self.name = name
        self.builtin_ids = {"minecraft", "forge", "neoforge", "javafml", "lowcodefml", "mcp"}

    def read_mod(self, path):
        raise CensusError("the %s profile is not built yet: see 'NeoForge and Forge' in scripts/server-census.md"
                          % self.name)

    def launch(self, server_dir, game_dir, cache_dir):
        raise CensusError("the %s profile is not built yet: see 'NeoForge and Forge' in scripts/server-census.md"
                          % self.name)


PROFILES = {"fabric": FabricProfile, "neoforge": lambda: ForgeFamilyProfile("neoforge"),
            "forge": lambda: ForgeFamilyProfile("forge")}


def _has_class(jar, cls):
    try:
        with zipfile.ZipFile(jar) as zf:
            zf.getinfo(cls.replace(".", "/") + ".class")
            return True
    except (KeyError, OSError, zipfile.BadZipFile):
        return False


class CensusError(Exception):
    """A problem with the census inputs that the user can fix."""


# ---- the plan -------------------------------------------------------------------------------------------------------

class Pair:
    """One mod: its original jar on the old server, its translated jar on the new one, and whether it runs."""

    def __init__(self, key, old, new):
        self.key = key
        self.old = old
        self.new = new
        self.status = "candidate"
        self.reason = ""

    def jar(self, side):
        return self.old if side == "old" else self.new

    def requires(self):
        """Ids the mod needs on either side; the original's list is the truth, the translation may relax it."""
        out = set()
        for jar in (self.old, self.new):
            if jar:
                out |= jar.depends
        return out - BUILTIN_IDS


def _matches(jar, patterns):
    return any(fnmatch.fnmatch(jar.mod_id, p) or fnmatch.fnmatch(jar.file, p) for p in patterns)


def version_key(version):
    """Orders loose version strings: numbers compare as numbers and rank above words like beta."""
    return tuple((1, int(part), "") if part.isdigit() else (0, 0, part.lower())
                 for part in re.findall(r"\d+|[A-Za-z]+", version or ""))


class Plan:
    """Which mods each side loads in every run, which it tests, and why the rest are left out."""

    def __init__(self, profile, old_jars, new_jars, base_patterns, only=(), skip=(), allow=(), extra_base=None):
        self.profile = profile
        self.notes = []
        self.base = {"old": [], "new": []}
        self.pairs = []
        self.not_mods = {"old": [], "new": []}
        sides = {"old": old_jars, "new": new_jars}
        tested = {"old": {}, "new": {}}
        for side, paths in sides.items():
            base = {}
            for path in paths:
                jar = profile.read_mod(path)
                if jar is None:
                    self.not_mods[side].append(os.path.basename(path))
                else:
                    # A loader loads one jar per mod id, so the newest version of a duplicate wins.
                    pool = base if _matches(jar, base_patterns) else tested[side]
                    kept = pool.get(jar.mod_id)
                    if kept is not None:
                        newer, older = (jar, kept) if version_key(jar.version) > version_key(kept.version) \
                            else (kept, jar)
                        self.notes.append("%s: %s has the same mod id as %s and is left out"
                                          % (side, older.file, newer.file))
                        jar = newer
                    pool[jar.mod_id] = jar
            self.base[side] = sorted(base.values(), key=lambda j: j.file)
            for jar in (extra_base or {}).get(side, []):
                self.base[side].append(jar)
        # Pair originals with translations by mod id.
        for key in sorted(set(tested["old"]) | set(tested["new"])):
            self.pairs.append(Pair(key, tested["old"].get(key), tested["new"].get(key)))
        base_ids = {side: {i for j in self.base[side] for i in j.ids} for side in sides}
        self.base_ids = base_ids
        for pair in self.pairs:
            self._first_reason(pair, base_ids, skip, allow)
        self._drop_missing_dependencies(base_ids)
        if only:
            self._narrow_to(only)

    def _first_reason(self, pair, base_ids, skip, allow):
        jars = [j for j in (pair.old, pair.new) if j]
        if pair.old is None or pair.new is None:
            return self._leave(pair, "only on the %s side" % ("new" if pair.old is None else "old"))
        if any(_matches(j, skip) for j in jars):
            return self._leave(pair, "named by --skip")
        if pair.key in DEFAULT_DENY and pair.key not in allow:
            return self._leave(pair, "denied: %s (pass --allow %s to run it)" % (DEFAULT_DENY[pair.key], pair.key))
        if any(j.environment == "client" for j in jars):
            return self._leave(pair, "client only")
        for side in ("old", "new"):
            if pair.key in base_ids[side]:
                return self._leave(pair, "same mod id as a base mod on the %s side" % side)

    def _drop_missing_dependencies(self, base_ids):
        """Leaves out mods whose required mods are in neither the base nor the other candidates, until stable."""
        changed = True
        while changed:
            changed = False
            for side in ("old", "new"):
                have = set(base_ids[side]) | set(self.profile.builtin_ids)
                for pair in self.candidates():
                    have |= pair.jar(side).ids
                for pair in self.candidates():
                    missing = sorted(i for i in pair.requires() if i not in have)
                    if missing:
                        self._leave(pair, "needs %s, which is not in the %s mod set" % (", ".join(missing), side))
                        changed = True

    def _narrow_to(self, only):
        """Tests only the named mods; the mods they require stay as support, loaded but never tested."""
        named = [p.key for p in self.candidates() if any(_matches(j, only) for j in (p.old, p.new))]
        needed = self.closure(named, "old") | self.closure(named, "new")
        for pair in self.candidates():
            if pair.key in named:
                continue
            if pair.key in needed:
                pair.status, pair.reason = "support", "required by a mod named by --only"
            else:
                self._leave(pair, "not named by --only")

    @staticmethod
    def _leave(pair, reason):
        pair.status = "skipped"
        pair.reason = reason

    def candidates(self):
        """Mods that can load: the tested ones and the support mods they require."""
        return [p for p in self.pairs if p.status in ("candidate", "support")]

    def tested(self):
        return [p for p in self.pairs if p.status == "candidate"]

    def by_key(self):
        return {p.key: p for p in self.pairs}

    def closure(self, keys, side):
        """The keys plus every candidate they require, transitively; base mods already provide their ids."""
        provider = {}
        for pair in self.candidates():
            for mod_id in pair.jar(side).ids - self.base_ids[side]:
                provider.setdefault(mod_id, pair.key)
        out, todo = set(), list(keys)
        lookup = self.by_key()
        while todo:
            key = todo.pop()
            if key in out:
                continue
            out.add(key)
            for need in lookup[key].requires():
                if need in provider and provider[need] not in out:
                    todo.append(provider[need])
        return out

    def dependents(self, key, keys, side):
        """Keys in a set that require the given mod, transitively."""
        lookup = self.by_key()
        gone, changed = {key}, True
        while changed:
            changed = False
            # An id a base mod or a remaining mod also provides is still there, such as a nested Fabric API copy.
            kept_ids = self.base_ids[side] | {i for k in keys if k not in gone for i in lookup[k].jar(side).ids}
            gone_ids = {i for g in gone for i in lookup[g].jar(side).ids} - kept_ids
            for k in keys:
                if k not in gone and lookup[k].requires() & gone_ids:
                    gone.add(k)
                    changed = True
        return gone - {key}

    def to_json(self):
        return {"base": {s: [j.file for j in js] for s, js in self.base.items()},
                "base_paths": {s: [j.path for j in js] for s, js in self.base.items()},
                "not_mods": self.not_mods, "notes": self.notes,
                "pairs": [{"key": p.key, "status": p.status, "reason": p.reason,
                           "old": p.old.to_json() if p.old else None,
                           "new": p.new.to_json() if p.new else None} for p in self.pairs]}


# ---- running a server -----------------------------------------------------------------------------------------------

LOG4J_CONFIG = """<?xml version="1.0" encoding="UTF-8"?>
<!-- Console only, with the logger name, so the census can tie a line to the mod that logged it. -->
<Configuration status="WARN">
    <Appenders>
        <Console name="SysOut" target="SYSTEM_OUT">
            <PatternLayout pattern="[%d{HH:mm:ss}] [%t/%level] (%c): %msg{nolookups}%n"/>
        </Console>
    </Appenders>
    <Loggers>
        <Root level="info">
            <filters>
                <MarkerFilter marker="NETWORK_PACKETS" onMatch="DENY" onMismatch="NEUTRAL"/>
            </filters>
            <AppenderRef ref="SysOut"/>
        </Root>
    </Loggers>
</Configuration>
"""

# Blocks every outbound connection except to this machine, including DNS through mDNSResponder (macOS only).
MACOS_SANDBOX = ('(version 1)(allow default)(deny network-outbound)'
                 '(allow network-outbound (remote ip "localhost:*"))'
                 '(deny network-outbound (remote unix-socket (path-literal "/private/var/run/mDNSResponder")))')


def free_port():
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def write_properties(source, target, port):
    """Copies server.properties with the census overrides: loopback only, offline, no remote consoles."""
    overrides = {"server-port": str(port), "server-ip": "127.0.0.1", "online-mode": "false", "enable-rcon": "false",
                 "enable-query": "false", "management-server-enabled": "false"}
    lines = read_text(source).splitlines() if os.path.isfile(source) else []
    out, seen = [], set()
    for line in lines:
        key = line.split("=", 1)[0].strip()
        if key in overrides:
            out.append(key + "=" + overrides[key])
            seen.add(key)
        else:
            out.append(line)
    out += [k + "=" + v for k, v in overrides.items() if k not in seen]
    with open(target, "w") as fh:
        fh.write("\n".join(out) + "\n")


class ServerSession:
    """Drives one server process: waits for Done, sends commands, stops it, and kills it by exact PID if it hangs."""

    def __init__(self, proc, log_path, pid_path, args):
        self.proc = proc
        self.log_path = log_path
        self.pid_path = pid_path
        self.args = args
        self.lines = []
        self.partial = ""
        self.offset = 0
        self.pid = None
        self.info = {}

    def read_new(self):
        try:
            with open(self.log_path, "rb") as fh:
                fh.seek(self.offset)
                data = fh.read()
        except OSError:
            return
        if not data:
            return
        self.offset += len(data)
        text = self.partial + data.decode("utf-8", "replace")
        parts = text.split("\n")
        self.partial = parts.pop()
        self.lines.extend(p.rstrip("\r") for p in parts)

    def alive(self):
        return self.proc.poll() is None

    def signal(self, sig):
        """Signals the Java process only, by the PID it wrote itself; never a pattern match."""
        if self.pid is None:
            return
        try:
            os.kill(self.pid, sig)
        except OSError:
            pass

    def wait_exit(self, seconds):
        end = time.time() + seconds
        while time.time() < end and self.alive():
            time.sleep(0.5)
            self.read_new()
        return not self.alive()

    def dump_and_stop(self, reason):
        """Asks the JVM for a thread dump, then stops it: stop command, SIGTERM, SIGKILL."""
        self.read_new()
        self.info["dump_line"] = len(self.lines)
        self.info[reason] = True
        self.signal(signal.SIGQUIT)
        time.sleep(3)
        self.send("stop")
        if not self.wait_exit(20):
            self.signal(signal.SIGTERM)
            if not self.wait_exit(15):
                self.signal(signal.SIGKILL)
                self.wait_exit(10)

    def send(self, command):
        try:
            self.proc.stdin.write((command + "\n").encode("utf-8"))
            self.proc.stdin.flush()
        except (OSError, ValueError):
            pass

    def wait_after(self, mark, pattern, quiet, longest):
        """Waits until a pattern shows up after a line, or the log goes quiet, or the time runs out."""
        start = last_change = time.time()
        seen = len(self.lines)
        while time.time() - start < longest and self.alive():
            time.sleep(0.5)
            self.read_new()
            if pattern is not None:
                if any(pattern.search(line) for line in self.lines[mark:]):
                    return
            elif len(self.lines) != seen:
                seen, last_change = len(self.lines), time.time()
            elif time.time() - last_change >= quiet and time.time() - start >= 2:
                return

    def drive(self, commands):
        args = self.args
        # The wrapper may wait for a lock slot first, so the clock starts when Java writes its PID.
        while not os.path.isfile(self.pid_path) or not read_text(self.pid_path).strip():
            if not self.alive():
                self.info.update(exited=True, code=self.proc.returncode)
                return self.info
            time.sleep(0.5)
        self.pid = int(read_text(self.pid_path).strip())
        started = last_progress = time.time()
        fatal_seen, seen, done = None, 0, False
        while self.alive():
            self.read_new()
            # Look at every new line: one mod can print thousands of lines in the second after Done.
            fresh, seen = self.lines[seen:], len(self.lines)
            if any(DONE.search(line) for line in fresh):
                done = True
                break
            # Progress means a new line from the main or server thread; worker threads can print while those hang.
            if any(MAIN_THREADS.match(line) for line in fresh):
                last_progress = time.time()
            if fatal_seen is None and any(m in line for line in fresh for m in FATAL_MARKERS):
                fatal_seen = time.time()
            if fatal_seen and time.time() - fatal_seen > 90:
                self.dump_and_stop("stop_hang")
                break
            # A hang before Done (world spawn, chunk generation) starts no watchdog, so silence and time decide.
            if time.time() - last_progress > args.stall_timeout:
                self.info["limit"] = "no main or server thread output for %ss before Done" % args.stall_timeout
                self.dump_and_stop("timeout")
                break
            if time.time() - started > args.start_timeout:
                self.info["limit"] = "no Done within %ss" % args.start_timeout
                self.dump_and_stop("timeout")
                break
            time.sleep(1)
        self.read_new()
        if self.alive() and (done or any(DONE.search(line) for line in self.lines[seen:])):
            self.info["done_after"] = round(time.time() - started, 1)
            time.sleep(3)
            for command in commands:
                if not self.alive():
                    break
                text, _, wait_for = command.partition(" => ")
                mark = len(self.lines)
                self.send(text.strip())
                self.wait_after(mark, re.compile(wait_for) if wait_for else None, args.quiet, args.command_timeout)
            if self.alive():
                self.send("stop")
                if not self.wait_exit(args.stop_timeout):
                    self.dump_and_stop("stop_hang")
        self.wait_exit(30)
        if self.alive():
            self.signal(signal.SIGKILL)
            self.wait_exit(10)
        if self.alive():
            # The Java process is gone but the wrapper (we started it) is not; end it by its exact PID.
            self.proc.kill()
        self.proc.wait()
        try:
            self.proc.stdin.close()
        except OSError:
            pass
        self.read_new()
        self.info["exited"] = True
        self.info["code"] = self.proc.returncode
        self.info["seconds"] = round(time.time() - started, 1)
        return self.info


# ---- the census -----------------------------------------------------------------------------------------------------

class Side:
    """One server folder with its mods, its Java and its index of classes and ids."""

    def __init__(self, name, server, java, index):
        self.name = name
        self.server = server
        self.java = java
        self.index = index


class Census:
    """Holds the plan, the two sides and every run, and decides what to run next."""

    def __init__(self, args, plan, profile):
        self.args = args
        self.plan = plan
        self.profile = profile
        self.work = os.path.abspath(args.work)
        self.runs = collections.OrderedDict()
        self.loops = {}
        self.each = []
        self.bisects = []
        self.final = {}
        self.sides = {}
        for side in ("old", "new"):
            jars = plan.base[side] + [p.jar(side) for p in plan.pairs if p.jar(side)]
            index = ModIndex(jars, [j.file for j in plan.base[side]])
            java = getattr(args, side + "_java") or args.java
            self.sides[side] = Side(side, os.path.abspath(getattr(args, side)), java, index)
        os.makedirs(self.work, exist_ok=True)
        with open(os.path.join(self.work, "log4j2-census.xml"), "w") as fh:
            fh.write(LOG4J_CONFIG)

    def runs_left(self):
        return self.args.max_runs - sum(1 for r in self.runs.values() if not r.get("reused"))

    def commands(self):
        out = list(self.args.command or [])
        if not self.args.no_smoke:
            out += list(DEFAULT_SMOKE)
        return out

    def run(self, side_name, keys, tag):
        """Runs one server with the base mods plus the given mods, and returns its analysed result."""
        side = self.sides[side_name]
        lookup = self.plan.by_key()
        jars = self.plan.base[side_name] + [lookup[k].jar(side_name) for k in sorted(keys)]
        run_dir = os.path.join(self.work, "runs", tag)
        result_path = os.path.join(run_dir, "result.json")
        files = sorted(j.file for j in jars)
        if self.args.resume and os.path.isfile(result_path):
            old = json.loads(read_text(result_path))
            if old.get("mods") == files and old.get("side") == side_name:
                # Read the saved log again, so a reused run gets the current blame rules.
                lines = read_text(os.path.join(self.work, old["log"])).splitlines()
                old.update(analyze_lines(lines, side.index, self.args.expect, old.get("exit_info"))[0])
                old["reused"] = True
                self.runs[tag] = old
                return old
        if self.runs_left() <= 0:
            raise CensusError("the run budget (--max-runs %d) is used up; raise it or narrow the set with --only"
                              % self.args.max_runs)
        check_disk(self.work, self.args.min_free_gb)
        shutil.rmtree(run_dir, ignore_errors=True)
        game = os.path.join(run_dir, "game")
        os.makedirs(os.path.join(game, "mods"))
        for jar in jars:
            shutil.copy2(jar.path, os.path.join(game, "mods", jar.file))
        self._prepare_game_dir(side, game)
        cache = os.path.join(self.work, "cache", side_name)
        os.makedirs(cache, exist_ok=True)
        launch = self.profile.launch(side.server, game, cache)
        java_args = ["-Xmx" + self.args.xmx, "-Djava.awt.headless=true",
                     "-Dlog4j.configurationFile=" + os.path.join(self.work, "log4j2-census.xml"),
                     "-Dhttp.proxyHost=127.0.0.1", "-Dhttp.proxyPort=9",
                     "-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=9"]
        pid_path = os.path.join(run_dir, "java.pid")
        argv = list(self.args.wrap_argv) + ["sh", "-c", 'echo $$ > "$0"; exec "$@"', pid_path]
        argv += self.sandbox_argv() + [side.java] + java_args + launch
        log_path = os.path.join(run_dir, "console.log")
        with open(os.path.join(run_dir, "mods.txt"), "w") as fh:
            fh.write("\n".join(files) + "\n")
        print("[census] %s: %s with %d mods (%d beyond the base)" % (tag, side_name, len(jars), len(keys)), flush=True)
        with open(log_path, "ab") as log:
            proc = subprocess.Popen(argv, cwd=game, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT)
            session = ServerSession(proc, log_path, pid_path, self.args)
            try:
                info = session.drive(self.commands())
            except BaseException:
                session.signal(signal.SIGKILL)
                if session.alive():
                    proc.kill()
                raise
        lines = read_text(log_path).splitlines()
        analysis, _ = analyze_lines(lines, side.index, self.args.expect, info)
        result = dict(analysis)
        result.update(tag=tag, side=side_name, mods=files, keys=sorted(keys), seconds=info.get("seconds"),
                      exit_code=info.get("code"), exit_info=info, log=os.path.relpath(log_path, self.work))
        self._collect_outputs(game, run_dir, result)
        if os.path.isfile(pid_path):
            os.remove(pid_path)
        if not self.args.keep_run_dirs:
            shutil.rmtree(game, ignore_errors=True)
        with open(result_path, "w") as fh:
            json.dump(result, fh, indent=1)
        self.runs[tag] = result
        culprits = ", ".join(sorted({str(f.get("mod")) for f in result["failures"]})) or "-"
        print("[census] %s: %s in %ss (%s)" % (tag, result["status"], result.get("seconds"), culprits), flush=True)
        self.save()
        return result

    def sandbox_argv(self):
        mode = self.args.sandbox
        if mode == "off":
            return []
        if os.path.isfile("/usr/bin/sandbox-exec"):
            return ["/usr/bin/sandbox-exec", "-p", MACOS_SANDBOX]
        if mode == "on":
            raise CensusError("--sandbox on needs /usr/bin/sandbox-exec (macOS); use --sandbox off on other systems "
                              "and keep the server off the network another way")
        return []

    def _prepare_game_dir(self, side, game):
        eula = os.path.join(side.server, "eula.txt")
        if not os.path.isfile(eula) or "eula=true" not in read_text(eula).replace(" ", ""):
            raise CensusError("%s has no accepted eula.txt; accept the Minecraft EULA there first" % side.server)
        shutil.copy2(eula, os.path.join(game, "eula.txt"))
        write_properties(os.path.join(side.server, "server.properties"), os.path.join(game, "server.properties"),
                         free_port())
        pristine = os.path.join(side.server, "world.pristine")
        if os.path.isdir(pristine):
            shutil.copytree(pristine, os.path.join(game, "world"))
        config = os.path.join(side.server, "config")
        if self.args.copy_config and os.path.isdir(config):
            shutil.copytree(config, os.path.join(game, "config"))

    def _collect_outputs(self, game, run_dir, result):
        crashes = os.path.join(game, "crash-reports")
        if os.path.isdir(crashes):
            shutil.copytree(crashes, os.path.join(run_dir, "crash-reports"), dirs_exist_ok=True)
            result["crash_reports"] = sorted(os.listdir(crashes))
        probe = os.path.join(game, "census-probe.tsv")
        if os.path.isfile(probe):
            shutil.copy2(probe, os.path.join(run_dir, "census-probe.tsv"))
            result["probe"] = os.path.relpath(os.path.join(run_dir, "census-probe.tsv"), self.work)

    # Modes ------------------------------------------------------------------------------------------------------------

    def tested_culprits(self, result, keys, side):
        """Keys of tested mods that a failed run blames."""
        by_file = {self.plan.by_key()[k].jar(side).file: k for k in keys}
        return sorted({by_file[f["mod"]] for f in result["failures"] if f.get("mod") in by_file})

    def hang_suspect(self, result, keys, side):
        """For a hang with no mod on the stuck stack: the only tested mod that hit a linkage error before it."""
        by_file = {self.plan.by_key()[k].jar(side).file: k for k in keys}
        for f in result["failures"]:
            suspects = [by_file[s] for s in f.get("suspects", []) if s in by_file]
            if f["kind"] in ("watchdog", "timeout", "stop_hang") and not f.get("mod") and len(suspects) == 1:
                f["mod"] = self.plan.by_key()[suspects[0]].jar(side).file
                f["how"] = "only linkage error before the hang"
                return suspects
        return []

    def quarantine(self, side, keys, label):
        """Runs the set, removes the mods each failure blames (and mods that need them), until a run passes."""
        current, removed, tags = set(self.plan.closure(keys, side)), [], []
        last = None
        for round_no in range(1, self.args.max_rounds + 1):
            last = self.run(side, current, "%s-r%d" % (label, round_no))
            tags.append(last["tag"])
            if is_ok(last):
                break
            culprits = self.tested_culprits(last, current, side)
            how = "blamed by the log"
            if not culprits:
                culprits = self.hang_suspect(last, current, side)
                how = "inferred: only linkage error before the hang"
            evidence_run = last
            if not culprits and self.args.bisect:
                culprit, how, bisect_tags = self.bisect(side, current, "%s-r%d" % (label, round_no))
                tags += bisect_tags
                culprits = [culprit] if culprit else []
                # The run that pinned the culprit holds the better evidence.
                evidence_run = self.runs[bisect_tags[-1]] if bisect_tags else last
            if not culprits:
                break
            for key in culprits:
                if key not in current:
                    continue
                file = self.plan.by_key()[key].jar(side).file
                evidence = [f for f in evidence_run["failures"] if f.get("mod") == file]
                evidence = evidence or evidence_run["failures"] or [{}]
                removed.append({"key": key, "round": round_no, "run": evidence_run["tag"], "how": how,
                                "failure": evidence[0]})
                current.discard(key)
                for dep in sorted(self.plan.dependents(key, current, side)):
                    gone = {"kind": "dependency", "summary": "requires %s, which was removed" % key}
                    removed.append({"key": dep, "round": round_no, "run": last["tag"], "how": "needs " + key,
                                    "failure": gone})
                    current.discard(dep)
        loop = {"side": side, "label": label, "runs": tags, "removed": removed, "final": sorted(current),
                "ok": bool(last and is_ok(last)), "last": last["tag"] if last else None}
        self.loops[label] = loop
        self.save()
        return loop

    def bisect(self, side, keys, label):
        """Halves a failing set until one mod fails alone, or a failing run blames one; None for an interaction."""
        suspects, tags, step = sorted(keys), [], 0
        while len(suspects) > 1 and self.runs_left() > 0:
            half = len(suspects) // 2
            for part_no, part in enumerate((suspects[:half], suspects[half:])):
                keys_run = self.plan.closure(part, side)
                result = self.run(side, keys_run, "%s-b%d%s" % (label, step, "ab"[part_no]))
                tags.append(result["tag"])
                if not is_ok(result):
                    named = self.tested_culprits(result, keys_run, side)
                    if named:
                        self.bisects.append({"label": label, "runs": tags, "culprit": named[0]})
                        return named[0], "bisection, then blamed by the log", tags
                    suspects = part
                    break
            else:
                self.bisects.append({"label": label, "runs": tags, "culprit": None, "suspects": suspects})
                return None, "fails only with mods from both halves", tags
            step += 1
        culprit = suspects[0] if len(suspects) == 1 else None
        self.bisects.append({"label": label, "runs": tags, "culprit": culprit})
        return culprit, "bisection", tags

    def mode_all(self):
        keys = [p.key for p in self.plan.tested()]
        old = self.quarantine("old", keys, "old")
        natives = {r["key"] for r in old["removed"]}
        new_keys = keys if self.args.keep_native_failures else [k for k in keys if k not in natives]
        new = self.quarantine("new", new_keys, "new")
        # The oracle for the final diff runs exactly the mods that survived on the new side.
        final_old = sorted(set(new["final"]) - natives)
        old_tag = old["last"] if sorted(old["final"]) == final_old and old["ok"] else None
        if old_tag is None and final_old != sorted(old["final"]):
            old_tag = self.run("old", final_old, "old-final")["tag"]
        self.final = {"new": new["last"], "old": old_tag or old["last"]}
        self.save()

    def mode_each(self):
        keys = [p.key for p in self.plan.tested()]
        for key in keys:
            entry = {"key": key}
            for side in ("old", "new"):
                if side == "old" and self.args.no_oracle:
                    continue
                result = self.run(side, self.plan.closure([key], side), "%s-each-%s" % (side, safe_tag(key)))
                entry[side] = result["tag"]
            self.each.append(entry)
            self.save()

    def mode_bisect(self):
        keys = [p.key for p in self.plan.tested()]
        first = self.run("new", keys, "new-set")
        if is_ok(first):
            self.bisects.append({"label": "new-set", "runs": [first["tag"]], "culprit": None, "note": "set passes"})
        else:
            how = self.bisect("new", keys, "new-set")[1]
            self.bisects[-1]["how"] = how
        self.save()

    def save(self):
        data = {"args": {k: v for k, v in vars(self.args).items() if k not in ("func", "wrap_argv")},
                "plan": self.plan.to_json(), "runs": self.runs, "loops": self.loops, "each": self.each,
                "bisects": self.bisects, "final": self.final}
        tmp = os.path.join(self.work, "census.json.tmp")
        with open(tmp, "w") as fh:
            json.dump(data, fh, indent=1)
        os.replace(tmp, os.path.join(self.work, "census.json"))


def safe_tag(text):
    return re.sub(r"[^A-Za-z0-9_.\-]", "_", text)


def check_disk(path, min_free_gb):
    usage = shutil.disk_usage(path)
    if usage.free < min_free_gb * 1024 ** 3:
        raise CensusError("only %.1f GB free under %s, below --min-free-gb %s; delete old run folders first"
                          % (usage.free / 1024 ** 3, path, min_free_gb))


# ---- the registry probe ---------------------------------------------------------------------------------------------

def build_probe(work, javac):
    """Compiles the registry probe mod into the work folder and returns its jar path."""
    out = os.path.join(work, "probe")
    shutil.rmtree(out, ignore_errors=True)
    stub_dir = os.path.join(out, "stub", "net", "fabricmc", "api")
    os.makedirs(stub_dir)
    # Compile-only copy of Fabric Loader's ModInitializer interface (Apache-2.0); it is not packaged.
    with open(os.path.join(stub_dir, "ModInitializer.java"), "w") as fh:
        fh.write("package net.fabricmc.api;\n\npublic interface ModInitializer {\n    void onInitialize();\n}\n")
    source = os.path.join(PROBE_SOURCE_DIR, "RegistryProbe.java")
    classes = os.path.join(out, "classes")
    cmd = [javac, "--release", "17", "-nowarn", "-d", classes, os.path.join(stub_dir, "ModInitializer.java"), source]
    done = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)
    if done.returncode != 0:
        raise CensusError("could not compile the registry probe with %s:\n%s" % (javac, done.stdout))
    jar_path = os.path.join(out, "retromod-census-probe.jar")
    with zipfile.ZipFile(jar_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.write(os.path.join(PROBE_SOURCE_DIR, "fabric.mod.json"), "fabric.mod.json")
        for root, _, names in os.walk(os.path.join(classes, "retromodcensus")):
            for name in names:
                full = os.path.join(root, name)
                zf.write(full, os.path.relpath(full, classes))
    return jar_path


def read_probe(path):
    """Registry to namespace to entry count, from a census-probe.tsv the probe wrote."""
    counts = collections.defaultdict(collections.Counter)
    for line in read_text(path).splitlines():
        parts = line.rstrip("\n").split("\t")
        if len(parts) == 2 and ":" in parts[1]:
            counts[parts[0]][parts[1].split(":", 1)[0]] += 1
    return counts


def compare_probes(old_path, new_path):
    """Per namespace: entries on the old game, and how many of those registries' entries the new game kept."""
    old, new = read_probe(old_path), read_probe(new_path)
    rows = collections.OrderedDict()
    for registry in sorted(old):
        for namespace, count in old[registry].items():
            row = rows.setdefault(namespace, {"old": 0, "new": 0, "short": []})
            got = new.get(registry, {}).get(namespace, 0)
            row["old"] += count
            # Cap per registry, so a registry the new game adds cannot hide a loss elsewhere.
            row["new"] += min(got, count)
            if got < count:
                row["short"].append("%s %d/%d" % (registry, got, count))
    return rows


# ---- reports --------------------------------------------------------------------------------------------------------

def load_link_refs(spec):
    """Jar file name to unresolved reference count, from a link check TSV (first column jar, last column count)."""
    refs = {}
    if not spec:
        return refs
    for line in read_text(spec).splitlines():
        parts = line.rstrip("\n").split("\t")
        if len(parts) >= 2 and parts[-1].strip().isdigit():
            refs[parts[0]] = int(parts[-1])
    return refs


class Report:
    """Turns census.json and the run logs into the mods TSV, the findings TSV, the runs TSV and a short markdown."""

    def __init__(self, work, link_tsv=None):
        self.work = os.path.abspath(work)
        self.data = json.loads(read_text(os.path.join(self.work, "census.json")))
        self.link = load_link_refs(link_tsv or self.data["args"].get("link_tsv"))
        self.pairs = {p["key"]: p for p in self.data["plan"]["pairs"]}
        self.key_by_file = {}
        for key, pair in self.pairs.items():
            for side in ("old", "new"):
                if pair.get(side):
                    self.key_by_file.setdefault(pair[side]["file"], key)

    def lines(self, tag):
        run = self.data["runs"][tag]
        return read_text(os.path.join(self.work, run["log"])).splitlines()

    def write(self):
        indexes = {side: self._index_from_runs(side) for side in ("old", "new")}
        diff_rows, new_records = [], []
        final = self.data.get("final") or {}
        if final.get("new") and final.get("old"):
            _, new_records = analyze_lines(self.lines(final["new"]), indexes["new"])
            _, old_records = analyze_lines(self.lines(final["old"]), indexes["old"])
            nc, nf = template_counts(new_records, indexes["new"])
            oc, of = template_counts(old_records, indexes["old"])
            diff_rows = diff_templates(nc, nf, oc, of)
        for entry in self.data.get("each") or []:
            if entry.get("new") and entry.get("old"):
                _, nr = analyze_lines(self.lines(entry["new"]), indexes["new"])
                _, orr = analyze_lines(self.lines(entry["old"]), indexes["old"])
                nc, nf = template_counts(nr, indexes["new"])
                oc, of = template_counts(orr, indexes["old"])
                for row in diff_templates(nc, nf, oc, of):
                    row["pair"] = entry["key"]
                    diff_rows.append(row)
        mods = self._mod_rows(diff_rows)
        self._write_tsv("census-mods.tsv", MOD_COLUMNS, mods)
        self._write_tsv("census-findings.tsv", FINDING_COLUMNS,
                        [dict(r, mod_id=self._key_of(r.get("mod"))) for r in diff_rows if r["status"] != "same"])
        self._write_tsv("census-runs.tsv", RUN_COLUMNS, [self._run_row(r) for r in self.data["runs"].values()])
        first = first_new_error(new_records, diff_rows) if new_records else None
        md = self._markdown(mods, diff_rows, first, indexes)
        with open(os.path.join(self.work, "census-report.md"), "w") as fh:
            fh.write(md)
        return mods, diff_rows

    def _index_from_runs(self, side):
        """Rebuilds a side's index from the jars named in the plan, base jars included."""
        jars, base_files = [], []
        for pair in self.data["plan"]["pairs"]:
            meta = pair.get(side)
            if meta and os.path.isfile(meta["path"]):
                jar = read_fabric_jar(meta["path"])
                if jar:
                    jars.append(jar)
                    # The current reading wins over the flag saved when the census ran.
                    meta["translated"] = jar.translated
        for path in self.data["plan"].get("base_paths", {}).get(side, []):
            jar = read_fabric_jar(path) if os.path.isfile(path) else None
            if jar:
                jars.append(jar)
                base_files.append(jar.file)
        return ModIndex(jars, base_files)

    def _key_of(self, file):
        return self.key_by_file.get(file, file or "")

    def _mod_rows(self, diff_rows):
        loops = self.data.get("loops") or {}
        removed = {side: {} for side in ("old", "new")}
        for loop in loops.values():
            for r in loop["removed"]:
                removed[loop["side"]].setdefault(r["key"], r)
        final_new = set((loops.get("new") or {}).get("final") or [])
        final_old = set((loops.get("old") or {}).get("final") or [])
        each = {e["key"]: e for e in self.data.get("each") or []}
        per_mod = collections.defaultdict(collections.Counter)
        first_error = {}
        for row in diff_rows:
            key = self._key_of(row.get("mod"))
            # In one-mod runs only lines blamed on that mod count for it; the rest stay in the findings TSV.
            if not key or (row.get("pair") and key != row["pair"]):
                continue
            if row["status"] in ("new", "more"):
                bucket = "error" if row["level"] in ("ERROR", "FATAL") else "warn"
                if row["kind"] == "mixin_failed":
                    bucket = "mixin_failed"
                elif row["kind"] == "mixin_stripped":
                    bucket = "mixin_stripped"
                elif row["kind"] in ("class_probe", "mixin_target_missing", "refmap"):
                    bucket = "mixin_noise"
                per_mod[key][bucket + "_templates"] += 1
                per_mod[key][bucket + "_lines"] += row["new"] - row["old"]
                # The earliest new error line is the one to read first.
                if bucket == "error" and (key not in first_error or (row["line"] or 0) < first_error[key][0]):
                    first_error[key] = (row["line"] or 0, row["example"])
            if row["kind"] == "mixin_failed":
                per_mod[key]["mixin_failed_old"] += row["old"]
        probe = self._probe_rows()
        rows = []
        for key, pair in sorted(self.pairs.items(), key=lambda kv: kv[0]):
            old, new = pair.get("old"), pair.get("new")
            row = {"mod_id": key, "old_jar": old["file"] if old else "", "new_jar": new["file"] if new else "",
                   "translated": "yes" if new and new.get("translated") else "no", "plan": pair["status"],
                   "plan_reason": pair["reason"]}
            row["old_result"], row["new_result"], row["reason"], row["evidence"] = self._outcome(
                key, pair, removed, final_old, final_new, each.get(key))
            refs = self.link.get(row["new_jar"], self.link.get(row["old_jar"]))
            row["link_refs"] = "" if refs is None else refs
            counts = per_mod.get(key, {})
            for name in ("error_templates", "error_lines", "warn_templates", "mixin_failed_templates",
                         "mixin_stripped_templates"):
                row[name] = counts.get(name, 0)
            row["mixin_failed_old"] = counts.get("mixin_failed_old", 0)
            row["first_new_error"] = first_error.get(key, (0, ""))[1]
            ns = self._probe_for_pair(each[key]).get(key) if key in each else probe.get(key)
            row["registry_old"] = ns["old"] if ns else ""
            row["registry_new"] = ns["new"] if ns else ""
            rows.append(row)
        return rows

    def _outcome(self, key, pair, removed, final_old, final_new, each):
        if pair["status"] == "skipped":
            return "not_run", "not_run", pair["reason"], ""
        if pair["status"] == "support" and key not in removed["new"]:
            return "support", "support", pair["reason"], ""
        if each:
            out = []
            for side in ("old", "new"):
                run = self.data["runs"].get(each.get(side) or "")
                out.append("not_run" if run is None else ("loaded" if is_ok(run) else run["status"]))
            run = self.data["runs"].get(each.get("new") or "")
            fail = run["failures"][0] if run and run["failures"] else {}
            return out[0], out[1], fail.get("summary", ""), fail.get("evidence", "")
        old_res = "native_failure" if key in removed["old"] else ("loaded" if key in final_old else "not_run")
        if key in removed["new"]:
            r = removed["new"][key]
            fail = r.get("failure") or {}
            new_res = "blocker" if not r["how"].startswith("needs ") else "removed_with_dependency"
            return old_res, new_res, (r["how"] + ": " + fail.get("summary", "")).strip(": "), fail.get("evidence", "")
        if key in final_new:
            ok = (self.data["loops"].get("new") or {}).get("ok")
            return old_res, "loaded" if ok else "in_failing_set", "", ""
        return old_res, "not_run", "left out on the new side (native failure)" if key in removed["old"] else "", ""

    def _probe_rows(self):
        final = self.data.get("final") or {}
        runs = self.data["runs"]
        # The oracle with every tested mod shows what removed mods registered too, so their loss is counted.
        old_loop = (self.data.get("loops") or {}).get("old") or {}
        full_old = runs.get(old_loop.get("last") or "") if old_loop.get("ok") else None
        old_run = full_old if full_old and full_old.get("probe") else runs.get(final.get("old") or "")
        new_run = runs.get(final.get("new") or "")
        if not (old_run and new_run and old_run.get("probe") and new_run.get("probe")):
            return {}
        return compare_probes(os.path.join(self.work, old_run["probe"]), os.path.join(self.work, new_run["probe"]))

    def _probe_for_pair(self, entry):
        old_run, new_run = self.data["runs"].get(entry.get("old") or ""), self.data["runs"].get(entry.get("new") or "")
        if not (old_run and new_run and old_run.get("probe") and new_run.get("probe")):
            return {}
        return compare_probes(os.path.join(self.work, old_run["probe"]), os.path.join(self.work, new_run["probe"]))

    @staticmethod
    def _run_row(run):
        fails = "; ".join("%s %s: %s" % (f["kind"], f.get("mod") or "?", f.get("summary", "")[:120])
                          for f in run.get("failures", [])[:6])
        first = run.get("first_error") or {}
        return {"tag": run["tag"], "side": run["side"], "mods": len(run.get("keys", [])), "status": run["status"],
                "done": "yes" if run.get("done") else "no", "seconds": run.get("seconds", ""),
                "expect": {True: "ok", False: "missing", None: ""}[run.get("expect_ok")],
                "errors": (run.get("levels") or {}).get("ERROR", 0), "failures": fails,
                "first_error": ("%s: %s" % (first.get("mod") or "?", first.get("text", "")))[:200] if first else ""}

    def _write_tsv(self, name, columns, rows):
        with open(os.path.join(self.work, name), "w") as fh:
            fh.write("\t".join(columns) + "\n")
            for row in rows:
                fh.write("\t".join(str(row.get(c, "")).replace("\t", " ").replace("\n", " ") for c in columns) + "\n")

    def _markdown(self, mods, diff_rows, first, indexes):
        d = self.data
        runs = d["runs"]
        plan = d["plan"]
        out = ["# Server Census", ""]
        skipped = collections.Counter(re.sub(r"needs .*", "needs a mod that is not in the set", p["reason"])
                                      .split(":")[0] for p in plan["pairs"] if p["status"] == "skipped")
        cands = [p for p in plan["pairs"] if p["status"] == "candidate"]
        out.append("Old server `%s`, new server `%s`. %d mods paired, %d tested, %d runs."
                   % (d["args"].get("old"), d["args"].get("new"), len(plan["pairs"]), len(cands), len(runs)))
        if skipped:
            out.append("")
            out.append("Left out before any run: " + ", ".join("%d %s" % (n, r) for r, n in skipped.most_common())
                       + ". `census-mods.tsv` names each one.")
        loops = d.get("loops") or {}
        for label in ("old", "new"):
            loop = loops.get(label)
            if not loop:
                continue
            last = runs.get(loop["last"]) or {}
            out += ["", "## %s Game" % ("Old" if label == "old" else "New"), ""]
            out.append("%s. The last one (`%s`) ended `%s` with %d mods%s." % (
                plural(len(loop["runs"]), "run"), loop["last"], last.get("status"), len(loop["final"]),
                "" if last.get("expect_ok") is None else (", test mod expectation met" if last.get("expect_ok")
                                                          else ", test mod expectation missing")))
            if loop["removed"]:
                out.append("")
                out.append("| Mod | Round | Why | Evidence |")
                out.append("|---|---|---|---|")
                for r in loop["removed"]:
                    f = r.get("failure") or {}
                    why = r["how"] + ": " + f.get("summary", "")
                    if f.get("victim"):
                        why += " (surfaced in %s)" % self._key_of(f["victim"])
                    evidence = f.get("evidence", "")
                    if f.get("retromod_code"):
                        evidence += " (Retromod code)"
                    if f.get("suspects"):
                        evidence += "; earlier linkage errors: " + ", ".join(self._key_of(x) for x in f["suspects"])
                    out.append("| %s | %d | %s | %s |" % (r["key"], r["round"], md_cell(why), md_cell(evidence)))
        if d.get("each"):
            out += ["", "## One Mod at a Time", ""]
            counts = collections.Counter(m["new_result"] for m in mods if m["plan"] == "candidate")
            out.append(", ".join("%d %s" % (n, s) for s, n in counts.most_common()) + ".")
        if diff_rows:
            new_rows = [r for r in diff_rows if r["status"] in ("new", "more")]
            err = [r for r in new_rows if r["level"] in ("ERROR", "FATAL") and r["kind"] != "mixin_stripped"]
            out += ["", "## New Errors Against the Old Game", ""]
            total_new = sum(r["new"] - r["old"] for r in err)
            out.append("%d ERROR templates (%d lines) appear only on the new game or at least twice as often. "
                       "Lines the old game prints too are not counted." % (len(err), total_new))
            if first is not None:
                hit = describe_record(first, indexes["new"])
                out.append("")
                out.append("First new error (line %d, %s): `%s`" % (hit["line"], self._key_of(hit["mod"]) or
                                                                     "unattributed", md_cell(hit["text"][:200])))
            worst = collections.Counter()
            for r in new_rows:
                if r["level"] in ("ERROR", "FATAL") or r["kind"] == "mixin_failed":
                    worst[(self._key_of(r["mod"]) or "unattributed", r["kind"])] += r["new"] - r["old"]
            if worst:
                out += ["", "| Mod | Kind | New lines |", "|---|---|---|"]
                for (mod, kind), n in worst.most_common(25):
                    out.append("| %s | %s | %d |" % (mod, kind, n))
        link_rows = [m for m in mods if m["plan"] == "candidate" and m["link_refs"] != ""]
        if link_rows:
            clean_bad = [m["mod_id"] for m in link_rows if m["link_refs"] == 0 and (
                m["new_result"] in ("blocker",) or m["error_templates"] or m["mixin_failed_templates"])]
            dirty_ok = [m["mod_id"] for m in link_rows if m["link_refs"] and m["new_result"] == "loaded"
                        and not m["error_templates"] and not m["mixin_failed_templates"]]
            out += ["", "## Against the Link Check", ""]
            out.append("Link-clean but blocked or logging new errors or mixin failures on the new game (%d): %s."
                       % (len(clean_bad), ", ".join(clean_bad) or "none"))
            out.append("")
            out.append("Not link-clean but loaded with no new error and no failed mixin (%d): %s."
                       % (len(dirty_ok), ", ".join(dirty_ok) or "none"))
        probe = [m for m in mods if m["registry_old"] not in ("", 0)]
        if probe:
            short = [m for m in probe if m["registry_new"] < m["registry_old"]]
            total_old = sum(m["registry_old"] for m in probe)
            total_new = sum(m["registry_new"] for m in probe)
            out += ["", "## Registry Content", ""]
            out.append("The old game registers %s in %s of tested mods; the new game keeps %d. "
                       "Fewer entries on the new game: %s."
                       % (plural(total_old, "entry", "entries"), plural(len(probe), "namespace"), total_new,
                          ", ".join("%s %s/%s" % (m["mod_id"], m["registry_new"], m["registry_old"])
                                    for m in short) or "none"))
        out += ["", "Files: `census-mods.tsv` (one row per mod), `census-findings.tsv` (each new or changed log "
                "template), `census-runs.tsv` (each run), `runs/<tag>/console.log`.", ""]
        return "\n".join(out)


MOD_COLUMNS = ("mod_id", "old_jar", "new_jar", "translated", "plan", "plan_reason", "old_result", "new_result",
               "reason", "evidence", "link_refs", "error_templates", "error_lines", "warn_templates",
               "mixin_failed_templates", "mixin_failed_old", "mixin_stripped_templates", "registry_old",
               "registry_new", "first_new_error")
FINDING_COLUMNS = ("pair", "status", "kind", "level", "mod_id", "new", "old", "template", "example")
RUN_COLUMNS = ("tag", "side", "mods", "status", "done", "seconds", "expect", "errors", "failures", "first_error")


def plural(count, word, many=None):
    return "%d %s" % (count, word if count == 1 else many or word + "s")


def md_cell(text):
    return str(text).replace("|", "\\|").replace("\n", " ")[:220]


# ---- command line ---------------------------------------------------------------------------------------------------

def add_input_options(p):
    p.add_argument("--old", required=True, help="old server folder (the oracle), started with the original mods")
    p.add_argument("--new", required=True, help="new server folder, started with the translated mods")
    p.add_argument("--old-mods", help="folder or jar with the original mods (default: <old>/mods)")
    p.add_argument("--new-mods", help="folder or jar with the translated mods (default: <new>/mods)")
    p.add_argument("--loader", default="fabric", choices=sorted(PROFILES))
    p.add_argument("--base", action="append", default=[],
                   help="mod id or file glob to load in every run without testing it (repeatable)")
    p.add_argument("--only", action="append", default=[],
                   help="test only these mod ids or file globs; the mods they require load as support")
    p.add_argument("--skip", action="append", default=[], help="leave out these mod ids or file globs")
    p.add_argument("--allow", action="append", default=[], help="run a mod the default deny list leaves out")


def make_plan(args, profile, extra_base=None):
    old_mods = args.old_mods or os.path.join(args.old, "mods")
    new_mods = args.new_mods or os.path.join(args.new, "mods")
    old_jars, new_jars = list_jars(old_mods), list_jars(new_mods)
    if not old_jars or not new_jars:
        raise CensusError("no mod jars in %s" % (old_mods if not old_jars else new_mods))
    return Plan(profile, old_jars, new_jars, list(DEFAULT_BASE) + args.base, args.only, args.skip, args.allow,
                extra_base)


def print_plan(plan):
    print("base mods, loaded in every run:")
    for side in ("old", "new"):
        print("  %s: %s" % (side, ", ".join(j.file for j in plan.base[side]) or "none"))
    for side in ("old", "new"):
        if plan.not_mods[side]:
            print("  %s: not mods for this loader: %s" % (side, ", ".join(plan.not_mods[side])))
    for note in plan.notes:
        print("  " + note)
    cands = plan.tested()
    print("%d tested: %s" % (len(cands), ", ".join(p.key for p in cands)))
    support = [p.key for p in plan.pairs if p.status == "support"]
    if support:
        print("%d support mods, loaded when a tested mod needs them: %s" % (len(support), ", ".join(support)))
    reasons = collections.defaultdict(list)
    for p in plan.pairs:
        if p.status == "skipped":
            reasons[p.reason].append(p.key)
    for reason, keys in sorted(reasons.items(), key=lambda kv: -len(kv[1])):
        print("left out (%d), %s: %s" % (len(keys), reason, ", ".join(keys)))


def cmd_plan(args):
    plan = make_plan(args, PROFILES[args.loader]())
    print_plan(plan)
    return 0


def cmd_run(args):
    # census.json keeps these, and a later report may run from another folder.
    for name in ("old", "new", "old_mods", "new_mods", "work", "link_tsv"):
        if getattr(args, name):
            setattr(args, name, os.path.abspath(getattr(args, name)))
    profile = PROFILES[args.loader]()
    args.wrap_argv = shlex.split(args.wrap) if args.wrap else []
    os.makedirs(args.work, exist_ok=True)
    extra = None
    if args.probe:
        javac = args.javac or os.path.join(os.path.dirname(args.java), "javac")
        probe_jar = build_probe(os.path.abspath(args.work), javac)
        probe = read_fabric_jar(probe_jar)
        extra = {"old": [probe], "new": [probe]}
    plan = make_plan(args, profile, extra)
    print_plan(plan)
    census = Census(args, plan, profile)
    try:
        {"all": census.mode_all, "each": census.mode_each, "bisect": census.mode_bisect}[args.mode]()
    finally:
        census.save()
    Report(args.work, args.link_tsv).write()
    print("[census] report: %s" % os.path.join(os.path.abspath(args.work), "census-report.md"))
    return 0


def cmd_report(args):
    Report(args.work, args.link_tsv).write()
    print(os.path.join(os.path.abspath(args.work), "census-report.md"))
    return 0


def cmd_analyze(args):
    jars = [read_fabric_jar(p) for spec in args.mods for p in list_jars(spec)]
    jars = [j for j in jars if j]
    base = [j.file for j in jars if _matches(j, list(DEFAULT_BASE) + args.base)]
    index = ModIndex(jars, base)
    lines = read_text(args.log).splitlines()
    analysis, records = analyze_lines(lines, index, args.expect)
    print("status %s, done %s, expect %s, levels %s" % (analysis["status"], analysis["done"],
                                                         analysis["expect_ok"], analysis["levels"]))
    for f in analysis["failures"]:
        extra = (" (victim %s)" % f["victim"]) if f.get("victim") else ""
        extra += (" suspects: " + ", ".join(f["suspects"])) if f.get("suspects") else ""
        print("  %s: %s [%s] %s | %s%s" % (f["kind"], f.get("mod"), f["how"], f["summary"][:160], f["evidence"],
                                           extra))
    rows = []
    if args.oracle:
        old_jars = [read_fabric_jar(p) for spec in (args.oracle_mods or args.mods) for p in list_jars(spec)]
        old_jars = [j for j in old_jars if j]
        old_index = ModIndex(old_jars, [j.file for j in old_jars if _matches(j, list(DEFAULT_BASE) + args.base)])
        old_lines = read_text(args.oracle).splitlines()
        _, old_records = analyze_lines(old_lines, old_index)
        nc, nf = template_counts(records, index)
        oc, of = template_counts(old_records, old_index)
        rows = diff_templates(nc, nf, oc, of)
        status = collections.Counter((r["status"], r["level"]) for r in rows)
        print("templates: " + ", ".join("%s %s %d" % (s, l, n) for (s, l), n in sorted(status.items())))
        first = first_new_error(records, rows)
        if first:
            hit = describe_record(first, index)
            print("first new error: line %d, %s [%s]: %s" % (hit["line"], hit["mod"], hit["how"], hit["text"][:200]))
        per_mod = collections.Counter()
        for r in rows:
            if r["status"] in ("new", "more") and (r["level"] in ("ERROR", "FATAL") or r["kind"] == "mixin_failed"):
                per_mod[(r["mod"] or "unattributed", r["kind"])] += r["new"] - r["old"]
        for (mod, kind), n in per_mod.most_common(args.top):
            print("  %6d  %-14s %s" % (n, kind, mod))
    else:
        first = analysis["first_error"]
        if first:
            print("first error: line %d, %s [%s]: %s"
                  % (first["line"], first["mod"], first["how"], first["text"][:200]))
    if args.tsv:
        with open(args.tsv, "w") as fh:
            fh.write("\t".join(FINDING_COLUMNS) + "\n")
            for r in rows:
                if r["status"] != "same":
                    r = dict(r, mod_id=r.get("mod") or "")
                    fh.write("\t".join(str(r.get(c, "")).replace("\t", " ") for c in FINDING_COLUMNS) + "\n")
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="command_name")

    p = sub.add_parser("plan", help="list which mods each side tests, loads as base, or leaves out")
    add_input_options(p)
    p.set_defaults(func=cmd_plan)

    p = sub.add_parser("run", help="run the census and write the reports")
    add_input_options(p)
    p.add_argument("--work", required=True, help="folder for runs, logs and reports")
    p.add_argument("--mode", default="all", choices=("all", "each", "bisect"))
    p.add_argument("--java", default=shutil.which("java") or "java", help="Java for both servers")
    p.add_argument("--old-java", help="Java for the old server (default: --java)")
    p.add_argument("--new-java", help="Java for the new server (default: --java)")
    p.add_argument("--javac", help="javac for the registry probe (default: next to --java)")
    p.add_argument("--xmx", default="2g")
    p.add_argument("--wrap", help="command each server launch runs under, such as a lock script")
    p.add_argument("--sandbox", default="auto", choices=("auto", "on", "off"),
                   help="block outbound network with macOS sandbox-exec (auto: when available)")
    p.add_argument("--command", action="append", help="console command after Done; 'cmd => regex' waits for regex")
    p.add_argument("--no-smoke", action="store_true", help="skip the default smoke commands")
    p.add_argument("--expect", help="text every passing run must print (prefix re: for a regex)")
    p.add_argument("--probe", action="store_true", help="add the registry probe mod to both sides")
    p.add_argument("--link-tsv", help="link check TSV (jar name, ..., unresolved refs) to compare against")
    p.add_argument("--start-timeout", type=int, default=600, help="seconds a server may take to reach Done")
    p.add_argument("--stall-timeout", type=int, default=240,
                   help="seconds without a main or server thread line before Done that count as a hang")
    p.add_argument("--stop-timeout", type=int, default=120)
    p.add_argument("--command-timeout", type=int, default=120)
    p.add_argument("--quiet", type=float, default=3.0, help="seconds without output that end a command")
    p.add_argument("--max-rounds", type=int, default=12)
    p.add_argument("--max-runs", type=int, default=60)
    p.add_argument("--no-bisect", dest="bisect", action="store_false",
                   help="stop instead of bisecting when a failure names no mod")
    p.add_argument("--keep-native-failures", action="store_true",
                   help="also run mods that failed on the old game on the new one")
    p.add_argument("--no-oracle", action="store_true", help="each mode: skip the old-game runs")
    p.add_argument("--copy-config", action="store_true", help="copy <server>/config into every run")
    p.add_argument("--keep-run-dirs", action="store_true", help="keep each run's game folder")
    p.add_argument("--resume", action="store_true", help="reuse finished runs with the same tag and mods")
    p.add_argument("--min-free-gb", type=float, default=4.0)
    p.set_defaults(func=cmd_run)

    p = sub.add_parser("analyze", help="read existing console logs without starting a server")
    p.add_argument("--log", required=True)
    p.add_argument("--oracle", help="old-game console log to diff against")
    p.add_argument("--mods", action="append", required=True, help="folder or jar of the mods in --log (repeatable)")
    p.add_argument("--oracle-mods", action="append", help="mods in --oracle (default: --mods)")
    p.add_argument("--base", action="append", default=[])
    p.add_argument("--expect")
    p.add_argument("--top", type=int, default=20)
    p.add_argument("--tsv", help="write the changed templates here")
    p.set_defaults(func=cmd_analyze)

    p = sub.add_parser("report", help="rebuild the TSV and markdown reports from a work folder")
    p.add_argument("--work", required=True)
    p.add_argument("--link-tsv")
    p.set_defaults(func=cmd_report)

    args = parser.parse_args(argv)
    if not getattr(args, "func", None):
        parser.print_help()
        return 2
    try:
        return args.func(args)
    except CensusError as e:
        print("server-census: " + str(e), file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
