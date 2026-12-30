# Server Census: Usage Guide

`scripts/server-census.py` runs the same mods on a headless old server (the oracle, with the original jars) and a headless new server (with Retromod's translations), then says which mod stopped each run and which ERROR and WARN lines only the new game prints. It finds blockers a link check cannot see: a mod that is link-clean but hangs the server, a mixin that silently fails to apply, or a feature that logs an error for each recipe it handles. It reads logs, not code, so it only finds what a server, a short command script and the registry probe reach. Client-only code never runs.

Fabric is the only loader it can start today. NeoForge and Forge have extension points, described at the end.

The tool is stdlib-only Python 3. The registry probe needs a JDK `javac`.

## Start Here

```bash
# 1. See which mods each side tests, loads in every run, or leaves out (no server starts).
python3 scripts/server-census.py plan --old <old server> --new <new server> --base pocmod

# 2. Run the census: the oracle first, then the new game, then a final oracle run of the survivors.
python3 scripts/server-census.py run --old <old server> --new <new server> --work <work dir> \
  --base pocmod --command 'pocmod info' --command 'pocmod selftest' \
  --expect 'POCMOD SUMMARY 23/23' --probe --link-tsv <check.tsv> \
  --wrap "bash <path>/withlock.sh heavy 2 --"

# 3. Rebuild the reports from a finished or stopped run.
python3 scripts/server-census.py report --work <work dir>
```

On an 8 GB Mac, pass `--wrap` with the lock script so each server waits for a slot, and keep `--xmx 2g`. The census itself is a light Python process.

## What It Needs

Each side is a Fabric server folder with an accepted `eula.txt`. The census never writes into it. Two layouts start:

- `lib/` with the Fabric Loader, Mixin and ASM jars, plus `game.jar.txt` naming the vanilla server jar (the layout the Retromod work servers use).
- The Fabric installer's server folder with `fabric-server-launch.jar` and `fabric-server-launcher.properties`.

Mods come from `<server>/mods` unless `--old-mods` or `--new-mods` names another folder. Originals and translations pair by mod id. The plan leaves out client-only mods, mods present on one side only, mods whose required mods are missing on either side, and mods on the deny list (`e4mc`, which opens a public network tunnel; `--allow e4mc` runs it anyway). A mod id loads once per side, so the newest version of a duplicate wins.

Base mods load in every run and are never blamed first: `fabric-api`, `retromod`, `fabric-language-*`, and every id or file glob given with `--base`. Pass the test mod and any helper jar with `--base`.

`--only` narrows the tested mods to the ids or file globs it names. The mods they require stay in the plan as support mods: they load in every run that needs them, but are never tested on their own. `--skip` leaves mods out entirely.

## What a Run Does

Each run gets a fresh game folder under `<work>/runs/<tag>/game`: copies of the selected jars, the server's `eula.txt`, and its `server.properties` with `server-ip=127.0.0.1`, a free port, `online-mode=false`, and RCON, query and the management server off. A `world.pristine` folder in the server folder is copied as the world; otherwise the server generates one from its seed. `--copy-config` copies `<server>/config` too. The bundler's libraries go to `<work>/cache/<side>`, so the server folder stays untouched.

The census starts the server with its own log4j configuration, which adds the logger name to every line. On macOS it also runs the JVM under `sandbox-exec` with a profile that blocks every outbound connection except to this machine, DNS included (`--sandbox off` turns it off; `--sandbox on` fails if `sandbox-exec` is missing). Both servers try to reach Mojang's key and service hosts at startup even in offline mode, so the sandbox matters.

After `Done`, it sends each `--command`, then the default smoke script: summon a pig, a zombie and a villager, `forceload add 0 0`, `tick sprint 400`, `reload`, `save-all`. `--no-smoke` skips the script. A command written as `text => regex` waits for the regex; otherwise the census waits until the log is quiet for `--quiet` seconds. Then it sends `stop`.

A server whose main and server threads print nothing for `--stall-timeout` (240 seconds) before `Done`, reaches no `Done` within `--start-timeout` (600 seconds), or does not exit within `--stop-timeout` (120 seconds) after `stop`, gets `SIGQUIT` for a thread dump, then `stop`, `SIGTERM` and `SIGKILL`. The stall timeout matters because a hang before `Done`, such as a chunk system that never finishes the spawn area of a fresh world, starts no watchdog. Signals go only to the PID the Java process wrote itself, never to a pattern. The game folder is deleted after the run unless `--keep-run-dirs` is given; the log, crash reports, `result.json` and the probe table stay.

## Modes

- `--mode all` (default) runs the oracle with every tested mod, removes the mods its failures blame, and repeats until a run passes. Those are native failures. Then it does the same on the new game, without the native failures unless `--keep-native-failures` is given. When a failure names no mod, it bisects the set. Finally it runs the oracle with exactly the mods that survived on the new game, for a clean log diff.
- `--mode each` runs every tested mod alone, with the mods it requires, on both games (`--no-oracle` skips the old game). It costs two runs per mod.
- `--mode bisect` runs the whole set on the new game and, if it fails, halves it until one mod fails alone or a failing run blames one. A failure that needs mods from both halves is reported as an interaction.

A run passes when it reached `Done`, nothing crashed or hung, it stopped cleanly, and the `--expect` text appeared (prefix `re:` for a regex). `--max-runs` (60) and `--max-rounds` (12) bound the work, and `--resume` reuses finished runs whose tag and mod list match, reading their logs again with the current rules. The census stops before a run when free disk falls under `--min-free-gb` (4).

## How It Blames a Mod

A fatal failure is blamed on one jar. Fabric gathers every entrypoint failure into one crash, so one run can blame several mods. The evidence, in order:

1. Text that names the mod: `from mod <id>` and mixin config names in Mixin errors, a class named in `is not a permitted subclass`, `Mixin transformation of`, or `Could not initialize class`, and `Mod '<name>' (<id>)` in loader messages. The deepest cause is read first.
2. The innermost mod frame of the deepest cause: a class from the mod's jar (nested jars included), or a mixin handler merged into a game class, such as `wrapOperation$zeb000$c2me-base$instrumentAwaitChunk`, whose middle part is the mod id.
3. The entrypoint provider Fabric names (`provided by '<id>'`).

Frames in shared libraries (Kotlin, MixinExtras, Fabric Loader, Minecraft) name no mod. Evidence inside `com.retromod.` classes, embedded in a mod jar or not, is marked as Retromod code in the report, because a failure there is a Retromod bug rather than a mod gap. Tested mods win over base mods, so a test mod at the bottom of a hung stack is not blamed for a hang above it. When the blamed mod differs from the mod whose code was running, the failure records that mod as the victim (one mod's broken mixin surfacing in another mod's entrypoint).

A watchdog stop, start timeout or stop hang is blamed on the innermost mod frame of the server thread, or of the main thread before the server starts. Other threads in the dump are not used: an idle mod thread says nothing about what the server waits for. Without a mod frame, the report quotes the top of the server thread's stack. Mods that hit a linkage error (`NoSuchMethodError`, `NoClassDefFoundError` and the like) earlier in the log are listed as suspects. When the stuck stack names no mod and exactly one tested mod is a suspect, `all` mode removes it and says the blame was inferred; with no suspect or several, it bisects.

Single log lines are blamed by the same text rules, then by a leading tag such as `[REI]` (matched against mod ids, names and the initials of names), then by the logger name, then by a class name the message mentions.

## The Oracle Diff

Every WARN and ERROR record becomes a template: identity hash codes, numbers, UUIDs, file paths, resource ids such as `minecraft:oak_boat`, and merged handler prefixes are replaced with placeholders, so the same problem in two runs compares equal. Each template also has a kind: `mixin_failed`, `mixin_stripped` (a mixin Retromod removed on purpose), `mixin_target_missing`, `class_probe`, `refmap`, `exception`, or `log`.

Templates are compared between the new run and the oracle run: `new` (only on the new game), `more` (at least twice as often and 3 more lines), `same`, and `gone`. Only `new` and `more` count against a mod. The first ERROR record with a `new` or `more` template is the run's first new error.

## Registry Probe

`--probe` compiles `scripts/server-census-probe/RegistryProbe.java` with `javac --release 17` (against a compile-only copy of Fabric Loader's `ModInitializer` interface) and adds the jar to both sides. Once the server starts, it writes every built-in and data-driven registry entry to `census-probe.tsv`. It reaches the server through Fabric API's `SERVER_STARTED` event by reflection, and calls members by their Mojang names on 26.1 and newer or their intermediary names before, so one jar runs on both games. It needs Java 17 or newer, and its intermediary path has not been run on a pre-26.1 server yet. The report compares entries per namespace, capped per registry, so a registry the new game adds cannot hide a loss elsewhere. The probe counts what registered, not whether it works.

## Output Files

All in the work folder:

- `census-report.md`: a short summary of both games, the blockers with their evidence, the new errors per mod, the link check comparison, and registry losses.
- `census-mods.tsv`: one row per mod. `translated` is `yes` when the new jar carries Retromod's manifest keys or embedded helpers. `plan` and `plan_reason` say whether it was tested. `old_result` and `new_result` are `loaded`, `native_failure`, `blocker`, `removed_with_dependency`, `in_failing_set`, `support`, or `not_run`. `reason` and `evidence` quote the failure. `link_refs` comes from `--link-tsv` (first column the jar name, last column the unresolved reference count). `error_templates`, `error_lines`, `warn_templates`, `mixin_failed_templates` and `mixin_stripped_templates` count new or increased templates blamed on the mod; `mixin_failed_old` counts its mixin failures on the oracle. `registry_old` and `registry_new` come from the probe.
- `census-findings.tsv`: every template that is not `same`, with its counts, kind, mod and one example line.
- `census-runs.tsv`: every run with its status (`ok`, `resolution`, `start_crash`, `watchdog`, `run_crash`, `timeout`, `stop_hang`, `exit`, `expect_failed`), time, error count, failures and first error.
- `census.json` and `runs/<tag>/result.json`: the same data for scripts and for `--resume`.

## Reading Saved Logs

`analyze` reads console logs a server already wrote, with no server start. It needs the mod jars the log had, for blame:

```bash
python3 scripts/server-census.py analyze --log new/console.log --mods new/mods \
  --oracle old/console.log --oracle-mods old/mods --base pocmod --tsv findings.tsv
```

It prints the status, each fatal failure with its mod and evidence, the template counts against the oracle, the first new error, and new error lines per mod. Logs without logger names (the vanilla console format) work too; only logger-name blame is lost.

## Limits

The census runs a dedicated server, so client-only mods and client paths of common mods are never exercised, and a key-press or rendering crash never shows. The smoke script reaches startup, a short sprint, a reload and a save; a feature behind player actions can still be broken in a run that passes. One run per set and seed is not proof against timing-dependent failures. Bisection costs about two runs per halving. Blame is a pointer to the first mod the evidence names, not a proof of fault; check the quoted evidence before filing a bug.

## NeoForge and Forge

The loader-specific parts sit behind `--loader` and a profile class (`FabricProfile`; `ForgeFamilyProfile` is the placeholder). A NeoForge or Forge profile needs:

- `read_mod`: mod ids from `META-INF/neoforge.mods.toml` or `META-INF/mods.toml` (`modId`, `[[dependencies.<id>]]` with `type` on NeoForge 20.5+ and `mandatory` on Forge and older NeoForge, `side`), mixin configs from `[[mixins]]` and the manifest's `MixinConfigs`, and nested jars from `META-INF/jarjar/metadata.json`.
- `launch`: the installer's `run.sh` arguments, that is `@user_jvm_args.txt @libraries/net/neoforged/neoforge/<version>/unix_args.txt nogui` (Forge: `net/minecraftforge/forge`). The arguments name `libraries/` relative to the working folder, so the game folder needs a link to the server's `libraries/`.
- Two launches per run when the new side holds original jars for Retromod to translate at load time. In the default in-place mode a Forge or NeoForge server translates pending mods into `retromod-cache/` and asks for a restart, so the census must start, stop and start again, and analyze the second log. Jars the CLI already translated load in one launch.
- Fatal markers: FML's mod loading errors, where each `ModLoadingIssue` names a mod, and the `-fml` crash report. Check the exact wording against a failing NeoForge and a failing Forge log before matching on it. Merged mixin handler names and the vanilla `Done` and watchdog lines are the same as on Fabric.
- The probe: a NeoForge entrypoint (`@Mod` class) and `ServerStartedEvent` instead of Fabric API's lifecycle event.

## Tests

```bash
PYTHONPATH=. python3 -m unittest scripts.tests.test_server_census
```

The tests read the fixture logs in `scripts/tests/fixtures/server-census/` and build small mod jars in a temporary folder. They start no Minecraft server; two of them drive a small fake server script to check the runner's waits and stops.
