#!/usr/bin/env python3
"""Tries the built Enlace with real touches on the simulated Android. The PC is a second service whose programs are stand-ins:
nothing here can turn off, lock or restart the real one."""
import os, re, shutil, signal, struct, subprocess, sys, threading, time
import xml.etree.ElementTree as ET
from pathlib import Path

S = Path("/tmp/claude-1000/s/620898779151/scratchpad"); T = S / "live"; REPO = Path.home() / "projects/enlace"
A = str(Path.home() / ".cache/enlace-emulator/sdk/platform-tools/adb"); P = "com.enlace.app"
ENV = os.environ | {"PATH": f"{T}/bin:{os.environ['PATH']}", "XDG_STATE_HOME": f"{T}/state", "XDG_CONFIG_HOME": f"{T}/config",
                    "ENLACE_DOWNLOADS": f"{T}/downloads", "DBUS_SYSTEM_BUS_ADDRESS": "unix:path=/nonexistent",
                    "DBUS_SESSION_BUS_ADDRESS": "unix:path=/nonexistent"}
bad = []

def sh(command, timeout=25): return subprocess.run([A, "shell", command], capture_output=True, text=True, timeout=timeout).stdout
def check(what, fine, detail=""):
    print(("  ok    " if fine else "  FAIL  ") + what + (f"  [{detail}]" if detail != "" and (not fine or detail) else ""), flush=True)
    if not fine: bad.append(what); shot("fail-" + re.sub(r"\W+", "-", what)[:40])
def shot(name): (S / "emu" / f"{name}.png").write_bytes(subprocess.run([A, "exec-out", "screencap", "-p"], capture_output=True).stdout)

class Finger:
    """Writes to the touch screen itself: no program to start for each touch, so they can be as quick as a person's."""
    def __init__(self):
        node = None
        for line in sh("getevent -lp 2>/dev/null").splitlines():
            if m := re.match(r"add device \d+: (\S+)", line): last = m[1]
            if '"virtio_input_multi_touch_1"' in line: node = last
        self.pipe = subprocess.Popen([A, "exec-in", f"cat > {node}"], stdin=subprocess.PIPE); self.id = 100
    def _send(self, *events):
        self.pipe.stdin.write(b"".join(struct.pack("<qqHHi", 0, 0, *e) for e in (*events, (0, 0, 0)))); self.pipe.stdin.flush()
    def _at(self, x, y): return (3, 0x35, round(x * 32767 / 1080)), (3, 0x36, round(y * 32767 / 2400))
    def down(self, x, y): self.id += 1; self._send((3, 0x2f, 0), (3, 0x39, self.id), *self._at(x, y), (3, 0x3a, 0x400), (3, 0x30, 0x500), (3, 0x31, 0x500))
    def move(self, x, y): self._send((3, 0x2f, 0), *self._at(x, y))
    def up(self): self._send((3, 0x2f, 0), (3, 0x3a, 0), (3, 0x39, -1))
    def tap(self, x, y, times=1, gap=0.1):
        for i in range(times):
            if i: time.sleep(gap)
            self.down(x, y); time.sleep(0.03); self.up()
    def drag(self, x0, y0, x1, y1, seconds=0.3):
        self.down(x0, y0)
        for i in range(1, 13): time.sleep(seconds / 12); self.move(x0 + (x1 - x0) * i / 12, y0 + (y1 - y0) * i / 12)
        self.up()

class PC:
    proc = None
    def on(self):
        for tool in ("systemctl", "loginctl", "pactl", "pw-cat", "playerctl"):
            assert shutil.which(tool, path=ENV["PATH"]) == f"{T}/bin/{tool}", tool
        self.silent(False)
        self.proc = subprocess.Popen([str(Path.home() / ".local/bin/enlace"), "serve", "--port", "47812"], env=ENV, stdout=open(T / "server.log", "a"), stderr=subprocess.STDOUT)
        time.sleep(0.8)
    def off(self, silent=True):
        """Killed; [silent], nothing answers at its address either, like a PC without power."""
        if silent: self.silent(True)
        if self.proc: self.proc.terminate(); self.proc.wait(); self.proc = None
    def silent(self, yes):
        rule = "OUTPUT -d 10.0.2.2/32 -p tcp -m tcp --dport 47812 -j DROP"
        sh(f"iptables -D {rule} 2>/dev/null" if not yes else f"iptables -I OUTPUT 1 {rule[7:]}")
    asked = property(lambda self: [l for l in (T / "asked").read_text().splitlines() if "show-user" not in l] if (T / "asked").exists() else [])
    def forget(self): (T / "asked").unlink(missing_ok=True)
    mics = property(lambda self: len(list((T / "mics").iterdir())))

