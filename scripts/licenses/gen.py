import hashlib, io, json, re, sys, tarfile, tomllib, urllib.request, concurrent.futures as cf
W = sys.argv[1]
lock = tomllib.load(open(f"{W}/Cargo.lock", "rb"))
pk = lock["package"]; byname = {}
for p in pk: byname.setdefault(p["name"], []).append(p)
def resolve(dep):
    parts = dep.split(" "); c = byname[parts[0]]
    if len(parts) > 1: c = [x for x in c if x["version"] == parts[1]] or c
    return c[0]
root = [p for p in pk if p["name"] == "codex-app-server"][0]
seen = {}; st = [root]
while st:
    p = st.pop(); k = (p["name"], p["version"])
    if k in seen: continue
    seen[k] = p
    st += [resolve(d) for d in p.get("dependencies", [])]
LIC = re.compile(r"(?i)^(licen[cs]e|copying|notice|copyright|unlicense|authors|copyrights?)([-_. ].*)?$")
def lic_members(tf, prefix):
    out = []
    for m in tf.getmembers():
        if not m.isfile() or m.size > 400_000: continue
        rel = m.name[len(prefix):] if m.name.startswith(prefix) else m.name
        parts = rel.split("/")
        base = parts[-1]
        skip = any(x.lower() in ("test", "tests", "testdata", "fuzz", "examples", "benches", "doc", "docs") for x in parts[:-1])
        in_lic_dir = len(parts) >= 2 and parts[-2].lower() in ("licenses", "license", "licences")
        # Top-level files plus license files of vendored sources (e.g. openssl/LICENSE.txt).
        if not skip and len(parts) <= 3 and (LIC.match(base) or in_lic_dir):
            out.append((rel, tf.extractfile(m).read().decode("utf-8", "replace")))
    return out
def fetch(p):
    name, ver = p["name"], p["version"]
    url = f"https://static.crates.io/crates/{name}/{name}-{ver}.crate"
    data = urllib.request.urlopen(url, timeout=60).read()
    if hashlib.sha256(data).hexdigest() != p.get("checksum"):
        raise RuntimeError(f"checksum mismatch {name} {ver}")
    tf = tarfile.open(fileobj=io.BytesIO(data), mode="r:gz")
    prefix = f"{name}-{ver}/"
    manifest = tomllib.loads(tf.extractfile(prefix + "Cargo.toml").read().decode())
    pkg = manifest.get("package", {})
    return {"name": name, "version": ver, "license": pkg.get("license") or (f"see {pkg.get('license-file')}" if pkg.get("license-file") else "UNKNOWN"),
            "authors": pkg.get("authors", []), "repository": pkg.get("repository", ""), "files": lic_members(tf, prefix), "source": "crates.io"}
reg = [p for p in seen.values() if p.get("source", "").startswith("registry")]
results = {}; errors = []
with cf.ThreadPoolExecutor(12) as ex:
    futs = {ex.submit(fetch, p): p for p in reg}
    for f in cf.as_completed(futs):
        p = futs[f]
        try: results[(p["name"], p["version"])] = f.result()
        except Exception as e: errors.append(f"{p['name']} {p['version']}: {e}")
json.dump({"registry": [results[k] for k in sorted(results)],
           "git": [{"name": p["name"], "version": p["version"], "source": p["source"]} for p in seen.values() if p.get("source", "").startswith("git")],
           "path": sorted(p["name"] for p in seen.values() if not p.get("source"))},
          open(f"{W}/collected.json", "w"))
print(len(results), "registry crates collected;", len(errors), "errors")
for e in errors[:20]: print("ERR", e)
