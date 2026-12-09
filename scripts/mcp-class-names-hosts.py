#!/usr/bin/env python3
"""Writes forge-mcp-class-names-hosts.tsv: each MCP class name of forge-mcp-class-names.tsv with its class on every host
from 1.17 to 1.21.11.

A Forge or NeoForge host before 26.1 takes these instead of the 26.x targets. The class is found by its Fabric
intermediary id, which stays the same across versions: the newest MCPConfig that has the MCP name gives its obfuscated
name, that version's intermediary gives the id, and each host's intermediary and Mojang mappings give its name there.
A row is MCP_NAME, LIVE and the versions where its target changes, as VERSION=TARGET, or VERSION@LOADER=TARGET where
Forge and NeoForge differ; a host takes the latest entry at or before its own version for its loader, and TARGET '-'
leaves the MCP name alone there. LIVE is 'host' when a 1.17 to 26.x version or Yarn has a class under the MCP name, so
only a mod known to be older takes the row.

Besides the 26.x table's rows, the table holds the MCP names that the 1.12.2 tables map instead (Block, Item, Entity,
PlayerEntity and the like, which MCP kept from 1.12.2). The 1.12.2 table loads on 1.17 to 1.21.1 hosts and maps them
there, so these rows start where it stops, at 1.21.2, apart from the few it lacks.

It also holds the MCP names the 26.x table leaves out although an older host names the class otherwise: names 26.x
gives the class itself (26.1 moved Util into net/minecraft/util and the advancement triggers into criterion), and
classes 26.x removed or rebuilt (PotionUtils, whose id 1.20.5 gave to PotionContents). Such a name is left out when a
1.17 or newer version uses it, or the class's own 1.14 to 1.16.5 Mojang name, for another class, or when --skip lists
it. Where the class's id gets a new name and keeps under half its member names, the class was rebuilt. A host without
the class takes the last name the class had only where --carried says Retromod's shim chain carries that name to a
class there, as its PotionUtils bridge does from 1.20.5; anywhere else the row leaves the name alone.

Three kinds of rows need more than the id:
- A class the game later removed keeps the last name it had, which Retromod's shim chain carries on, as on 26.x hosts.
- The few rows whose 26.x target is not the same class (text components, which 1.19 turned into contents records, and
  the disk feature) keep the name the class had before that change, or the 26.x target once a host has it.
- A row with no class at a version, one whose MCP name is a class of that version too, or one --unresolved or --taken
  lists for that version and loader, is left alone there. A row registered before another shim's redirect of the same
  name would bind its version limits to that redirect.

Only names the 26.x table maps are read, so every exclusion it makes holds here too. Every download is data; nothing
from it runs.

Usage:
  mcp-class-names-hosts.py --table src/main/resources/retromod/forge-mcp-class-names.tsv
      --names26 src/main/resources/intermediary-to-mojang.tsv
      --mcp <mc>=<dir> ...    (MCP versions, newest first; each dir has mcp_config.zip, intermediary.jar,
                               client_mappings.txt and server_mappings.txt)
      --host <mc>=<intermediary>,<client_mappings.txt>,<server_mappings.txt> ...   (hosts, oldest first)
      --table1122 src/main/resources/retromod/forge-1.12.2-class-moves.tsv
      --table1122-older src/main/resources/retromod/forge-1.12.2-class-moves-1201.tsv
      --yarn <yarn-v2.jar> ...   (Yarn class names, which a mod built with Loom can keep)
      [--unresolved <file>]   (lines "MCP_NAME<TAB>VERSION<TAB>LOADER": the chain leaves that row unresolved there)
      [--taken <file>]   (the same lines: another registration in the game maps the name there)
      [--carried <file>]   (the same lines: the chain carries a removed class's last name to a class there; without
                            it every last name is kept, as the probe that finds them needs)
      [--skip <file>]   (MCP names that meant different classes, which get no row of the names the 26.x table leaves out)
      --out src/main/resources/retromod/forge-mcp-class-names-hosts.tsv
"""
import argparse
import re
import zipfile