def nodes():
    for _ in range(5):
        out = sh("uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1; cat /data/local/tmp/ui.xml; rm -f /data/local/tmp/ui.xml")
        if "<hierarchy" in out:
            return [((n.get("text") or n.get("content-desc")), *map(int, re.findall(r"\d+", n.get("bounds")))) for n in ET.fromstring(out[out.index("<"):]).iter("node") if n.get("text") or n.get("content-desc")]
    return []
def texts(): return [n[0] for n in nodes()]
def where(label, among=None):
    for text, x0, y0, x1, y1 in among or nodes():
        if text == label: return (x0 + x1) // 2, (y0 + y1) // 2
    return None
def until(condition, seconds, step=0.3):
    start = time.time()
    while time.time() - start < seconds:
        if condition(): return round(time.time() - start, 1)
        time.sleep(step)
    return None
def windows(): return len(re.findall(r"Window #\d+ Window\{\S+ u0 com\.enlace\.app/com\.enlace\.app\.MainActivity\}", sh("dumpsys window windows")))
def sheet(): return windows() > 1
def service(): return "isForeground=true" in sh(f"dumpsys activity services {P}")
def front(): return (re.findall(r"mCurrentFocus=Window\{\S+ u0 ([^}]+)\}", sh("dumpsys window")) or ["?"])[-1]
def launch(): sh(f"am start -n {P}/.MainActivity -a android.intent.action.MAIN -c android.intent.category.LAUNCHER > /dev/null")
def stop(): sh(f"am force-stop {P}")
def packets():
    m = re.search(r"^\s*(\d+)\s+\d+\s+DROP\s+udp.*dpt:9\b", sh("iptables -L OUTPUT -v -n -x"), re.M); return int(m[1]) if m else -1
def crashes(): return sh("logcat -d -b crash,main | grep -E 'FATAL EXCEPTION|ANR in|WindowLeaked|am_crash' | head -5").strip()

POWER, MIC = (969, 209), (540, 560)

def calm():
    """Random touches can leave Android in airplane mode or in another size, and then nothing works: back to normal before each part."""
    sh("cmd statusbar collapse; cmd statusbar disable-for-setup false; cmd connectivity airplane-mode disable; cmd notification set_dnd off; settings put system user_rotation 0; wm size reset; wm density reset; input keyevent WAKEUP; wm dismiss-keyguard; input keyevent HOME")
    if until(lambda: "ni{WIFI CONNECTED" in sh("dumpsys connectivity"), 20) is None: sys.exit("the simulated Android has no network: nothing to try")

