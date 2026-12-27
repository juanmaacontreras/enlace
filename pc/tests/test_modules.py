import asyncio
import io

from enlace import modules
import json
import os
import time
from pathlib import Path

from enlace import lamps
from enlace.modules import actions, inbox, lamp, mic, power, share, sound

FIXTURES = json.loads((Path(__file__).parents[2] / "contract" / "fixtures.json").read_text())


class FakeSession:
    device_id, name = "d1", "Redmi"

    def __init__(self):
        self.sent = []

    async def send(self, header, body=b""):
        self.sent.append(header)


def test_every_module_file_is_found():
    assert sorted(modules.load()) == ["actions", "inbox", "lamp", "mic", "power", "share", "sound"]


def test_safe_name_never_keeps_a_path():
    assert share.safe_name("../../.bashrc", "text/plain") == "bashrc"
    assert share.safe_name("/etc/passwd", "text/plain") == "passwd"
    assert share.safe_name("", "image/png") == "enlace.png"
    assert share.safe_name(None, "application/pdf") == "enlace"
    assert "/" not in share.safe_name("a/b\\c\n.txt", "text/plain")


def test_free_path_does_not_overwrite(tmp_path):
    (tmp_path / "a.pdf").write_text("x")
    assert share.free_path(tmp_path, "a.pdf").name == "a-1.pdf"


def test_jpeg_becomes_png():
    from PIL import Image

    jpeg = io.BytesIO()
    Image.new("RGB", (4, 4), "red").save(jpeg, "JPEG")
    assert share.to_png(jpeg.getvalue()).startswith(b"\x89PNG")
    assert share.to_png(b"not an image") is None


def test_share_to_downloads(tmp_path, monkeypatch):
    monkeypatch.setenv("ENLACE_DOWNLOADS", str(tmp_path))
    async def no_notify(*a, **k): pass
    monkeypatch.setattr(share.desktop, "notify", no_notify)
    session = FakeSession()
    header = {"module": "share", "type": "item", "mime": "application/pdf",
              "name": "../apunte.pdf", "to": "downloads"}
    asyncio.run(share.Share().handle(session, header, b"%PDF"))
    assert (tmp_path / "apunte.pdf").read_bytes() == b"%PDF"
    assert session.sent == [{"module": "share", "type": "done", "result": "saved", "name": "apunte.pdf"}]


def test_actions_run_only_what_the_file_lists(tmp_path, monkeypatch):
    monkeypatch.setenv("XDG_CONFIG_HOME", str(tmp_path))
    marker = tmp_path / "ran"
    (tmp_path / "enlace").mkdir()
    (tmp_path / "enlace" / "actions.toml").write_text(f'''
[[action]]
id = "touch"
label = "Tocar"
icon = "bolt"
run = "touch {marker}"

[[action]]
id = "fails"
run = "false"

[[action]]
label = "no id, ignored"
run = "true"
''')
    session = FakeSession()
    mod = actions.Actions()

    async def scenario():
        await mod.handle(session, {"module": "actions", "type": "list"}, b"")
        await mod.handle(session, {"module": "actions", "type": "run", "id": "touch"}, b"")
        await mod.handle(session, {"module": "actions", "type": "run", "id": "fails"}, b"")
        await mod.handle(session, {"module": "actions", "type": "run", "id": "rm -rf ~"}, b"")

    asyncio.run(scenario())
    listed, ran, failed, unknown = session.sent
    assert listed["actions"] == [
        {"id": "touch", "label": "Tocar", "icon": "bolt"},
        {"id": "fails", "label": "fails", "icon": ""},
    ]
    assert "run" not in json_dump(listed)  # commands never leave the PC
    assert ran == {"module": "actions", "type": "ran", "id": "touch", "ok": True}
    assert marker.exists()
    assert failed["ok"] is False and unknown["ok"] is False


def json_dump(obj):
    import json
    return json.dumps(obj).replace('"ran"', "")


def test_broken_actions_file_gives_no_buttons(tmp_path, monkeypatch):
    monkeypatch.setenv("XDG_CONFIG_HOME", str(tmp_path))
    (tmp_path / "enlace").mkdir()
    (tmp_path / "enlace" / "actions.toml").write_text("[[action")
    assert actions.read() == []


def test_example_actions_file_is_valid(tmp_path, monkeypatch):
    monkeypatch.setenv("XDG_CONFIG_HOME", str(tmp_path))
    assert actions.write_example() and not actions.write_example()
    assert actions.read() == []  # only the explanation, with an example commented out


class BodySession(FakeSession):
    def __init__(self):
        super().__init__()
        self.bodies = []

    async def send(self, header, body=b""):
        self.sent.append(header)
        self.bodies.append(body)


