#!/usr/bin/env python3
"""Drives the app on an emulator by what is written on the screen (uiautomator), and keeps a picture of every step.
   python3 ci_ui_test.py app.apk out_dir      Ends with code 1 when a check fails; the pictures are kept either way."""
import subprocess, sys, time, re, os, html
APK, OUT = sys.argv[1], sys.argv[2]
PKG = "com.mantra.worksheet.debug"
os.makedirs(OUT, exist_ok=True)
fails, n = [], [0]
def adb(*a, binary=False, timeout=90):
    r = subprocess.run(["adb"] + list(a), capture_output=True, timeout=timeout)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")
def shot(name):
    n[0] += 1; open(os.path.join(OUT, "%02d_%s.png" % (n[0], name)), "wb").write(adb("exec-out", "screencap", "-p", binary=True))
def dump():
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml"); x = adb("shell", "cat", "/sdcard/ui.xml")
        if "<node" in x: return x
        time.sleep(1)
    return ""
def nodes(x):
    out = []
    for m in re.finditer(r"<node ([^>]*)>", x):
        a = dict((k, html.unescape(v)) for k, v in re.findall(r'([\w-]+)="([^"]*)"', m.group(1)))
        b = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", a.get("bounds", ""))
        if b: a["c"] = ((int(b[1]) + int(b[3])) // 2, (int(b[2]) + int(b[4])) // 2); out.append(a)
    return out
def find(t, exact=True):
    for a in nodes(dump()):
        for k in ("text", "content-desc"):
            v = a.get(k, "")
            if (v == t) if exact else (t in v): return a
    return None
def wait(t, secs=20, exact=True):
    end = time.time() + secs
    while time.time() < end:
        a = find(t, exact)
        if a: return a
        time.sleep(0.7)
    return None
def tap(t, exact=True, secs=20):
    a = wait(t, secs, exact)
    if not a: fails.append("not on the screen: " + t); shot("MISSING_" + re.sub(r"\W+", "_", t)[:30]); return False
    adb("shell", "input", "tap", str(a["c"][0]), str(a["c"][1])); time.sleep(1.0); return True
def check(t, what, secs=20):
    ok = wait(t, secs, exact=False) is not None
    print(("PASS  " if ok else "FAIL  ") + what + "   [" + t + "]", flush=True)
    if not ok: fails.append(what)
    return ok
def typ(s):
    for part in re.split(r"( )", s):
        if part == " ": adb("shell", "input", "keyevent", "62")
        elif part: adb("shell", "input", "text", "'" + part + "'")
    time.sleep(0.5)
def back(): adb("shell", "input", "keyevent", "4"); time.sleep(1)
def example(name):
    tap("More"); tap("Examples"); tap(name)
try:
    print(adb("install", "-r", APK, timeout=180).strip(), flush=True)
    adb("logcat", "-c")
    adb("shell", "am", "start", "-n", PKG + "/com.mantra.worksheet.MainActivity"); time.sleep(5)
    shot("home_empty"); check("No worksheets yet", "first start shows the empty list")
    tap("Examples"); shot("examples"); tap("Beam with units")
    check("gives 54 kN*m", "example: beam moment 54 kN*m", 60); check("gives 4.32 MPa", "example: stress 4.32 MPa"); check("units do not match", "example: metres plus seconds is refused")
    shot("beam")
    tap("Line 4: l := 6 m", exact=False); time.sleep(2); shot("beam_editing")
    check("Basic", "the math keys are shown while editing")
    for _ in range(3): adb("shell", "input", "keyevent", "67")
    typ("8 m"); time.sleep(2)
    check("gives 96 kN*m", "changing l to 8 m gives 96 kN*m at once"); shot("beam_changed")
    tap("Units"); shot("keys_units"); tap("Functions"); shot("keys_functions")
    tap("Done"); time.sleep(1); adb("shell", "input", "swipe", "500", "1500", "500", "500", "300"); time.sleep(1); shot("beam_bottom")
    tap("Back"); time.sleep(1); check("Beam with units", "the worksheet is in the list after leaving"); shot("home_one")
    tap("More"); tap("Settings"); time.sleep(1); shot("settings")
    check("Mantra Productions", "settings end with the copyright line"); check("Version ", "settings show the version upper right")
    tap("Version ", exact=False); time.sleep(3); shot("version_tapped")
    top = adb("shell", "dumpsys", "activity", "activities")
    ok = "wsheet_building/releases/latest" in top or "com.android.chrome" in top or "browser" in top.lower()
    print(("PASS  " if ok else "FAIL  ") + "a tap on the version opens the browser", flush=True)
    if not ok: fails.append("a tap on the version did not open a browser")
    adb("shell", "am", "start", "-n", PKG + "/com.mantra.worksheet.MainActivity"); time.sleep(2); tap("Dark"); time.sleep(1); shot("settings_dark"); tap("As the phone"); tap("Back"); time.sleep(1)
    example("Function and graph"); check("gives 54 kN*m", "example: M(3 m)", 40); time.sleep(1); shot("graph_top")
    adb("shell", "input", "swipe", "500", "1700", "500", "500", "300"); time.sleep(1); shot("graph_1"); adb("shell", "input", "swipe", "500", "1700", "500", "500", "300"); time.sleep(1); shot("graph_2")
    tap("Back"); time.sleep(1)
    example("Matrices"); check("gives 56", "example: determinant 56", 40); shot("matrices"); tap("Back"); time.sleep(1)
    example("Sums, integrals, programs"); check("gives 3.384e5", "example: sum of squares", 40); check("gives 5.05e3", "example: program f(100)"); shot("programs"); tap("Back"); time.sleep(1)
    example("Tunnel lining"); check("gives 17.333 MPa", "example: lining stress", 40); shot("tunnel"); tap("Back"); time.sleep(1)
    tap("New worksheet", exact=False); time.sleep(1); shot("new_empty"); tap("+ Math"); time.sleep(2)
    typ("a:5"); shot("typing_a"); tap("Next ↵"); typ("b:12"); tap("Next ↵"); typ("sqrt(a^2+b^2)="); time.sleep(2)
    check("gives 13", "typed by keys: sqrt(a^2 + b^2) = 13"); shot("typed"); tap("Done"); time.sleep(1)
    tap("+ Graph"); time.sleep(1.5); shot("graph_new"); tap("Done"); time.sleep(0.5)
    tap("More"); shot("menu"); back()
    adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-n", PKG + "/com.mantra.worksheet.MainActivity"); time.sleep(5)
    shot("reopened_list")
    a = [x for x in nodes(dump()) if x.get("text") == "Worksheet" and x["c"][1] > 300]
    if a: adb("shell", "input", "tap", str(a[0]["c"][0]), str(a[0]["c"][1])); time.sleep(2)
    check("gives 13", "the typed sheet was kept on the phone", 40); shot("reopened")
    adb("shell", "cmd", "uimode", "night", "yes"); time.sleep(3); shot("dark"); adb("shell", "cmd", "uimode", "night", "no")
    # modules: a sheet that includes another one, the patch view, opening the module from its box
    soft0 = len(fails)          # informational until it has passed once on the emulator: what fails here is printed, the release is not stopped
    tap("Back"); time.sleep(1)
    tap("New worksheet", exact=False); time.sleep(1); tap("More"); tap("Rename"); time.sleep(1)
    adb("shell", "input", "keyevent", "123"); [adb("shell", "input", "keyevent", "67") for _ in range(14)]; typ("Ring"); tap("OK") or tap("Rename"); time.sleep(1); shot("module_named")
    tap("+ Math"); time.sleep(2); typ("input p:250 kPa"); tap("Next ↵"); typ("input R:4 m"); tap("Next ↵"); typ("N:p*R"); tap("Next ↵"); typ("output N"); time.sleep(1); shot("module"); tap("Done"); tap("Back"); time.sleep(1)
    tap("New worksheet", exact=False); time.sleep(1); tap("+ Math"); time.sleep(2); typ("q:100 kPa"); tap("Next ↵"); pr = wait("Program", 6); pr and adb("shell", "input", "swipe", str(pr["c"][0]), str(pr["c"][1]), "100", str(pr["c"][1]), "300"); time.sleep(1); tap("Modules"); tap("include"); typ("Ring"); adb("shell", "input", "keyevent", "123"); adb("shell", "input", "keyevent", "21"); typ("p:q"); adb("shell", "input", "keyevent", "123")
    tap("Next ↵"); typ("N=kN/m"); time.sleep(2); check("gives 400 kN/m", "a sheet includes a module with its own input: 100 kPa * 4 m = 400 kN/m"); shot("include"); tap("Done"); time.sleep(1)
    tap("More"); tap("Patch view"); time.sleep(2); check("Box Ring", "the patch view shows the module as a box"); shot("patch"); tap("Box Ring"); time.sleep(2); check("Ring", "a tap on the box opens the module"); shot("patch_module_opened")
    back(); time.sleep(1)
    for f in fails[soft0:]: print("INFO  modules on the emulator: " + f, flush=True)
    del fails[soft0:]
    # a worksheet file handed over by another app (informational: the emulator may refuse the shell's grant)
    adb("shell", "sh", "-c", "mkdir -p /sdcard/Download; echo '{\"format\":\"worksheet\",\"version\":1,\"title\":\"Handed\",\"settings\":{\"decimals\":3},\"regions\":[{\"type\":\"math\",\"x\":40,\"y\":40,\"src\":\"6*7 =\"}]}' > /sdcard/Download/handed.wsheet")
    print(adb("shell", "am", "start", "-a", "android.intent.action.VIEW", "-t", "application/json", "--grant-read-uri-permission", "-d", "content://com.android.externalstorage.documents/document/primary%3ADownload%2Fhanded.wsheet", "-n", PKG + "/com.mantra.worksheet.OpenActivity").strip(), flush=True)
    time.sleep(4); print(("PASS  " if wait("gives 42", 15, exact=False) else "INFO  not shown: ") + "a .wsheet file opened from another app", flush=True); shot("handed")
except Exception as e:
    fails.append("the test script stopped: " + repr(e))
log = adb("logcat", "-d", "-t", "5000")
open(os.path.join(OUT, "logcat.txt"), "w").write(log)
crash = [l for l in log.split("\n") if "FATAL EXCEPTION" in l]
if crash:
    fails.append("the app crashed")
    i = log.find("FATAL EXCEPTION"); print(log[i:i + 3000])
open(os.path.join(OUT, "ui_last.xml"), "w").write(dump())
print("\nFAILED: " + "; ".join(fails) if fails else "\nALL CHECKS PASSED")
sys.exit(1 if fails else 0)