def setup():
    shutil.rmtree(T, ignore_errors=True)
    for d in ("bin", "state", "config/enlace", "mics"): (T / d).mkdir(parents=True)
    (T / "volume").write_text("0.45"); (T / "default").write_text("other\n"); (T / "events").touch(); (T / "song").write_text("1"); (T / "status").write_text("Playing"); (T / "skips").write_text("b true")
    tools = {
        "pactl": f'''case "$*" in
"list short sources") printf '7\\tother\\tPipeWire\\ts32le\\tIDLE\\n'; [ -n "$(ls {T}/mics)" ] && printf '77\\tenlace-mic\\tPipeWire\\ts16le\\tRUNNING\\n';;
"list short source-outputs") printf '5\\t77\\t1\\tPipeWire\\ts16le\\n';;
get-default-source) [ "$(cat {T}/default)" = enlace-mic ] && [ -z "$(ls {T}/mics)" ] && echo other || cat {T}/default;; set-default-source*) echo "$2" > {T}/default;;
subscribe) exec tail -n0 -F {T}/events 2> /dev/null;; esac; exit 0''',
        "pw-cat": f'''touch {T}/mics/$$; trap 'kill $c 2>/dev/null; rm -f {T}/mics/$$; exit 0' TERM; exec 3<&0; cat <&3 > {T}/audio.raw & c=$!; wait $c; rm -f {T}/mics/$$''',
        "wpctl": f'''case "$1" in get-volume) echo "Volume: $(cat {T}/volume)";; set-volume) echo "$3" > {T}/volume;; esac''',
        "playerctl": f'''if [ "$1" = -a ]; then printf 'p1\\x1fspotify\\x1f%s\\x1fTema %s\\x1fAlguien' "$(cat {T}/status)" "$(cat {T}/song)"; exit; fi
echo "$3" >> {T}/player
case "$3" in next) (sleep 0.15; echo $(( $(cat {T}/song) + 1 )) > {T}/song) > /dev/null 2>&1 &;;
play-pause) (sleep 0.05; [ "$(cat {T}/status)" = Playing ] && echo -n Paused > {T}/status || echo -n Playing > {T}/status) > /dev/null 2>&1 &;; esac''',
        "busctl": f"cat {T}/skips", "notify-send": "exit 0",
        "loginctl": f'echo "loginctl $*" >> {T}/asked', "systemctl": f'echo "systemctl $*" >> {T}/asked',
    }
    for name, script in tools.items(): (T / "bin" / name).write_text(f"#!/usr/bin/env bash\n{script}\n"); (T / "bin" / name).chmod(0o755)
    link = '''from enlace.store import Store
s = Store(); s.ensure_certificate(); t = s.finish_pairing(s.start_pairing(), "emulador", "Emulador"); i = s.identity()
print("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\\n<map>" + "".join(f'<string name="{k}">{v}</string>' for k, v in dict(device_id="emulador", pc_id=i["id"], pc_name="arch", pc_host="10.0.2.2", pc_fp=s.fingerprint(), pc_token=t).items()) + '<int name="pc_port" value="47812" /></map>')'''
    (T / "enlace.xml").write_text(subprocess.run(["uv", "run", "-q", "--project", str(REPO / "pc"), "python", "-c", link], env=ENV, capture_output=True, text=True, check=True).stdout)
    print(subprocess.run([A, "install", "-r", str(REPO / "app/build/outputs/apk/debug/app-debug.apk")], capture_output=True, text=True).stdout.strip().splitlines()[-1])
    for x in ("RECORD_AUDIO", "POST_NOTIFICATIONS", "CAMERA"): sh(f"pm grant {P} android.permission.{x}")
    if packets() < 0: sh("iptables -I OUTPUT 1 -p udp --dport 9 -j DROP")
    relink()
def relink():
    stop(); D = f"/data/data/{P}"; sh(f"mkdir -p {D}/shared_prefs"); subprocess.run([A, "push", str(T / "enlace.xml"), f"{D}/shared_prefs/enlace.xml"], capture_output=True)
    u = sh(f"stat -c %u {D}").strip(); sh(f"chown -R {u}:{u} {D}/shared_prefs; restorecon -R {D}")

def sheets(f, pc):
    launch(); time.sleep(3); f.tap(*POWER); time.sleep(0.9); shot("menu"); seen = nodes()
    check("the menu has its three tiles", all(where(x, seen) for x in ("Bloquear", "Reiniciar", "Apagar")), "")
    off = where("Apagar", seen); handle = where("La compu", seen)
    f.tap(540, 700); time.sleep(0.6); check("closes by touching above it", not sheet()); check("and what was there is not pressed", not service())
    f.tap(*POWER); time.sleep(0.9); f.tap(12, off[1]); time.sleep(0.6); check("closes by touching beside it", not sheet())
    f.tap(*POWER); time.sleep(0.9); f.tap(540, 2390); time.sleep(0.6); check("closes by touching under it", not sheet())
    f.tap(*POWER); time.sleep(0.9); f.drag(540, handle[1], 540, handle[1] + 420, 0.25); time.sleep(0.6); check("closes by pulling it down", not sheet())
    f.tap(*POWER); time.sleep(0.9); f.drag(*off, off[0], off[1] + 60, 0.5); time.sleep(0.6); check("a short pull on a tile leaves it open", sheet()); 
    f.tap(540, handle[1]); time.sleep(0.4); check("a touch on its title leaves it open", sheet())
    sh("input keyevent BACK"); time.sleep(0.5); check("closes by going back", not sheet())
    f.tap(*POWER, times=2, gap=0.09); time.sleep(0.9); check("a double touch on the button opens it, and does not close it", sheet() and windows() == 2, windows())
    f.tap(*off, times=2, gap=0.09); time.sleep(0.8); check("a double touch on Apagar only asks", "¿Apagar la compu?" in texts() and pc.asked == [], pc.asked); shot("ask")
    f.tap(*MIC, times=2, gap=0.12); time.sleep(0.8); check("a double touch outside closes it and does not turn the microphone on", not sheet() and not service()); check("nothing was asked of the PC", pc.asked == [], pc.asked)
    for i in range(12): f.tap(*POWER); time.sleep(0.16); f.tap(540, 700); time.sleep(0.16)
    time.sleep(1); 
    if sheet(): f.tap(540, 700); time.sleep(0.6)
    check("opened and closed in a hurry twelve times", not sheet() and front().endswith("MainActivity") and not service(), front())
    f.tap(*POWER); time.sleep(0.9); f.tap(*where("Bloquear")); time.sleep(0.8); check("Bloquear locks", pc.asked == ["loginctl lock-session"], pc.asked); shot("locked"); pc.forget()
    f.tap(*POWER); time.sleep(0.9); sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1"); time.sleep(2.5); check("turning the screen with it open", front().endswith("MainActivity"), front())
    sh("settings put system user_rotation 0"); time.sleep(2)