def test_inbox_speaks_the_contract(tmp_path, monkeypatch):
    monkeypatch.setenv("XDG_STATE_HOME", str(tmp_path))
    monkeypatch.setattr(inbox.time, "time", lambda: 1794600000)
    monkeypatch.setattr(inbox.secrets, "token_hex", lambda n: "ab12cd34")
    meta = inbox.queue(b"%PDF", "/home/someone/apunte.pdf")
    monkeypatch.undo()
    monkeypatch.setenv("XDG_STATE_HOME", str(tmp_path))
    ident = meta["id"]
    session, mod, sends = BodySession(), inbox.Inbox(), FIXTURES["pc_sends"]

    async def scenario():
        await mod.handle(session, {"module": "inbox", "type": "list"}, b"")
        await mod.handle(session, {"module": "inbox", "type": "get", "id": ident}, b"")
        await mod.handle(session, {"module": "inbox", "type": "get", "id": "../../etc"}, b"")
        await mod.handle(session, {"module": "inbox", "type": "done", "id": ident}, b"")
        await mod.handle(session, {"module": "inbox", "type": "list"}, b"")

    asyncio.run(scenario())
    listed, item, missing, removed, empty = session.sent
    assert listed == sends["inbox_list"]
    assert item == sends["inbox_item"] and session.bodies[1] == b"%PDF"
    assert missing == sends["inbox_not_found"]
    assert removed == sends["inbox_removed"]
    assert empty["items"] == [] and not any(inbox.outbox().iterdir())


def test_inbox_keeps_an_unconfirmed_item_and_drops_old_ones(tmp_path, monkeypatch):
    monkeypatch.setenv("XDG_STATE_HOME", str(tmp_path))
    kept = inbox.queue("hola ñ".encode(), "text.txt", "text/plain", text=True)
    old = inbox.queue(b"x", "viejo.bin")
    week_ago = time.time() - inbox.KEEP_SECONDS - 60
    os.utime(inbox.outbox() / old["id"], (week_ago, week_ago))
    (inbox.outbox() / "half-written").mkdir()  # no meta.json yet: not listed, not removed
    assert [m["id"] for m in inbox.items()] == [kept["id"]]
    assert not (inbox.outbox() / old["id"]).exists()
    assert (inbox.outbox() / "half-written").exists()
    assert kept["text"] is True and kept["mime"] == "text/plain"


def test_inbox_refuses_what_the_app_could_not_hold(tmp_path, monkeypatch):
    monkeypatch.setenv("XDG_STATE_HOME", str(tmp_path))
    monkeypatch.setattr(inbox, "MAX_BYTES", 3)
    try:
        inbox.queue(b"1234", "big.bin")
        raise AssertionError("queued an item over the limit")
    except inbox.TooBig:
        pass
    assert inbox.items() == []


def test_usage_records_kinds_and_sizes_never_content(tmp_path, monkeypatch):
    from enlace import usage

    monkeypatch.setenv("XDG_STATE_HOME", str(tmp_path / "state"))
    monkeypatch.setenv("XDG_CONFIG_HOME", str(tmp_path / "config"))
    monkeypatch.setenv("ENLACE_DOWNLOADS", str(tmp_path / "dl"))
    actions.path().parent.mkdir(parents=True)
    actions.path().write_text('[[action]]\nid = "ok"\nrun = "true"\n')
    session = FakeSession()

    async def go():
        await actions.Actions().handle(session, {"type": "run", "id": "ok"}, b"")
        await actions.Actions().handle(session, {"type": "run", "id": "not-listed"}, b"")
        await share.Share().handle(
            session, {"type": "item", "mime": "application/pdf", "name": "secret-name.pdf", "to": "downloads"},
            b"secret body")

    asyncio.run(go())
    lines = usage.read()
    assert [(l["module"], l["event"]) for l in lines] == [("actions", "run"), ("share", "saved")]
    assert lines[0]["id"] == "ok" and lines[0]["ok"] is True and lines[0]["device"] == "Redmi"
    assert lines[1]["kind"] == "file" and lines[1]["bytes"] == 11
    assert "secret" not in usage.path().read_text()
    assert usage.summary(lines) == [("actions run ok", 1), ("share saved file", 1)]
    assert usage.read(days=30, now=time.time() + 31 * 86400) == []


