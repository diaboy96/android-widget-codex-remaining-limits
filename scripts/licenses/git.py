import json, re, sys, urllib.request
W = sys.argv[1]
data = json.load(open(f"{W}/collected.json"))
LIC = re.compile(r"(?i)^(licen[cs]e|copying|notice|copyright|unlicense)([-_. ].*)?$")
repos = {}
for g in data["git"]:
    url, rev = g["source"].split("#")[0].replace("git+", "").split("?rev=")
    repos.setdefault((url.removesuffix(".git"), rev), []).append(f'{g["name"]} {g["version"]}')
out = []
for (url, rev), crates in sorted(repos.items()):
    owner_repo = url.split("github.com/")[1]
    listing = json.load(urllib.request.urlopen(f"https://api.github.com/repos/{owner_repo}/contents/?ref={rev}", timeout=60))
    files = []
    for e in listing:
        if e["type"] == "file" and LIC.match(e["name"]):
            txt = urllib.request.urlopen(f"https://raw.githubusercontent.com/{owner_repo}/{rev}/{e['name']}", timeout=60).read().decode("utf-8", "replace")
            files.append((e["name"], txt))
    out.append({"repo": url, "rev": rev, "crates": crates, "files": files})
    print(owner_repo, rev[:10], [f[0] for f in files], crates)
data["git_files"] = out
json.dump(data, open(f"{W}/collected.json", "w"))