def mic(f, pc):
    launch(); time.sleep(3)
    f.tap(*MIC); time.sleep(2.5); check("on", service() and pc.mics == 1, pc.mics); check("the PC uses it", (T / "default").read_text().strip() == "enlace-mic"); shot("mic")
    f.tap(*MIC, times=2, gap=0.1); time.sleep(1.5); check("a double touch turns it off once", not service() and pc.mics == 0, pc.mics); check("the PC gets its own back", (T / "default").read_text().strip() == "other")
    f.tap(*MIC, times=2, gap=0.1); time.sleep(2.5); check("a double touch turns it on once", service() and pc.mics == 1, pc.mics)
    for name, gaps in {"every 0.6 s": [0.6] * 9, "uneven": [0.55, 0.9, 0.6, 1.3, 0.55, 0.7, 0.55, 0.55, 1.1, 0.6]}.items():
        before = service()
        for g in gaps: f.tap(*MIC); time.sleep(g)
        want = before ^ (len(gaps) % 2 == 1); time.sleep(3)
        check(f"{len(gaps)} touches, {name}: app and PC agree", service() == want and pc.mics == int(want), f"wanted {want}, app {service()}, PC {pc.mics}")
        check("and so does the default", (T / "default").read_text().strip() == ("enlace-mic" if want else "other"), (T / "default").read_text().strip())
    if service(): f.tap(*MIC); time.sleep(1.5)
    check("everything off at the end", not service() and pc.mics == 0, pc.mics)

def player(f, pc):
    (T / "status").write_text("Playing"); (T / "song").write_text("1\n"); launch(); time.sleep(3); seen = nodes(); nxt, pause = where("Siguiente", seen), where("Pausar", seen) or where("Pausa", seen); check("next and pause are there", bool(nxt and pause), [t[0] for t in seen] if not (nxt and pause) else "")
    if not nxt or not pause: return
    before = int((T / "song").read_text()); f.tap(*nxt, times=3, gap=0.12); time.sleep(2.2); song = int((T / "song").read_text()); check("three quick touches are three songs", song == before + 3, f"{before} then {song}"); check("and the title is the right one", f"Tema {song}" in texts()); shot("player")
    f.tap(*pause, times=2, gap=0.12); time.sleep(1.2); check("a double touch pauses, once", (T / "status").read_text() == "Paused", (T / "status").read_text())
    (T / "skips").write_text("b false"); time.sleep(5); check("what cannot skip has no button", where("Siguiente") is None); (T / "skips").write_text("b true")
    y = where("Volumen", seen)[1] + 135
    f.drag(300, y, 900, y, 0.15); time.sleep(1.2); v = float((T / "volume").read_text()); check("a flick on the volume ends where the finger did", 0.8 < v < 0.95, v)
    for x in (300, 900, 500, 700, 400): f.tap(x, y); time.sleep(0.07)
    time.sleep(1.5); v = float((T / "volume").read_text()); check("of five quick touches the last one stays", 0.3 < v < 0.42, v); shown = [t for t in texts() if t.endswith("%")]; check("and it is what the screen says", f"{round(v * 100)}\u00a0%" in shown or f"{round(v * 100)} %" in shown, shown)