def test_a_drag_is_one_use(monkeypatch):
    from enlace import usage
    now = [1000.0]
    monkeypatch.setattr(usage.time, "time", lambda: now[0])
    usage._dragged.clear()
    for _ in range(40):  # eight seconds with the finger on it
        now[0] += 0.2
        usage.record(FakeSession(), "sound", "volume", drag=True)
    usage.record(FakeSession(), "lamp", "set", drag=True, id="brightness")
    usage.record(FakeSession(), "sound", "player", id="next")
    usage.record(FakeSession(), "sound", "player", id="next")  # these are two
    now[0] += 60
    usage.record(FakeSession(), "sound", "volume", drag=True)
    assert usage.summary(usage.read(now=now[0])) == [
        ("sound player next", 2), ("sound volume", 2), ("lamp set brightness", 1)]


# --- lamp, sound, power ------------------------------------------------------

def handled(module, header):
    session = FakeSession()
    asyncio.run(module.handle(session, header, b""))
    return session.sent


def fake_run(answers, calls):
    """desktop.run, answering by the start of the command line and noting every call."""
    async def run(*argv, **_):
        line = " ".join(argv)
        calls.append(line)
        return 0, next((out for start, out in answers.items() if line.startswith(start)), "")
    return run


ONE_LAMP = [lamps.Lamp("Pieza", "b1", "0123456789abcdef", True)]


def test_lamp_state_carries_the_way_to_reach_it_without_the_pc(monkeypatch):
    monkeypatch.setattr(lamps, "read", lambda: ONE_LAMP)
    monkeypatch.setattr(lamps, "_cache", lambda: {"b1": {"ip": "192.168.0.50", "version": 3.5}})
    monkeypatch.setattr(lamps, "state", lambda one, quick: {"on": True, "brightness": 60, "temp": 80, "tint": "#fff"})
    assert handled(lamp.Lamp(), {"type": "get"}) == [FIXTURES["pc_sends"]["lamp_state"]]


def test_lamp_that_does_not_answer_and_no_lamp(monkeypatch):
    def gone(*_, **__): raise lamps.LampError("off at the wall")
    monkeypatch.setattr(lamps, "read", lambda: ONE_LAMP)
    monkeypatch.setattr(lamps, "_cache", lambda: {})
    monkeypatch.setattr(lamps, "state", gone)
    monkeypatch.setattr(lamps, "apply", gone)
    assert handled(lamp.Lamp(), {"type": "get"}) == [FIXTURES["pc_sends"]["lamp_unreachable"]]
    assert handled(lamp.Lamp(), {"type": "set", "on": True}) == [FIXTURES["pc_sends"]["lamp_unreachable"]]
    monkeypatch.setattr(lamps, "read", lambda: [])
    assert handled(lamp.Lamp(), {"type": "get"}) == [FIXTURES["pc_sends"]["lamp_none"]]


def test_lamp_set_passes_only_percentages(monkeypatch):
    asked = []
    monkeypatch.setattr(lamps, "read", lambda: ONE_LAMP)
    monkeypatch.setattr(lamps, "apply", lambda one, **w: asked.append(w) or {"on": True, "brightness": 60, "temp": 0})
    sent = handled(lamp.Lamp(), FIXTURES["app_sends"]["lamp_set"])
    assert asked == [{"brightness": "60", "temp": "0"}]
    assert sent[0]["brightness"] == 60 and "direct" not in sent[0]
    for bad in ({"brightness": 101}, {"brightness": "+10"}, {"brightness": True}, {"on": 1}, {}):
        assert handled(lamp.Lamp(), {"type": "set", **bad})[0]["code"] == "bad_request"
    assert len(asked) == 1


def test_lamp_changes_are_the_ones_of_the_contract():
    for case in FIXTURES["lamp_changes"]:
        ask = {k: v if k == "on" else str(v) for k, v in case["ask"].items()}
        assert lamps.changes(case["dps"], **ask) == case["write"], case["name"]


PLAYERS = "\n".join("\x1f".join(one) for one in (
    ("brave.1", "brave", "Paused", "A page", ""), ("spotify", "spotify", "Playing", "Tema", "Banda"), ("x", "x", "Playing", "", "")))