# A ProGuard member line, and the generated members that say nothing about a class's API.
MEMBER = re.compile(r"^\s+(?:\d+:\d+:)?\S+ ([\w$<>]+)(?:\(.*\))? -> \S+$")
SYNTHETIC = re.compile(r"^(<init>|<clinit>|lambda\$.*|access\$.*|values|valueOf|\$values|\$VALUES"
                       r"|\$deserializeLambda\$)$")
ANONYMOUS = re.compile(r"\$\d")
# A class whose id gets a new name and keeps less than this share of its member names was rebuilt.
REBUILT_BELOW = 0.5


def read_tsrg_classes(zip_path):
    """MCP class name -> obfuscated name, from MCPConfig's joined.tsrg."""
    out = {}
    with zipfile.ZipFile(zip_path) as z, z.open("config/joined.tsrg") as f:
        for raw in f:
            line = raw.decode("utf-8")
            if line.startswith(("\t", " ", "#")) or not line.strip():
                continue
            parts = line.split()
            if len(parts) >= 2:
                out[parts[1]] = parts[0]
    return out


def tiny_lines(path):
    """The lines of a tiny file, or of the mappings.tiny inside an intermediary jar."""
    if path.endswith(".tiny"):
        with open(path, encoding="utf-8") as f:
            yield from f
        return
    with zipfile.ZipFile(path) as z, z.open("mappings/mappings.tiny") as f:
        for raw in f:
            yield raw.decode("utf-8")


def read_intermediary_classes(path):
    """Obfuscated name -> intermediary id, from tiny v1 (CLASS) or v2 (c) lines."""
    out = {}
    for line in tiny_lines(path):
        parts = line.rstrip("\n").split("\t")
        if parts[0] in ("CLASS", "c") and len(parts) >= 3:
            out[parts[1]] = parts[2]
    return out


def read_mojang_classes(*paths):
    """Obfuscated name -> Mojang name, from ProGuard mapping files."""
    out = {}
    for path in paths:
        with open(path, encoding="utf-8") as f:
            for line in f:
                if line.startswith((" ", "#")) or " -> " not in line:
                    continue
                name, obf = line.rstrip(":\n").split(" -> ")
                out.setdefault(obf.replace(".", "/"), name.replace(".", "/"))
    return out


def read_mojang_members(paths, wanted):
    """Obfuscated name -> the member names Mojang's mappings give it, for the obfuscated classes in wanted."""
    out, current = {}, None
    for path in paths:
        with open(path, encoding="utf-8") as f:
            for line in f:
                if line.startswith("#") or " -> " not in line:
                    continue
                if not line.startswith(" "):
                    obf = line.rstrip().rstrip(":").split(" -> ")[1].replace(".", "/")
                    current = obf if obf in wanted else None
                    continue
                match = MEMBER.match(line.rstrip()) if current else None
                if match and not SYNTHETIC.match(match.group(1)):
                    out.setdefault(current, set()).add(match.group(1))
    return out


def read_table_keys(path):
    """The keys of a NAME<TAB>TARGET table."""
    keys = set()
    with open(path, encoding="utf-8") as f:
        for line in f:
            if not line.startswith("#") and "\t" in line:
                keys.add(line.split("\t", 1)[0])
    return keys


def read_yarn_classes(jar_path):
    """Every named class in a Yarn tiny v2 jar."""
    names = set()
    with zipfile.ZipFile(jar_path) as z, z.open("mappings/mappings.tiny") as f:
        for raw in f:
            parts = raw.decode("utf-8").rstrip("\n").split("\t")
            # The last namespace is the named one: "c<TAB>intermediary<TAB>named" in a Yarn v2 jar.
            if parts[0] == "c" and len(parts) >= 3:
                names.add(parts[-1])
    return names