def power(f, pc):
    launch(); time.sleep(3); f.tap(*MIC); time.sleep(2); check("microphone on before turning off", service())
    f.tap(*POWER); time.sleep(0.9); f.tap(*where("Apagar"), times=9, gap=0.1); time.sleep(0.9); check("nine touches in a row on Apagar only ask", pc.asked == [] and "¿Apagar la compu?" in texts(), pc.asked); f.tap(*where("Apagar"), times=2, gap=0.1); time.sleep(0.7)
    check("turned off once", pc.asked == ["systemctl poweroff"], pc.asked); shot("leaving"); check("the microphone goes off with it", not service()); check("it says so", "Apagando…" in texts())
    pc.off(); took = until(lambda: "Prender la compu" in texts(), 15); check("then it can be turned on", took is not None, f"{took} s"); shot("off")
    n = packets(); dial = where("Prender la compu"); f.tap(dial[0] - 380, dial[1]); f.tap(dial[0] + 380, dial[1]); time.sleep(0.6); check("beside the button, where the microphone was, nothing happens", not sheet() and packets() == n)
    for times in (1, 2, 3, 5): f.tap(*dial, times=times, gap=0.1); time.sleep(0.9); check(f"touched {times} times it asks, and sends nothing", "¿Prender la compu?" in texts() and packets() == n, packets() - n); shot("ask-on"); f.tap(540, 300); time.sleep(0.8); check("and a touch elsewhere closes it", not sheet() and "Prendiendo…" not in texts() and packets() == n, packets() - n)
    f.tap(*dial); time.sleep(0.9); f.tap(*where("Cancelar")); time.sleep(1.2); check("Cancelar leaves it off", not sheet() and packets() == n and "Prendiendo…" not in texts())
    f.tap(*dial); time.sleep(0.9); f.tap(*where("Prender"), times=2, gap=0.1); time.sleep(0.7); first = packets() - n; check("Prender sends the signal", first >= 1, first); check("and says it is at it", "Prendiendo…" in texts()); shot("waking")
    time.sleep(9); more = packets() - n; check("again and again", more >= 3 * first, f"{first} then {more}")
    pc.forget(); pc.on(); took = until(lambda: "conectada" in texts(), 20); check("back on its own", took is not None, f"{took} s"); shot("back")
    time.sleep(4.5); n = packets(); time.sleep(5); check("and no more signals", packets() == n, packets() - n)

def restart(f, pc):
    launch(); time.sleep(3); f.tap(*POWER); time.sleep(0.9); f.tap(*where("Reiniciar")); time.sleep(0.9); f.tap(*where("Reiniciar")); time.sleep(0.7)
    check("restarted", pc.asked == ["systemctl reboot"], pc.asked); check("it says so", "Reiniciando…" in texts()); pc.off(); time.sleep(9); seen = texts(); check("still says it while it is away", "Reiniciando…" in seen, seen[:4]); pc.forget(); pc.on()
    took = until(lambda: "conectada" in texts(), 20); check("back on its own", took is not None, f"{took} s")
    # The link dies between opening the question and answering it: the PC must be told all the same.
    f.tap(*POWER); time.sleep(0.9); f.tap(*where("Apagar")); time.sleep(0.9); yes = where("Apagar"); pc.off(silent=False); pc.on(); f.tap(*yes); time.sleep(1.5); check("a link that had died does not lose the order", pc.asked == ["systemctl poweroff"], pc.asked); pc.forget()
    # It said yes and stays on: not for ever "Apagando…".
    time.sleep(6); check("it waits for one that takes long", "Apagando…" in texts()); took = until(lambda: "conectada" in texts(), 65, 1); check("and gives up on one that does not go", took is not None, f"{took} s")
    # Gone just before the answer.
    f.tap(*POWER); time.sleep(0.9); f.tap(*where("Apagar")); time.sleep(0.9); yes = where("Apagar"); pc.off(silent=False); f.tap(*yes); took = until(lambda: "Prender la compu" in texts(), 15); check("one that was gone already is shown off", took is not None, f"{took} s"); pc.on()

