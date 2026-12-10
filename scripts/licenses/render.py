import json, hashlib, os, re, sys, collections
W, OUT = sys.argv[1], sys.argv[2]
d = json.load(open(f"{W}/collected.json"))
spdx = lambda n: open(f"{W}/spdx/{n}.txt").read().strip()
def elected(expr):
    # Choose a permissive alternative for OR-expressions; prefer MIT, then Apache-2.0.
    e = expr.replace("/", " OR ")
    if "(" in e or (" AND " in e and " OR " in e):
        return [expr]  # compound expression: all declared terms apply
    if " AND " in e and " OR " not in e.split(" AND ")[0]:
        return [x.strip("() ") for x in e.split(" AND ")]
    opts = [o.strip("() ") for o in re.split(r"\s+OR\s+", e)]
    for pref in ("MIT", "Apache-2.0", "BSD-3-Clause", "BSD-2-Clause", "ISC", "Zlib", "BSL-1.0"):
        if pref in opts: return [pref]
    return [opts[0]]
L = []
w = L.append
w("THIRD-PARTY SOFTWARE NOTICES AND LICENSES\n")
w("Usage widget for Codex bundles the official, unmodified OpenAI Codex App Server binary:")
VER, SHA = os.environ["CODEX_VERSION"], os.environ["CODEX_SHA256"]
w(f"  codex-app-server {VER} (aarch64-unknown-linux-musl)")
w(f"  https://github.com/openai/codex/releases/tag/rust-v{VER}")
w(f"  Release archive SHA-256: {SHA}")
w("  Codex: Copyright 2025 OpenAI, Apache License 2.0 (see APACHE-2.0.txt and CODEX-NOTICE.txt).\n")
w("The binary statically links the open-source components listed below. The list was generated")
w("from codex-rs/Cargo.lock at the release tag by walking the full dependency tree of the")
w("codex-app-server package; it is intentionally inclusive and also lists build-time and")
w("other-platform dependencies that may not be present in this binary. Each crate archive was")
w("verified against the Cargo.lock checksum before its license files were extracted.")
w("Where a component is offered under a choice of licenses, the first permissive license")
w("listed under \"Elected\" is used for this distribution.\n")
w("=" * 78)
w("MPL-2.0 COMPONENTS: SOURCE CODE AVAILABILITY")
w("=" * 78)
mpl = [r for r in d["registry"] if "MPL-2.0" in r["license"]]
w("The following components are licensed under the Mozilla Public License 2.0. Their Source Code")
w("Form is available at the URLs below (exact versions as distributed):")
for r in mpl:
    w(f"  {r['name']} {r['version']}: https://crates.io/crates/{r['name']}/{r['version']}  {r['repository']}")
w("")
w("=" * 78)
w(f"COMPONENT LIST ({len(d['registry'])} crates.io packages, {sum(len(g['crates']) for g in d['git_files'])} git packages, {len(d['path'])} Codex workspace crates)")
w("=" * 78)
for r in d["registry"]:
    w(f"{r['name']} {r['version']}  [{r['license']}]  Elected: {' AND '.join(elected(r['license']))}")
for g in d["git_files"]:
    for c in g["crates"]:
        w(f"{c}  [see license files of {g['repo']} @ {g['rev'][:12]}]")
w("\nCodex workspace crates (Copyright OpenAI, Apache-2.0):")
w("  " + ", ".join(d["path"]))
w("")
# Group identical license texts.
groups = collections.OrderedDict()
for r in d["registry"]:
    for fname, txt in r["files"]:
        k = hashlib.sha256(txt.strip().encode()).hexdigest()
        groups.setdefault(k, {"text": txt.strip(), "users": []})["users"].append(f"{r['name']} {r['version']} ({fname})")
for g in d["git_files"]:
    for fname, txt in g["files"]:
        k = hashlib.sha256(txt.strip().encode()).hexdigest()
        groups.setdefault(k, {"text": txt.strip(), "users": []})["users"].append(f"{', '.join(g['crates'])} ({g['repo']} {fname})")
w("=" * 78)
w("LICENSE AND NOTICE TEXTS SHIPPED BY THE COMPONENTS")
w("=" * 78)
for i, g in enumerate(groups.values(), 1):
    w(f"\n----- Text {i} -----")
    w("Applies to: " + "; ".join(g["users"]))
    w("")
    w(g["text"])
nofile = [r for r in d["registry"] if not r["files"]]
w("\n" + "=" * 78)
w("COMPONENTS WITHOUT THEIR OWN LICENSE FILE")
w("=" * 78)
w("These packages declare a license in their manifest but ship no license file. The standard")
w("license texts below apply, with the copyright holders taken from the package authors.\n")
needed = set()
for r in nofile:
    el = elected(r["license"]); needed.update(el)
    who = ", ".join(r["authors"]) or "the respective authors"
    w(f"{r['name']} {r['version']}: {' AND '.join(el)}. Copyright (c) {who}. {r['repository']}")
for lic in sorted(needed):
    w(f"\n----- Standard text: {lic} -----\n")
    w(spdx(lic))
open(OUT, "w").write("\n".join(L) + "\n")
print("texts:", len(groups), "no-file:", len(nofile), "licenses needed:", sorted(needed))
