import json, sys, importlib.util
W = sys.argv[1]
src = open(f"{W}/tools/gen.py").read().split("reg = [p for p")[0]
ns = {}; sys.argv = ["x", W]; exec(src, ns)
data = json.load(open(f"{W}/collected.json"))
have = {(r["name"], r["version"]) for r in data["registry"]}
missing = [p for p in ns["seen"].values() if p.get("source","").startswith("registry") and (p["name"], p["version"]) not in have]
for p in missing:
    for attempt in range(4):
        try:
            data["registry"].append(ns["fetch"](p)); print("ok", p["name"]); break
        except Exception as e: print("retry", p["name"], e)
data["registry"].sort(key=lambda r: (r["name"], r["version"]))
json.dump(data, open(f"{W}/collected.json", "w"))
print(len(data["registry"]), "registry crates total")