def outside(f, pc):
    HOME = "input keyevent HOME"; MICSTART = f"am start -f 0x10000000 -n {P}/.modules.mic.MicStartActivity > /dev/null"
    stop(); sh(HOME); time.sleep(1); sh(MICSTART); time.sleep(3); check("microphone from the home screen", service() and pc.mics == 1); check("without opening the app", P not in front(), front())
    launch(); time.sleep(2); sh(f"am start -f 0x10000000 -n {P}/.MainActivity > /dev/null"); time.sleep(1); n = len(set(re.findall(r"Hist +#\d+: ActivityRecord\{(\S+) u0 com\.enlace\.app/\.MainActivity", sh("dumpsys activity activities")))); check("the notification does not open the app twice", n == 1, n)
    sh(HOME); time.sleep(1); sh(MICSTART); time.sleep(1.5); check("and off from the same place", not service() and pc.mics == 0, pc.mics)
    tile = f"{P}/.modules.mic.MicTile"; sh(f"cmd statusbar add-tile {tile}"); sh("cmd statusbar expand-settings"); time.sleep(1.5); sh(f"cmd statusbar click-tile {tile}"); time.sleep(3.5); check("on from the tile", service() and pc.mics == 1); sh("cmd statusbar expand-settings"); time.sleep(1); sh(f"cmd statusbar click-tile {tile}"); time.sleep(1.5); check("off from the tile", not service() and pc.mics == 0); sh("cmd statusbar collapse")
    for step in (1, 5, 2, 4, 3): subprocess.Popen([A, "shell", f"am broadcast -n {P}/.modules.actions.ActionsWidget -a com.enlace.app.widget.SET --es what sound --ei step {step} > /dev/null"]); time.sleep(0.12)
    time.sleep(3); v = float((T / "volume").read_text()); check("of five quick touches on the widget the last one stays", v == 0.6, v)
    pc.silent(True); sh(HOME); time.sleep(0.7); sh(MICSTART); time.sleep(0.6); sh(MICSTART); time.sleep(6); check("cancelled while it looked for the PC: the app does not open", P not in front() and not service(), front())
    pc.off(); time.sleep(0.3); sh(HOME); time.sleep(0.7); sh(MICSTART); took = until(lambda: "MainActivity" in front(), 12); check("with the PC off the microphone opens the app", took is not None, f"{took} s"); check("nothing stays on", not service()); took = until(lambda: "Prender la compu" in texts(), 10); check("where it can be turned on", took is not None, f"{took} s"); shot("mic-no-pc"); pc.on()

def tablet(f, pc):
    """The same on a wide screen: two columns, the sheet in the middle. Here the touches are Android's own, slower."""
    tap = lambda x, y: sh(f"input tap {x} {y}")
    try:
        sh("settings put system accelerometer_rotation 0; settings put system user_rotation 0; wm size 2304x1440; wm density 320"); time.sleep(2); stop(); launch(); time.sleep(3.5); seen = nodes(); power = where("Apagar o bloquear la compu", seen); check("the button is there", power is not None)
        tap(*power); time.sleep(0.9); shot("tablet-menu"); off = where("Apagar"); check("the menu opens", off is not None)
        for name, at in {"left": (200, 700), "right": (2200, 700), "above": (1150, 60), "under": (1150, 1250)}.items():
            if not sheet(): tap(*power); time.sleep(0.9)
            tap(*at); time.sleep(0.6); check(f"closes by touching at the {name}", not sheet())
        check("the microphone was not touched", not service() and pc.mics == 0); tap(*power); time.sleep(0.9); tap(*off); time.sleep(0.9); shot("tablet-ask"); check("it asks", "¿Apagar la compu?" in texts()); tap(200, 1300); time.sleep(0.6); check("and that closes too", not sheet() and pc.asked == [], pc.asked)
    finally: stop(); sh("wm size reset; wm density reset"); time.sleep(1)

def comeback(f, pc):
    """Turned on from the app, which is then left and opened again."""
    pc.off(); launch(); took = until(lambda: "Prender la compu" in texts(), 12); check("off is noticed", took is not None, f"{took} s"); f.tap(*where("Prender la compu")); time.sleep(0.9); f.tap(*where("Prender")); time.sleep(1); n = packets(); sh("input keyevent HOME"); time.sleep(9); check("the signal goes on with the app closed", packets() > n, packets() - n)
    launch(); time.sleep(3); check("and it still says so on coming back", "Prendiendo…" in texts()); time.sleep(12); pc.on(); took = until(lambda: "conectada" in texts(), 20); check("it notices at once that it is on", took is not None and took < 9, f"{took} s")

