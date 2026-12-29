"""Read and answer the app's "Issues and ideas" list over USB.

  python tools/issues.py                              list them
  python tools/issues.py mark ID fixed "Try it now"   status: open, fixed, added, or any short text
"""
import json, os, shutil, subprocess, sys

ADB = shutil.which("adb") or os.path.expandvars(r"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe")
APP, FILE = "home.pocketprinter", "files/issues.json"
sys.stdout.reconfigure(encoding="utf-8")


def adb(command, data=None):
    r = subprocess.run([ADB, "shell", command], input=data, capture_output=True)
    if r.returncode:
        sys.exit("adb: " + (r.stderr or r.stdout).decode(errors="replace").strip())
    return r.stdout


def read():
    raw = adb(f"run-as {APP} sh -c 'if [ -f {FILE} ]; then cat {FILE}; else echo []; fi'")
    return json.loads(raw.decode("utf-8"))


issues = read()
if len(sys.argv) == 1:
    for i in issues:
        print(f"[{i['id']}] {i['kind']} ({i['status']}) {i['date']} v{i['version']}\n  {i['text']}")
        if i["error"]: print("  last error:", i["error"])
        if i["reply"]: print("  reply:", i["reply"])
    print(len(issues), "in total,", sum(i["status"] == "open" for i in issues), "open")
elif sys.argv[1] == "mark" and len(sys.argv) in (4, 5):
    hit = [i for i in issues if str(i["id"]) == sys.argv[2]]
    if not hit: sys.exit("no issue with that id")
    hit[0]["status"] = sys.argv[3]
    if len(sys.argv) == 5: hit[0]["reply"] = sys.argv[4]
    new = json.dumps(issues, ensure_ascii=False, indent=1).encode("utf-8")
    adb(f"run-as {APP} sh -c 'cat > {FILE}.new && mv {FILE}.new {FILE}'", new)
    print("saved" if read() == issues else "NOT saved, check the phone")
else:
    sys.exit(__doc__)