def test_sound_state_and_changes(monkeypatch):
    calls = []
    monkeypatch.setattr(sound, "SETTLE_SECONDS", 0.05)
    monkeypatch.setattr(sound.desktop, "run", fake_run(
        {"wpctl get-volume": "Volume: 0.70\n", "playerctl -a": PLAYERS, "busctl --user get-property org.mpris.MediaPlayer2.spotify": "b true\n"}, calls))
    assert handled(sound.Sound(), FIXTURES["app_sends"]["sound_get"]) == [FIXTURES["pc_sends"]["sound_state"]]
    handled(sound.Sound(), FIXTURES["app_sends"]["sound_volume"])
    assert "wpctl set-volume @DEFAULT_AUDIO_SINK@ 0.70" in calls and "wpctl set-mute @DEFAULT_AUDIO_SINK@ 0" in calls
    handled(sound.Sound(), FIXTURES["app_sends"]["sound_mute"])
    assert "wpctl set-mute @DEFAULT_AUDIO_SINK@ 1" in calls
    handled(sound.Sound(), FIXTURES["app_sends"]["sound_player"])
    assert "playerctl -p spotify play-pause" in calls
    before = len(calls)
    for bad in ({"type": "set", "volume": 150}, {"type": "set", "volume": True}, {"type": "player", "do": "open"}):
        assert handled(sound.Sound(), bad)[0]["code"] == "bad_request"
    assert len(calls) == before


def test_sound_answers_with_the_song_it_went_to(monkeypatch):
    """Players take a moment: with the old title in the answer, people press again and skip two."""
    songs, looks = ["Uno", "Uno", "Uno", "", "Dos"], []

    async def run(*argv, **_):
        if argv[:2] == ("playerctl", "-a"):
            looks.append(1)
            title = songs[min(len(looks) - 1, len(songs) - 1)]
            return 0, "\x1f".join(("p", "p", "Playing", title, ""))
        return 0, "b false" if argv[0] == "busctl" else "Volume: 0.70"
    monkeypatch.setattr(sound.desktop, "run", run)
    [state] = handled(sound.Sound(), {"type": "player", "do": "next"})
    assert state["player"] == {"title": "Dos", "artist": "", "app": "P", "playing": True, "next": False}


def test_sound_reads_what_the_tools_say(monkeypatch):
    assert sound.parse_volume("Volume: 1.30 [MUTED]") == {"volume": 100, "muted": True}
    assert sound.parse_volume("") == {}
    assert sound.pick_player("No players found") is None
    assert sound.pick_player(PLAYERS.splitlines()[0])[1] == {"title": "A page", "artist": "", "app": "Brave", "playing": False}
    monkeypatch.setattr(sound.desktop, "run", fake_run({"wpctl get-volume": "Volume: 0.70"}, []))
    assert handled(sound.Sound(), {"type": "get"}) == [FIXTURES["pc_sends"]["sound_quiet"]]


ROUTE = '[{"dst":"1.1.1.1","dev":"enp5s0"}]'
ADDR = """[{"ifname":"lo","address":"00:00:00:00:00:00","addr_info":[]},
 {"ifname":"enp5s0","address":"aa:bb:cc:dd:ee:ff","addr_info":[{"family":"inet6"},{"family":"inet","broadcast":"192.168.0.255"}]}]"""


def test_power_says_how_to_wake_it(tmp_path, monkeypatch):
    found = power.parse_link(ROUTE, ADDR)
    assert found == ("enp5s0", {"mac": "aa:bb:cc:dd:ee:ff", "broadcast": "192.168.0.255"})
    assert power.parse_link("", ADDR) is None and power.parse_link(ROUTE, "[]") is None
    flag = tmp_path / "enp5s0/device/power"
    flag.mkdir(parents=True)
    assert not power.wakes("enp5s0", tmp_path)
    (flag / "wakeup").write_text("enabled\n")
    assert power.wakes("enp5s0", tmp_path)
    monkeypatch.setattr(power.desktop, "run", fake_run({"ip -j route": ROUTE, "ip -j addr": ADDR}, []))
    monkeypatch.setattr(power, "wakes", lambda device: True)
    assert handled(power.Power(), {"type": "get"}) == [FIXTURES["pc_sends"]["power_state"]]


def test_power_runs_only_its_three_commands(monkeypatch):
    calls = []
    monkeypatch.setattr(power.desktop, "run", fake_run({"sh -c loginctl": "2\n"}, calls))
    assert handled(power.Power(), FIXTURES["app_sends"]["power_do"]) == [FIXTURES["pc_sends"]["power_done"]]
    handled(power.Power(), {"type": "do", "what": "off"})
    assert calls[1:] == ["loginctl lock-session 2", "systemctl poweroff"]
    assert handled(power.Power(), {"type": "do", "what": "rm -rf"})[0]["code"] == "bad_request"
    assert len(calls) == 3


# --- the microphone nobody listens to -----------------------------------------

def test_heard_looks_only_at_our_microphone():
    sources = "71\tother\tPipeWire\n84\tenlace-mic\tPipeWire"
    assert mic.heard(sources, "9\t84\t33\tPipeWire")
    assert not mic.heard(sources, "9\t71\t33\tPipeWire")
    assert not mic.heard(sources, "") and not mic.heard("", "9\t84\t33")