def read_names26(path):
    """Intermediary id -> the class on 26.x hosts, from Retromod's bundled table."""
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if parts[0] == "CLASS" and len(parts) >= 3:
                out[parts[1]] = parts[2]
    return out


def targets_for(row_id, target26, names26, hosts):
    """The row's target on each host, in host order: the class's own name, or the fallbacks the docstring describes."""
    names = [host["by_id"].get(row_id) if row_id else None for host in hosts]
    same_class = row_id is not None and names26.get(row_id) == target26
    targets = []
    last = None
    first = next((name for name in names if name), None)
    for host, name in zip(hosts, names):
        if same_class and name:
            target = name
        elif not same_class and name and name == first:
            # The class has not changed kind yet, as a text component until 1.18.2.
            target = name
        elif not same_class and target26 in host["classes"]:
            target = target26
        else:
            # Removed, or changed into something else: the last name it had, which the chain carries on.
            target = last
        targets.append(target)
        if target:
            last = target
    return targets


def kept_share(before, after):
    """The share of a class's member names that its next version keeps; 1 when either side is unknown."""
    if not before or not after:
        return 1.0
    return len(before & after) / len(before)


def targets_left_out(row_id, era, hosts):
    """A left-out row's target on each host: the class's own name until it is removed or rebuilt, then its last one."""
    previous_name, previous_members = era
    targets, last, rebuilt = [], None, False
    for host in hosts:
        name = host["by_id"].get(row_id)
        if name and not rebuilt:
            members = host["members"].get(row_id)
            # A new name over a mostly new API is another class with the old id, as PotionContents in 1.20.5.
            if name != previous_name and kept_share(previous_members, members) < REBUILT_BELOW:
                rebuilt = True
            else:
                last, previous_name, previous_members = name, name, members or previous_members
        targets.append(last)
    return targets


def other_class_named(name, row_id, hosts, ids26):
    """Whether a host from 1.17 or 26.x has another class under name."""
    for host in hosts:
        if name in host["classes"]:
            owner = host["id_of"].get(name)
            # A class the host ships unobfuscated has no id; it is this class unless the id lives on elsewhere.
            if owner != row_id and (owner is not None or row_id in host["by_id"]):
                return True
    return name in ids26 and ids26[name] != row_id


def left_out_rows(sources, era_mojang, hosts, names26, taken):
    """The MCP names no other row covers whose class an older host names otherwise, with their ids and eras."""
    ids26 = {}
    for iid, name in names26.items():
        ids26.setdefault(name, iid)
    rows = {}
    for version, names, inter in sources:
        for name, obf in names.items():
            if name in rows or name in taken or ANONYMOUS.search(name) or obf not in inter:
                continue
            row_id = inter[obf]
            if not any(host["by_id"].get(row_id, name) != name for host in hosts):
                continue
            own_name = era_mojang[version][0].get(obf)
            # The name, or the class's own Mojang name, now standing for another class makes the row unsafe.
            if other_class_named(name, row_id, hosts, ids26) or (
                    own_name and own_name != name and other_class_named(own_name, row_id, hosts, ids26)):
                rows[name] = None
                continue
            rows[name] = (row_id, version, obf, own_name)
    return {name: row for name, row in rows.items() if row}


LOADERS = ("forge", "neoforge")
LAST_OLDER_TABLE_HOST = "1.21.1"


def version_key(version):
    return tuple(int(part) for part in version.split("."))


