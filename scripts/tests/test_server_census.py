"""Tests for scripts/server-census.py: log parsing, blame, the oracle diff, the plan and reports, from fixture logs."""
import importlib.util
import json
import os
from pathlib import Path
import shutil
import tempfile
import unittest
import zipfile

REPOSITORY_ROOT = Path(__file__).resolve().parents[2]
FIXTURES = Path(__file__).resolve().parent / "fixtures" / "server-census"


def _load_census():
    path = REPOSITORY_ROOT / "scripts" / "server-census.py"
    spec = importlib.util.spec_from_file_location("server_census_under_test", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


census = _load_census()


def _jar_bytes(meta, classes=(), nested=(), manifest=""):
    """A minimal Fabric mod jar: fabric.mod.json, empty class entries, and nested jars."""
    import io
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as jar:
        jar.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n" + manifest)
        if meta is not None:
            jar.writestr("fabric.mod.json", json.dumps(meta))
        for cls in classes:
            jar.writestr(cls.replace(".", "/") + ".class", b"\xca\xfe\xba\xbe")
        for name, data in nested:
            jar.writestr("META-INF/jars/" + name, data)
    return buffer.getvalue()


def _write_jar(folder, name, meta, classes=(), nested=(), manifest=""):
    path = os.path.join(folder, name)
    with open(path, "wb") as fh:
        fh.write(_jar_bytes(meta, classes, nested, manifest))
    return path


def _mod(mod_id, name=None, depends=None, mixins=(), environment="*", version="1.0", provides=()):
    meta = {"schemaVersion": 1, "id": mod_id, "version": version, "name": name or mod_id, "environment": environment,
            "depends": dict({"minecraft": "*", "fabricloader": "*"}, **(depends or {}))}
    if mixins:
        meta["mixins"] = list(mixins)
    if provides:
        meta["provides"] = list(provides)
    return meta


def write_fixture_mods(folder):
    """The made-up mod set the fixture logs refer to; testmod and fabric-api are base mods."""
    lifecycle = _jar_bytes(_mod("fabric-lifecycle-events-v1"), ["net.fabricmc.fabric.impl.lifecycle.Hooks"])
    _write_jar(folder, "fabric-api-0.170.0.jar", _mod("fabric-api", provides=["fabric"], version="0.170.0"),
               nested=[("fabric-lifecycle-events-v1.jar", lifecycle)])
    _write_jar(folder, "testmod-1.0.jar", _mod("testmod"), ["com.example.testmod.SelfTest"])
    _write_jar(folder, "alpha-1.0.jar", _mod("alphamod", "Alpha Mod", mixins=["alpha.mixins.json"]),
               ["com.example.alpha.AlphaMod", "com.example.alpha.mixin.ArgumentsAccessor"])
    _write_jar(folder, "beta-2.0.jar", _mod("betalib", "Beta Lib"),
               ["org.example.beta.RegSupplier", "org.example.beta.RegHelper"])
    _write_jar(folder, "gamma-1.0.jar", _mod("gammamod", "Gamma", mixins=["gamma.mixins.json"]),
               ["net.example.gamma.GammaMod", "net.example.gamma.init.Blocks", "net.example.gamma.net.Handshake",
                "net.example.gamma.harvest.Collector"])
    _write_jar(folder, "delta-1.0.jar", _mod("deltamod", "Delta Mod", depends={"betalib": ">=2.0"}),
               ["io.example.delta.DeltaMod"])
    _write_jar(folder, "kappa-1.0.jar", _mod("kappamod", mixins=["kappa.mixins.json"]), ["net.example.kappa.Kappa"])
    core = _jar_bytes(_mod("hangmod-core"), ["com.example.hang.core.ChunkWait"])
    _write_jar(folder, "hangmod-1.0.jar", _mod("hangmod"), ["com.example.hang.HangMod"],
               nested=[("hangmod-core.jar", core)])
    _write_jar(folder, "drift-1.0.jar", _mod("driftmod"),
               ["org.example.drift.gen.StepSurface", "org.example.drift.world.SpinLock",
                "org.example.drift.world.Loader"])
    _write_jar(folder, "rex-1.0.jar", _mod("rex", "Recipes Extra Xplorer"), ["dev.rex.Rex"])


def fixture_lines(name):
    return (FIXTURES / name).read_text(encoding="utf-8").splitlines()


class CensusTestCase(unittest.TestCase):
    """Builds the fixture mod set once per test in a temporary folder."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="census-test-")
        self.mods = os.path.join(self.tmp, "mods")
        os.makedirs(self.mods)
        write_fixture_mods(self.mods)
        jars = [census.read_fabric_jar(p) for p in census.list_jars(self.mods)]
        self.jars = {j.mod_id: j for j in jars}
        self.index = census.ModIndex(jars, ["fabric-api-0.170.0.jar", "testmod-1.0.jar"])

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def analyze(self, name, **kwargs):
        return census.analyze_lines(fixture_lines(name), self.index, **kwargs)

    def mods_of(self, failures):
        return [f["mod"] for f in failures]


class LogParsingTest(CensusTestCase):

    def test_records_take_the_lines_after_them_and_drop_stream_tags(self):
        lines = ["Starting the bundler", "[10:00:00] [main/INFO]: [STDOUT]: hello", "  not a record",
                 "[10:00:01] [Server thread/ERROR] (com.example.alpha.AlphaMod): broke"]
        records = census.parse_records(lines)
        self.assertEqual(["RAW", "INFO", "ERROR"], [r.level for r in records])
        self.assertEqual("hello", records[1].message, "the [STDOUT] tag names no mod and is removed")
        self.assertEqual([(3, "  not a record")], records[1].extra)
        self.assertEqual("com.example.alpha.AlphaMod", records[2].logger)

    def test_stack_trace_keeps_causes_and_suppressed_exceptions_apart(self):
        records = census.parse_records(fixture_lines("start-crash.txt"))
        crash = next(r for r in records if "Failed to start" in r.message)
        root = crash.throwables[0]
        self.assertEqual(2, len(root.suppressed), "each gathered entrypoint failure is a suppressed exception")
        self.assertEqual(3, len(root.chain()), "the two Caused by blocks chain under the root")
        self.assertTrue(root.short().startswith("IllegalClassLoadError: Illegal classload request"))

    def test_frames_drop_class_loader_module_and_hidden_class_parts(self):
        self.assertEqual(("net.minecraft.server.level.ServerChunkCache$$Lambda", "call", "Unknown Source"),
                         census.parse_frame("\tat knot//net.minecraft.server.level.ServerChunkCache$$Lambda/0x0e02.call"
                                            "(Unknown Source)"))
        self.assertEqual(("jdk.internal.misc.Unsafe", "park", "Native Method"),
                         census.parse_frame("at java.base@25.0.2/jdk.internal.misc.Unsafe.park(Native Method)"))


class BlameTest(CensusTestCase):

    def test_gathered_start_crash_blames_every_mod_that_failed(self):
        analysis, _ = self.analyze("start-crash.txt")
        self.assertEqual("start_crash", analysis["status"])
        self.assertFalse(analysis["done"])
        self.assertEqual(["alpha-1.0.jar", "beta-2.0.jar", "gamma-1.0.jar"], self.mods_of(analysis["failures"]))
        alpha, beta, gamma = analysis["failures"]
        self.assertEqual("names its mixin config", alpha["how"], "the mixin config outranks the entrypoint frame")
        self.assertEqual("names its class", beta["how"], "a sealed-type failure names the class being defined")
        self.assertEqual("delta-1.0.jar", beta.get("victim"), "delta's entrypoint called the library that failed")
        self.assertEqual("class on the stack", gamma["how"])

    def test_critical_mixin_failure_blames_the_mixin_owner_not_the_entrypoint(self):
        analysis, _ = self.analyze("entrypoint-victim.txt")
        failure = analysis["failures"][0]
        self.assertEqual("kappa-1.0.jar", failure["mod"])
        self.assertEqual("gamma-1.0.jar", failure["victim"])

    def test_watchdog_blames_the_merged_handler_before_the_base_test_mod(self):
        analysis, _ = self.analyze("watchdog.txt")
        self.assertEqual("watchdog", analysis["status"])
        failure = analysis["failures"][0]
        self.assertEqual("hangmod-1.0.jar", failure["mod"], "hangmod-core is nested in hangmod's jar")
        self.assertEqual("mixin handler on the stack", failure["how"])
        self.assertEqual(["drift-1.0.jar"], failure["suspects"], "drift hit a linkage error before the hang")

    def test_resolution_failure_names_the_mod_that_misses_a_dependency(self):
        analysis, _ = self.analyze("resolution.txt")
        self.assertEqual("resolution", analysis["status"])
        self.assertEqual(["delta-1.0.jar"], self.mods_of(analysis["failures"]))

    def test_timeout_reads_the_server_thread_from_the_thread_dump(self):
        exit_info = {"timeout": True, "dump_line": 2, "limit": "no Done within 600s", "exited": True, "code": 137}
        analysis, _ = self.analyze("timeout.txt", exit_info=exit_info)
        self.assertEqual("timeout", analysis["status"])
        self.assertEqual("drift-1.0.jar", analysis["failures"][0]["mod"])
        self.assertIn("Server thread", analysis["failures"][0]["evidence"])

    def test_an_idle_mod_thread_in_a_dump_is_not_blamed_for_a_hang(self):
        lines = ["[10:00:05] [Server thread/INFO]: Selecting global world spawn...",
                 '"Server thread" #40 prio=5 waiting on condition',
                 "   java.lang.Thread.State: WAITING (parking)",
                 "\tat jdk.internal.misc.Unsafe.park(java.base@25.0.2/Native Method)",
                 "\tat net.minecraft.util.thread.BlockableEventLoop.managedBlock(BlockableEventLoop.java:159)",
                 "",
                 '"Drift Log Ticker" #52 daemon prio=5 sleeping',
                 "\tat java.lang.Thread.sleep(java.base@25.0.2/Native Method)",
                 "\tat org.example.drift.world.Loader.tick(Loader.java:9)"]
        analysis, _ = census.analyze_lines(lines, self.index, exit_info={"timeout": True, "dump_line": 1})
        failure = analysis["failures"][0]
        self.assertIsNone(failure["mod"])
        self.assertIn("BlockableEventLoop.managedBlock", failure["evidence"], "the stuck server thread is quoted")

    def test_log_tags_and_logger_names_point_at_mods(self):
        rec = census.parse_records(["[1:00] [Server thread/ERROR] (RecipeLog): [REX] Failed to fill display"])[0]
        self.assertEqual("rex-1.0.jar", census.blame_record(rec, self.index)["mod"],
                         "REX is the initials of Recipes Extra Xplorer")
        rec = census.parse_records(["[1:00] [Server thread/ERROR] (com.example.alpha.AlphaMod): could not start"])[0]
        self.assertEqual(("alpha-1.0.jar", "logger name"), (census.blame_record(rec, self.index)["mod"],
                                                            census.blame_record(rec, self.index)["how"]))

    def test_expectation_fails_a_run_that_reached_done(self):
        analysis, _ = self.analyze("new-pack.txt", expect="TESTMOD SUMMARY 6/6")
        self.assertEqual(("expect_failed", False), (analysis["status"], analysis["expect_ok"]))
        analysis, _ = self.analyze("new-pack.txt", expect="re:TESTMOD SUMMARY (\\d+)/\\1")
        self.assertEqual(("ok", True), (analysis["status"], analysis["expect_ok"]))


class OracleDiffTest(CensusTestCase):

    def diff(self):
        _, new_records = self.analyze("new-pack.txt")
        _, old_records = self.analyze("old-pack.txt")
        nc, nf = census.template_counts(new_records, self.index)
        oc, of = census.template_counts(old_records, self.index)
        return new_records, census.diff_templates(nc, nf, oc, of)

    def row(self, rows, text):
        return next(r for r in rows if text in r["template"])

    def test_errors_the_old_game_also_prints_are_not_new(self):
        _, rows = self.diff()
        same = self.row(rows, "Config value")
        self.assertEqual(("same", 1, 1), (same["status"], same["new"], same["old"]),
                         "line numbers differ between runs, the template does not")
        self.assertEqual("same", self.row(rows, "Reference map")["status"])

    def test_repeated_errors_collapse_into_one_template_with_a_count(self):
        _, rows = self.diff()
        rex = self.row(rows, "[REX] Failed to fill display")
        self.assertEqual(("new", 3, 0, "rex-1.0.jar"), (rex["status"], rex["new"], rex["old"], rex["mod"]))
        self.assertIn("ShapedRecipe@#", rex["template"])
        self.assertIn("<id>", rex["template"])

    def test_kinds_separate_mixin_failures_and_stripped_mixins(self):
        _, rows = self.diff()
        self.assertEqual(("mixin_failed", "gamma-1.0.jar"), (self.row(rows, "Mixin apply")["kind"],
                                                             self.row(rows, "Mixin apply")["mod"]),
                         "the message names gammamod even though alpha's class is on the stack")
        self.assertEqual("mixin_stripped", self.row(rows, "retromod/stripped/")["kind"])
        self.assertEqual("gamma-1.0.jar", self.row(rows, "Failed to collect shearable")["mod"])

    def test_first_new_error_skips_errors_the_oracle_shares(self):
        records, rows = self.diff()
        first = census.first_new_error(records, rows)
        self.assertIn("[REX] Failed to fill display", first.message)

    def test_normalize_removes_run_specific_details(self):
        self.assertEqual(census.normalize("took 60.00 seconds at Foo@1a2b3c4d in /Users/me/srv/world/region"),
                         census.normalize("took 12.5 seconds at Foo@99ffee00 in /home/other/srv/world/region"))
        self.assertEqual("handler$mixin$gammamod$onBreak", census.normalize("handler$zab000$gammamod$onBreak"))
        self.assertIn("ByteBufCodecs$#", census.normalize("class ByteBufCodecs$34 is missing"))


class PlanTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="census-plan-")
        self.old = os.path.join(self.tmp, "old")
        self.new = os.path.join(self.tmp, "new")
        for side in (self.old, self.new):
            os.makedirs(side)
            _write_jar(side, "testmod.jar", _mod("testmod"))
            _write_jar(side, "lib.jar", _mod("betalib"), ["org.example.beta.Lib"])
            _write_jar(side, "delta.jar", _mod("deltamod", depends={"betalib": "*"}))
            _write_jar(side, "epsilon.jar", _mod("epsilon", depends={"zetalib": "*"}))
            _write_jar(side, "client.jar", _mod("clientmod", environment="client"))
            _write_jar(side, "e4mc.jar", _mod("e4mc"))
            _write_jar(side, "readme.jar", None)
        _write_jar(self.old, "fabric-api-old.jar", _mod("fabric-api", version="0.155.5", provides=["fabric"]))
        _write_jar(self.new, "fabric-api-old.jar", _mod("fabric-api", version="0.155.5", provides=["fabric"]))
        _write_jar(self.new, "fabric-api-new.jar", _mod("fabric-api", version="0.170.0", provides=["fabric"]))
        _write_jar(self.new, "onlynew.jar", _mod("onlynew"), manifest="Retromod-Loader-Api-Runtime: fabric-26x/25\n")
        self.plan = census.Plan(census.FabricProfile(), census.list_jars(self.old), census.list_jars(self.new),
                                list(census.DEFAULT_BASE) + ["testmod"])

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def reason(self, key):
        return self.plan.by_key()[key].reason

    def test_plan_tests_paired_mods_and_says_why_it_leaves_others_out(self):
        self.assertEqual(["betalib", "deltamod"], [p.key for p in self.plan.candidates()])
        self.assertEqual("client only", self.reason("clientmod"))
        self.assertTrue(self.reason("e4mc").startswith("denied: opens a public network tunnel"))
        self.assertEqual("needs zetalib, which is not in the old mod set", self.reason("epsilon"))
        self.assertEqual("only on the new side", self.reason("onlynew"))
        self.assertTrue(self.plan.by_key()["onlynew"].new.translated, "Retromod's manifest key marks a translation")
        self.assertFalse(self.plan.by_key()["deltamod"].new.translated)
        self.assertEqual(["readme.jar"], self.plan.not_mods["old"])

    def test_only_keeps_the_mods_a_named_mod_requires_as_support(self):
        plan = census.Plan(census.FabricProfile(), census.list_jars(self.old), census.list_jars(self.new),
                           list(census.DEFAULT_BASE) + ["testmod"], only=["deltamod"])
        self.assertEqual(["deltamod"], [p.key for p in plan.tested()])
        self.assertEqual("support", plan.by_key()["betalib"].status, "deltamod cannot load without betalib")
        self.assertEqual({"deltamod", "betalib"}, plan.closure(["deltamod"], "old"))

    def test_newest_duplicate_base_mod_wins(self):
        self.assertEqual(["fabric-api-new.jar", "testmod.jar"], [j.file for j in self.plan.base["new"]])
        self.assertTrue(any("fabric-api-old.jar has the same mod id" in n for n in self.plan.notes))

    def test_closure_adds_required_mods_and_dependents_follow_a_removed_library(self):
        self.assertEqual({"deltamod", "betalib"}, self.plan.closure(["deltamod"], "new"))
        self.assertEqual({"deltamod"}, self.plan.dependents("betalib", {"betalib", "deltamod"}, "new"))

    def test_a_mod_that_nests_a_base_library_takes_no_dependents_with_it(self):
        lifecycle = _jar_bytes(_mod("fabric-lifecycle-events-v1"))
        for side in (self.old, self.new):
            _write_jar(side, "fabric-api-new.jar", _mod("fabric-api", version="0.170.0", provides=["fabric"]),
                       nested=[("lifecycle.jar", lifecycle)])
            _write_jar(side, "bigmod.jar", _mod("bigmod"), nested=[("lifecycle.jar", lifecycle)])
            _write_jar(side, "user.jar", _mod("usermod", depends={"fabric-lifecycle-events-v1": "*"}))
        plan = census.Plan(census.FabricProfile(), census.list_jars(self.old), census.list_jars(self.new),
                           list(census.DEFAULT_BASE) + ["testmod"])
        keys = {p.key for p in plan.candidates()}
        self.assertIn("usermod", keys)
        self.assertEqual(set(), plan.dependents("bigmod", keys - {"bigmod"}, "new"),
                         "the base Fabric API still provides the module bigmod also nests")
        self.assertEqual({"usermod"}, plan.closure(["usermod"], "new"))

    def test_version_key_orders_numbers_numerically(self):
        self.assertGreater(census.version_key("0.170.0+26.4.1"), census.version_key("0.155.5+26.1.2"))
        self.assertGreater(census.version_key("1.10"), census.version_key("1.9-beta"))


class HelpersTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="census-helpers-")

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def test_server_properties_keep_settings_and_force_loopback_offline(self):
        source = os.path.join(self.tmp, "server.properties")
        Path(source).write_text("level-seed=4\nserver-port=25565\nonline-mode=true\n")
        target = os.path.join(self.tmp, "out.properties")
        census.write_properties(source, target, 40123)
        text = Path(target).read_text()
        for line in ("level-seed=4", "server-port=40123", "online-mode=false", "server-ip=127.0.0.1",
                     "enable-rcon=false"):
            self.assertIn(line, text.splitlines())

    def test_probe_comparison_caps_each_registry_at_the_old_count(self):
        old = os.path.join(self.tmp, "old.tsv")
        new = os.path.join(self.tmp, "new.tsv")
        Path(old).write_text("minecraft:block\tgamma:ore\nminecraft:block\tgamma:stone\nminecraft:item\tgamma:ore\n")
        Path(new).write_text("minecraft:block\tgamma:ore\nminecraft:item\tgamma:ore\nminecraft:item\tgamma:extra\n"
                             "minecraft:new_registry\tgamma:x\n")
        row = census.compare_probes(old, new)["gamma"]
        self.assertEqual((3, 2), (row["old"], row["new"]), "the extra item cannot make up for the missing block")
        self.assertEqual(["minecraft:block 1/2"], row["short"])

    def test_lenient_json_accepts_comments_and_trailing_commas(self):
        self.assertEqual({"id": "a", "url": "http://x"},
                         census.lenient_json('{"id": "a", // the id\n "url": "http://x", /* c */}'))


FAKE_SERVER = r"""
import sys, time
print("[10:00:00] [main/INFO]: Loading Minecraft", flush=True)
if sys.argv[1] == "stall":
    print("[10:00:01] [Server thread/INFO]: Selecting global world spawn...", flush=True)
    while True:
        print("[10:00:02] [Worker-Main-1/INFO]: still working", flush=True)
        time.sleep(0.2)
print('[10:00:01] [Server thread/INFO]: Done (1.0s)! For help, type "help"', flush=True)
for i in range(3000):
    print("[10:00:01] [Server thread/ERROR]: [REX] Failed to fill display for recipe %d" % i)
sys.stdout.flush()
for line in sys.stdin:
    print("[10:00:02] [Server thread/INFO]: got " + line.strip(), flush=True)
    if line.strip() == "stop":
        break
"""


class ServerSessionTest(unittest.TestCase):
    """Drives a fake server script, so the runner's waits and stops are checked without Minecraft."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp(prefix="census-session-")
        self.script = os.path.join(self.tmp, "fake_server.py")
        Path(self.script).write_text(FAKE_SERVER)

    def tearDown(self):
        shutil.rmtree(self.tmp, ignore_errors=True)

    def drive(self, mode, commands, **limits):
        import subprocess
        import sys
        import types
        args = types.SimpleNamespace(start_timeout=60, stall_timeout=60, stop_timeout=20, command_timeout=10,
                                     quiet=0.3)
        vars(args).update(limits)
        log_path, pid_path = os.path.join(self.tmp, "console.log"), os.path.join(self.tmp, "java.pid")
        argv = ["sh", "-c", 'echo $$ > "$0"; exec "$@"', pid_path, sys.executable, "-I", self.script, mode]
        with open(log_path, "ab") as log:
            proc = subprocess.Popen(argv, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT)
            info = census.ServerSession(proc, log_path, pid_path, args).drive(commands)
        return info, Path(log_path).read_text()

    def test_done_is_found_even_when_thousands_of_lines_follow_it(self):
        info, log = self.drive("done", ["say hi", "list => got list"])
        self.assertIn("done_after", info, "Done was followed by 3000 lines within one read")
        for line in ("got say hi", "got list", "got stop"):
            self.assertIn(line, log)
        self.assertEqual(0, info["code"])

    def test_silence_on_the_server_thread_counts_as_a_stall_while_workers_print(self):
        info, _ = self.drive("stall", ["say hi"], stall_timeout=2)
        self.assertTrue(info.get("timeout"))
        self.assertIn("no main or server thread output", info["limit"])
        self.assertNotIn("done_after", info)


class ReportTest(CensusTestCase):
    """Builds a census work folder by hand from fixture logs and checks the reports, without a server."""

    def setUp(self):
        super().setUp()
        self.work = os.path.join(self.tmp, "work")
        runs = {}
        for tag, side, log, status in (("old-r1", "old", "old-pack.txt", "ok"), ("new-r1", "new", "start-crash.txt",
                                                                                 "start_crash"),
                                       ("new-r2", "new", "new-pack.txt", "ok")):
            os.makedirs(os.path.join(self.work, "runs", tag))
            shutil.copy(FIXTURES / log, os.path.join(self.work, "runs", tag, "console.log"))
            analysis, _ = census.analyze_lines(fixture_lines(log), self.index)
            runs[tag] = dict(analysis, tag=tag, side=side, keys=[], log="runs/%s/console.log" % tag)
        pairs = []
        for key in ("alphamod", "betalib", "gammamod", "rex"):
            jar = self.jars[key].to_json()
            pairs.append({"key": key, "status": "candidate", "reason": "", "old": jar, "new": jar})
        pairs.append({"key": "clientmod", "status": "skipped", "reason": "client only", "old": None, "new": None})
        alpha_fail = runs["new-r1"]["failures"][0]
        data = {
            "args": {"old": "/srv/old", "new": "/srv/new"},
            "plan": {"base": {"old": [], "new": []}, "base_paths": {"old": [], "new": []}, "pairs": pairs},
            "runs": runs,
            "loops": {"old": {"side": "old", "runs": ["old-r1"], "removed": [], "last": "old-r1", "ok": True,
                              "final": ["alphamod", "betalib", "gammamod", "rex"]},
                      "new": {"side": "new", "runs": ["new-r1", "new-r2"], "last": "new-r2", "ok": True,
                              "final": ["gammamod", "rex"],
                              "removed": [{"key": "alphamod", "round": 1, "run": "new-r1", "how": "blamed by the log",
                                           "failure": alpha_fail},
                                          {"key": "betalib", "round": 1, "run": "new-r1", "how": "needs alphamod",
                                           "failure": {"kind": "dependency", "summary": "requires alphamod"}}]}},
            "each": [], "bisects": [], "final": {"new": "new-r2", "old": "old-r1"},
        }
        with open(os.path.join(self.work, "census.json"), "w") as fh:
            json.dump(data, fh)
        link = os.path.join(self.tmp, "check.tsv")
        Path(link).write_text("mod\tbase\tnew\nalpha-1.0.jar\t3\t0\ngamma-1.0.jar\t9\t0\nrex-1.0.jar\t5\t2\n")
        self.mods_rows, self.diff_rows = census.Report(self.work, link).write()

    def mod_row(self, key):
        return next(r for r in self.mods_rows if r["mod_id"] == key)

    def test_mod_rows_say_what_stopped_each_mod_and_what_it_logs(self):
        alpha = self.mod_row("alphamod")
        self.assertEqual(("loaded", "blocker"), (alpha["old_result"], alpha["new_result"]))
        self.assertIn("IllegalClassLoadError", alpha["reason"])
        self.assertEqual("removed_with_dependency", self.mod_row("betalib")["new_result"])
        gamma = self.mod_row("gammamod")
        self.assertEqual(("loaded", 1, 1), (gamma["new_result"], gamma["error_templates"],
                                            gamma["mixin_failed_templates"]))
        self.assertEqual(("not_run", "client only"), (self.mod_row("clientmod")["new_result"],
                                                      self.mod_row("clientmod")["reason"]))

    def test_report_files_and_link_comparison(self):
        for name in ("census-mods.tsv", "census-findings.tsv", "census-runs.tsv", "census-report.md"):
            self.assertTrue(os.path.isfile(os.path.join(self.work, name)), name)
        report = Path(self.work, "census-report.md").read_text()
        self.assertIn("Link-clean but blocked or logging new errors or mixin failures on the new game (2): "
                      "alphamod, gammamod.", report)
        self.assertNotIn("\u2014", report)
        header = Path(self.work, "census-mods.tsv").read_text().splitlines()[0].split("\t")
        self.assertEqual(list(census.MOD_COLUMNS), header)


if __name__ == "__main__":
    unittest.main()