def test_mic_turned_on_and_off_in_a_hurry(tmp_path, monkeypatch):
    """Each connection starts before the one before it is done. The last one wins, and nothing is left behind."""
    alive, bin = tmp_path / "alive", tmp_path / "bin"
    alive.mkdir(), bin.mkdir()
    for name, script in {
        "pw-cat": f"touch {alive}/$$; trap 'rm -f {alive}/$$; exit' TERM; sleep 0.03; echo > {tmp_path}/source; while :; do sleep 0.02; done",
        "pactl": f"""case "$*" in "list short sources") [ -n "$(ls {alive})" ] && printf '84\tenlace-mic\n7\thers\n' || printf '7\thers\n';;
                     get-default-source) [ -n "$(ls {alive})" ] && cat {tmp_path}/default || echo hers;;
                     set-default-source*) echo $2 > {tmp_path}/default;; esac""",
        "notify-send": "exit 0",
    }.items():
        (bin / name).write_text(f"#!/bin/sh\n{script}\n")
        (bin / name).chmod(0o755)
    (tmp_path / "default").write_text("enlace-mic\n")  # as the last time left it: the PC takes it as soon as it is there
    monkeypatch.setenv("PATH", f"{bin}:{os.environ['PATH']}")
    start = FIXTURES["app_sends"]["mic_start"]

    async def scenario():
        one = mic.Mic()
        sessions = [FakeSession() for _ in range(6)]

        async def tap(session, stays):
            await one.handle(session, start, b"")
            if not stays:
                await one.closed(session)

        taps = []
        for i, session in enumerate(sessions):
            taps.append(asyncio.create_task(tap(session, i == len(sessions) - 1)))
            await asyncio.sleep(0.02)
        await asyncio.gather(*taps)
        assert all([m["type"] for m in s.sent if m["type"] != "pause"] == ["started"] for s in sessions), [s.sent for s in sessions]
        assert one.owner is sessions[-1] and one.proc.returncode is None and len(list(alive.iterdir())) == 1
        assert (tmp_path / "default").read_text().strip() == "enlace-mic"
        await one.closed(sessions[-1])
        assert one.proc is None and not list(alive.iterdir())
        assert (tmp_path / "default").read_text().strip() == "hers"  # and the PC gets its own microphone back

    asyncio.run(asyncio.wait_for(scenario(), 30))


def test_mic_rests_wakes_and_turns_off(monkeypatch):
    monkeypatch.setattr(mic, "PAUSE_SECONDS", 0.05)
    monkeypatch.setattr(mic, "IDLE_SECONDS", 0.25)
    monkeypatch.setattr(mic, "CHECK_SECONDS", 0.02)
    listening = {"pactl list short sources": "84\tenlace-mic", "pactl list short source-outputs": "9\t84\t1"}
    monkeypatch.setattr(mic.desktop, "run", fake_run(listening, []))

    async def scenario():
        one, session = mic.Mic(), FakeSession()
        said = lambda: [m["type"] for m in session.sent]  # noqa: E731
        one._events = lambda: asyncio.sleep(0)  # no announcements: it has to notice by itself
        monkeypatch.setattr(one, "_change", lambda events, seconds: asyncio.sleep(min(seconds, 0.02)))
        one.owner = session
        one.watcher = asyncio.create_task(one._watch(session))
        await asyncio.sleep(0.1)
        assert said() == []
        listening["pactl list short source-outputs"] = ""
        await asyncio.sleep(0.12)
        assert said() == ["pause"]
        listening["pactl list short source-outputs"] = "9\t84\t1"
        await asyncio.sleep(0.06)
        assert said() == ["pause", "resume"]
        listening["pactl list short source-outputs"] = ""
        await asyncio.sleep(0.4)
        assert said() == ["pause", "resume", "pause", "idle"] and one.owner is None
        assert session.sent[1:] == [FIXTURES["pc_sends"][name] for name in ("mic_resume", "mic_pause", "mic_idle")]
    asyncio.run(scenario())


def test_an_announcement_wakes_the_watch_at_once():
    async def scenario():
        events = await asyncio.create_subprocess_exec(
            "sh", "-c", "echo \"Event 'new' on client #5\"; sleep 0.1; echo \"Event 'new' on source-output #7\"; sleep 5",
            stdout=asyncio.subprocess.PIPE)
        before = time.time()
        await mic.Mic._change(events, 3)
        events.terminate()
        assert 0.05 < time.time() - before < 1
        before = time.time()
        await mic.Mic._change(None, 0.05)
        assert time.time() - before < 1
    asyncio.run(scenario())