def entries(name, hosts, targets, unresolved, older_table_maps):
    """The row's change points: unqualified where both loaders agree, VERSION@LOADER where they differ."""
    changes, previous = [], {loader: None for loader in LOADERS}
    for host, target in zip(hosts, targets):
        values = {}
        for loader in LOADERS:
            # A host that has a class under the MCP name itself, the same class or another, keeps that name, since
            # some passes read redirects without the version limits. So does one the older 1.12.2 table maps.
            kept = (name in host["classes"] or (name, host["version"], loader) in unresolved
                    or older_table_maps and version_key(host["version"]) <= version_key(LAST_OLDER_TABLE_HOST))
            values[loader] = target if target and target != name and not kept else "-"
        if values["forge"] == values["neoforge"]:
            value = values["forge"]
            if any(previous[loader] != value for loader in LOADERS):
                changes.append(f"{host['version']}={value}")
                previous = {loader: value for loader in LOADERS}
            continue
        for loader in LOADERS:
            if values[loader] != previous[loader]:
                changes.append(f"{host['version']}@{loader}={values[loader]}")
                previous[loader] = values[loader]
    return changes


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--table", required=True)
    parser.add_argument("--names26", required=True)
    parser.add_argument("--mcp", nargs="+", required=True)
    parser.add_argument("--host", nargs="+", required=True)
    parser.add_argument("--table1122", required=True)
    parser.add_argument("--table1122-older", required=True)
    parser.add_argument("--yarn", nargs="+", required=True)
    parser.add_argument("--unresolved")
    parser.add_argument("--taken")
    parser.add_argument("--carried")
    parser.add_argument("--skip")
    parser.add_argument("--out", required=True)
    args = parser.parse_args()

    sources, folders = [], {}
    for spec in args.mcp:
        version, folder = spec.split("=", 1)
        folders[version] = folder
        sources.append((version, read_tsrg_classes(folder + "/mcp_config.zip"),
                        read_intermediary_classes(folder + "/intermediary.jar")))
    era_mojang = {version: (read_mojang_classes(f"{folder}/client_mappings.txt", f"{folder}/server_mappings.txt"),)
                  for version, folder in folders.items()}
    hosts = []
    for spec in args.host:
        version, files = spec.split("=", 1)
        intermediary, client, server = files.split(",")
        mojang = read_mojang_classes(client, server)
        obf_of = {iid: obf for obf, iid in read_intermediary_classes(intermediary).items() if obf in mojang}
        by_id = {iid: mojang[obf] for iid, obf in obf_of.items()}
        hosts.append({"version": version, "by_id": by_id, "classes": set(mojang.values()),
                      "id_of": {name: iid for iid, name in by_id.items()}, "obf_of": obf_of,
                      "mappings": (client, server), "members": {}})
    names26 = read_names26(args.names26)
    unresolved = set()
    for path in (args.unresolved, args.taken):
        if not path:
            continue
        with open(path, encoding="utf-8") as f:
            for line in f:
                if line.strip() and not line.startswith("#"):
                    name, version, loader = line.rstrip("\n").split("\t")[:3]
                    unresolved.add((name, version, loader))
    # Without --carried, as for the probe that builds it, every last name is kept.
    carried, skip = None, set()
    if args.carried:
        with open(args.carried, encoding="utf-8") as f:
            carried = {tuple(line.rstrip("\n").split("\t")[:3]) for line in f if line.strip() and not line.startswith("#")}
    if args.skip:
        with open(args.skip, encoding="utf-8") as f:
            skip = {line.strip() for line in f if line.strip() and not line.startswith("#")}
    # A name a newer mod may use: any class name a 1.17 or newer version had, on a host or in Yarn.
    named = set(names26.values())
    for host in hosts:
        named |= host["classes"]
    for jar in args.yarn:
        named |= read_yarn_classes(jar)

    table_rows = []
    with open(args.table, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or not line.strip():
                continue
            columns = line.rstrip("\n").split("\t")
            table_rows.append((columns[0], columns[1], columns[2] == "host"))
    # The 1.12.2 tables' keys that are MCP names too, which the 26.x table leaves to them.
    keys26 = read_table_keys(args.table1122)
    keys_older = read_table_keys(args.table1122_older)
    mcp_named = set().union(*(names for _, names, _ in sources))
    in_table = {name for name, _, _ in table_rows}
    extra = sorted(((keys26 | keys_older) & mcp_named) - in_table)
    # The names the 26.x table leaves out, and the member names a rebuild check compares for them.
    left_out = left_out_rows(sources, era_mojang, hosts, names26, in_table | keys26 | keys_older | skip)
    wanted_ids = {row[0] for row in left_out.values()}
    for host in hosts:
        wanted = {host["obf_of"][iid] for iid in wanted_ids if iid in host["obf_of"]}
        members = read_mojang_members(host["mappings"], wanted)
        host["members"] = {iid: members.get(host["obf_of"][iid]) for iid in wanted_ids if iid in host["obf_of"]}
    era_members = {}
    for version, folder in folders.items():
        wanted = {obf for _, v, obf, _ in left_out.values() if v == version}
        era_members[version] = read_mojang_members((f"{folder}/client_mappings.txt", f"{folder}/server_mappings.txt"),
                                                   wanted)

    rows, left = [], 0
    for name, target26, live in table_rows + [(name, None, name in named) for name in extra]:
        row_id = next((inter[names[name]] for _, names, inter in sources
                       if name in names and names[name] in inter), None)
        # A name of the 1.12.2 tables is the same class by id; the older table maps it on hosts up to 1.21.1.
        older_table_maps = target26 is None and name in keys_older
        if target26 is None:
            target26 = names26.get(row_id)
        targets = targets_for(row_id, target26, names26, hosts)
        changes = entries(name, hosts, targets, unresolved, older_table_maps)
        if changes == [f"{hosts[0]['version']}=-"]:
            left += 1
            continue
        rows.append((name, "host" if live else "", changes))
    for name in sorted(left_out):
        row_id, version, obf, own_name = left_out[name]
        targets = targets_left_out(row_id, (own_name, era_members[version].get(obf)), hosts)
        # A host without the class takes the last name only where the chain carries it on.
        left_alone = set() if carried is None else {
            (name, host["version"], loader) for host, target in zip(hosts, targets)
            if target and target not in host["classes"] for loader in LOADERS
            if (name, host["version"], loader) not in carried}
        changes = entries(name, hosts, targets, unresolved | left_alone, False)
        if changes == [f"{hosts[0]['version']}=-"]:
            left += 1
            continue
        rows.append((name, "host" if name in named else "", changes))

    with open(args.out, "w", encoding="utf-8") as f:
        f.write("# Forge 1.14 to 1.16.5 (MCP) class names -> the class on each Forge and NeoForge host from 1.17\n")
        f.write("# to 1.21.11.\n")
        f.write("# Generated by scripts/mcp-class-names-hosts.py from forge-mcp-class-names.tsv, MCPConfig\n")
        f.write("# (obfuscated <-> MCP class), Fabric intermediary (CC0-1.0) of " + ", ".join(v for v, _, _ in sources)
                + " and of each host,\n")
        f.write("# and Mojang's official mappings of each host, joined on the intermediary id. A host takes the last\n")
        f.write("# VERSION=TARGET at or before its version, where VERSION@LOADER=TARGET applies to that loader only\n")
        f.write("# (forge or neoforge); '-' leaves the name alone. LIVE 'host' means a 1.17 or newer version or Yarn\n")
        f.write("# has a class under the MCP name. The rows after forge-mcp-class-names.tsv's are the MCP names the\n")
        f.write("# 1.12.2 tables also map (Block, Entity, PlayerEntity...), from the first host where\n")
        f.write("# forge-1.12.2-class-moves-1201.tsv no longer maps them. Then come the MCP names that table leaves out\n")
        f.write("# although an older host names the class otherwise (Util, PotionUtils...).\n")
        f.write("# MCPConfig data (c) 2018 Forge Development LLC, under the license in META-INF/licenses/mcpconfig;\n")
        f.write("# this table is an altered work derived from it. Do not edit by hand.\n")
        f.write("# MCP_NAME\tLIVE\tVERSION[@LOADER]=TARGET...\n")
        for name, live, changes in rows:
            f.write(name + "\t" + live + "\t" + "\t".join(changes) + "\n")
    print(f"rows {len(rows)}, left alone on every host {left}")


if __name__ == "__main__":
    main()