def light(f, pc):
    """The light against a pretend bulb on this PC (the one of the app's own tests), which keeps what it was told."""
    import glob, json
    G = str(S / "tc/gradle-home/caches/modules-2/files-2.1"); B = str(REPO / "app/build/tmp/kotlin-classes")
    cp = ":".join([f"{B}/debugUnitTest", f"{B}/debug", glob.glob(f"{G}/org.json/json/20240303/*/json-20240303.jar")[0], glob.glob(f"{G}/org.jetbrains.kotlin/kotlin-stdlib/1.9.24/*/kotlin-stdlib-1.9.24.jar")[0]])
    dps = json.dumps({"20": True, "21": "white", "22": 600, "23": 800}).replace('"', '\\"')
    bulb = subprocess.Popen([str(S / "tc/jdk/bin/jshell"), "--class-path", cp, "-s", "-"], stdin=subprocess.PIPE, stdout=open(T / "bulb.log", "w"), stderr=subprocess.STDOUT, text=True, start_new_session=True)
    bulb.stdin.write(f'var b = new com.enlace.app.FakeBulb("0123456789abcdef".getBytes(), 6668, "{dps}"); int seen = 0; while (true) {{ for (; seen < b.getWritten().size(); seen++) System.out.println(b.getWritten().get(seen)); Thread.sleep(40); }}\n'); bulb.stdin.flush()
    told = lambda: [json.loads(l)["data"]["dps"] for l in (T / "bulb.log").read_text().splitlines() if l.startswith("{")]
    rule = "OUTPUT -d 10.0.2.2/32 -p tcp -m tcp --dport 6668 -j ACCEPT"; sh(f"iptables -I OUTPUT 1 {rule[7:]}"); (T / "enlace.xml").write_text((T / "enlace.xml").read_text().replace("</map>", '<string name="lamp_direct">{&quot;id&quot;:&quot;b&quot;,&quot;key&quot;:&quot;0123456789abcdef&quot;,&quot;ip&quot;:&quot;10.0.2.2&quot;,&quot;version&quot;:3.5}</string></map>') if "lamp_direct" not in (T / "enlace.xml").read_text() else (T / "enlace.xml").read_text())
    try:
        relink(); time.sleep(2); launch(); time.sleep(3.5); seen = nodes(); shown = [t[0] for t in seen]; check("the light says its level", "60\u00a0%" in shown or "60 %" in shown, [t for t in shown if "%" in t or "esponde" in t])
        at = {k: where(k, seen) for k in ("Noche", "Cálida", "Estudio")}; y = where("Luz", seen)[1] + 135
        for k, gap in (("Noche", .09), ("Cálida", .12), ("Estudio", .08), ("Noche", .1), ("Estudio", 0)): f.tap(*at[k]); time.sleep(gap)
        time.sleep(1.6); last = told()[-1]; check("five scenes in half a second: the last one stays", last.get("22") == 1000 and last.get("23") == 800, last); check("and it is what the screen says", any(t in texts() for t in ("100\u00a0%", "100 %"))); shot("light")
        f.drag(300, y, 850, y, 0.12); time.sleep(1.2); last = told()[-1]; check("a flick on its bar ends where the finger did", 780 <= last.get("22", 0) <= 900, last)
        n = len(told()); f.tap(120, y, times=2, gap=0.1); time.sleep(1.2); check("a double touch on its icon turns it off, once", told()[n:] == [{"20": False}], told()[n:]); f.tap(120, y); time.sleep(1.2); check("and another turns it on", told()[-1].get("20") is True, told()[-1])
        for _ in range(4): f.drag(300, y, 800, y, 0.1); sh("input keyevent BACK"); launch(); time.sleep(0.4)
        time.sleep(1.5); check("closed four times in the middle of a drag", not crashes(), crashes())
        pc.off(); time.sleep(2); f.tap(*at["Noche"]) if where("Noche") == at["Noche"] else f.tap(*where("Noche")); time.sleep(1.5); last = told()[-1]; check("with the PC off it works the same", last.get("22") == 150 and last.get("23") == 0, last); shot("light-no-pc")
        sh("input keyevent HOME"); time.sleep(1.5); tile = f"{P}/.modules.lamp.LampTile"; sh(f"cmd statusbar add-tile {tile}"); sh("cmd statusbar expand-settings"); time.sleep(2); n = len(told()); sh(f"cmd statusbar click-tile {tile}"); time.sleep(0.6); sh(f"cmd statusbar click-tile {tile}"); time.sleep(2); check("its tile, twice in a row: off and on", [w.get("20") for w in told()[n:]] == [False, True], told()[n:]); sh("cmd statusbar collapse")
        n = len(told())
        for step in (1, 5, 2, 4, 3): subprocess.Popen([A, "shell", f"am broadcast -n {P}/.modules.actions.ActionsWidget -a com.enlace.app.widget.SET --es what light --ei step {step} > /dev/null"]); time.sleep(0.1)
        time.sleep(2.5); check("five quick touches on its widget: the last one stays", told()[-1].get("22") == 600, told()[n:])
    finally: os.killpg(bulb.pid, signal.SIGKILL); sh(f"iptables -D {rule}")

def hurry(f, pc):
    """The microphone touched, and the app left at that very moment."""
    for wait in (0, .02, .05, .1, .2, .4):
        launch(); time.sleep(1.6); home = subprocess.Popen([A, "shell", f"sleep {wait}; input keyevent HOME"]); time.sleep(0.12); f.tap(*MIC); home.wait(); time.sleep(2.6)
        check(f"left about {round(wait * 1000)} ms later: no crash, app and PC agree", not crashes() and service() == (pc.mics == 1), f"app {service()}, PC {pc.mics}")
        if service(): sh(f"am start -f 0x10000000 -n {P}/.modules.mic.MicStartActivity > /dev/null"); time.sleep(1.2)
    check("all off at the end", not service() and pc.mics == 0, pc.mics)

def alone(f, pc):
    """The PC comes on by itself while the app is asking whether to turn it on, or he leaves the app in the middle of it."""
    pc.off(); launch(); until(lambda: "Prender la compu" in texts(), 12); n = packets(); f.tap(*where("Prender la compu")); time.sleep(0.9); yes = where("Prender"); pc.on(); time.sleep(9); check("the question is still there", sheet())
    f.tap(*yes); time.sleep(1.2); check("answered late, it sends nothing", packets() == n, packets() - n); took = until(lambda: "conectada" in texts(), 25); check("and the screen is the one of a PC that is on", took is not None and "Prendiendo…" not in texts(), f"{took} s"); shot("alone")
    pc.off(); stop(); launch(); until(lambda: "Prender la compu" in texts(), 12); n = packets(); f.tap(*where("Prender la compu")); time.sleep(0.9); yes = where("Prender"); sh("input keyevent SLEEP"); time.sleep(0.8); sh("input keyevent WAKEUP; wm dismiss-keyguard"); time.sleep(0.5); f.tap(*yes); time.sleep(1.5)
    check("the screen went off and on with the question open: Prender still turns it on", packets() > n, packets() - n); took = until(lambda: "Prendiendo…" in texts(), 8); check("and says so", took is not None, f"{took} s"); pc.on()

def monkey(f, pc, seed):
    """Thousands of touches without looking, with the PC coming and going meanwhile."""
    relink(); launch(); time.sleep(2.5); going = True; sh("cmd statusbar disable-for-setup true")  # not Android's own switches
    def comings():
        while going:
            time.sleep(2.5)
            if any("poweroff" in a or "reboot" in a for a in pc.asked) or time.time() % 4 < 1: pc.forget(); pc.off(silent=time.time() % 2 < 1); time.sleep(3); pc.on()
    t = threading.Thread(target=comings); t.start()
    out = sh(f"monkey -p {P} -s {seed} --throttle 25 --pct-touch 72 --pct-motion 16 --pct-rotation 4 --pct-appswitch 4 --pct-majornav 4 --pct-nav 0 --pct-trackball 0 --pct-syskeys 0 --pct-anyevent 0 --pct-flip 0 --pct-pinchzoom 0 4000", timeout=170); going = False; t.join()
    check(f"4000 quick random touches (seed {seed})", "Events injected: 4000" in out and "CRASH" not in out and "NOT RESPONDING" not in out, (out.strip().splitlines() or ["no output"])[-1]); print("        asked of the PC meanwhile:", len(pc.asked), flush=True)
    calm()

if __name__ == "__main__":
    part = sys.argv[1]; start = time.time()
    if part == "setup": setup(); sys.exit()
    calm(); sh("logcat -c -b all"); pc = PC(); pc.forget(); pc.on(); f = Finger()
    try: globals()[part](f, pc, *sys.argv[2:])
    finally:
        pc.off(silent=False); pc.silent(False); f.pipe.terminate()
    check("no crash", not crashes(), crashes()); log = (T / "server.log").read_text(); check("no error on the PC", "Traceback" not in log, log[log.find("Traceback"):][:600] if "Traceback" in log else ""); (T / "server.log").write_text("")
    print(f"{part}: {len(bad)} failures, {time.time() - start:.0f} s")
