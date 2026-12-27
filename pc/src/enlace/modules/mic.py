"""mic: the device's microphone becomes a capture device on the PC.

The device sends raw PCM frames. They are piped into `pw-cat` running as an
`Audio/Source` node, which PipeWire shows as an ordinary microphone (a real
source, not a monitor: Chromium hides monitors). The node exists exactly as
long as the process, so there is nothing to unload afterwards.

Capturing and sending is what drains the device, so while no program here is
recording from the node the device is told to rest, and to go on the moment one
starts. After half an hour of rest the microphone is turned off, on both sides.

Does not: process the audio (no gain, no noise suppression; whatever records
does its own), or keep anything on disk.
"""

from __future__ import annotations

import asyncio
import fcntl
import time

from .. import desktop, usage
from . import Module

NODE = "enlace-mic"
RATES = (48000, 44100, 16000)
# Audio that cannot be written right away is dropped instead of queued: a
# queue would turn one network hiccup into permanent delay.
MAX_BACKLOG_SECONDS = 0.1
F_SETPIPE_SZ = 1031
IDLE_SECONDS = 30 * 60
PAUSE_SECONDS = 10  # programs let go of the microphone and take it again when they start
CHECK_SECONDS = 60  # in case an event was missed; five without events at all


def heard(sources: str, outputs: str) -> bool:
    """Is any program recording from the node? (both as `pactl list short` prints them)"""
    ids = {line.split("\t")[0] for line in sources.splitlines() if line.split("\t")[1:2] == [NODE]}
    return any(line.split("\t")[1:2] and line.split("\t")[1] in ids for line in outputs.splitlines())


class Mic(Module):
    name = "mic"

    def __init__(self):
        self.proc: asyncio.subprocess.Process | None = None
        self.owner = None
        self.backlog_limit = 0
        self.previous_default = ""
        self.started_at = 0.0
        self.watcher: asyncio.Task | None = None
        # Turned on, off and on again quickly, the second starts before the first is done: in turns, or one
        # takes down the other's.
        self.turn = asyncio.Lock()

    async def handle(self, session, header, body):
        kind = header.get("type")
        if kind == "start":
            async with self.turn:
                await self._start(session, header)
        elif kind == "audio":
            self._audio(session, body)
        elif kind == "stop":
            await self.closed(session)
            await session.send({"module": self.name, "type": "stopped"})
        else:
            await session.send({"type": "error", "code": "bad_request", "module": self.name})

    async def closed(self, session):
        if session is not self.owner:  # every connection that ends comes through here, most without a microphone
            return
        async with self.turn:
            if session is self.owner:
                await self._stop()

    async def _start(self, session, header):
        rate, channels = header.get("rate"), header.get("channels")
        if header.get("format") != "s16le" or rate not in RATES or channels not in (1, 2):
            await session.send({"type": "error", "code": "unsupported_format", "module": self.name})
            return
        if self.proc is not None:  # one microphone at a time; the newest wins
            await self._stop()

        # Before ours exists: once chosen, the PC remembers it and goes back to it the moment it appears.
        _, default = await desktop.run("pactl", "get-default-source")
        description = f"{session.name} (Enlace)".replace('"', "'")
        self.proc = await asyncio.create_subprocess_exec(
            "pw-cat", "--playback", "--raw", "--format", "s16",
            "--rate", str(rate), "--channels", str(channels),
            "--target", "0", "--latency", "40ms",
            "-P", f'{{ media.class = "Audio/Source" node.name = "{NODE}" '
                  f'node.description = "{description}" }}',
            "-",
            stdin=asyncio.subprocess.PIPE,
            stdout=asyncio.subprocess.DEVNULL,
            stderr=asyncio.subprocess.DEVNULL,
        )
        self.owner = session
        self.backlog_limit = int(rate * channels * 2 * MAX_BACKLOG_SECONDS)
        try:  # the smallest pipe the kernel gives, for the same reason
            fd = self.proc.stdin.transport.get_extra_info("pipe").fileno()
            fcntl.fcntl(fd, F_SETPIPE_SZ, 4096)
        except (OSError, AttributeError):
            pass

        if await self._wait_for_source():
            # device-restore remembers a volume per device name; set it rather
            # than trust that a new node starts at 100%.
            await desktop.run("pactl", "set-source-volume", NODE, "100%")
            self.previous_default = default.strip()
            await self._use(NODE)
            self.started_at = time.time()
            if header.get("rests"):  # an app from before this would go on, deaf to being turned off
                self.watcher = asyncio.create_task(self._watch(session))
            await session.send({"module": self.name, "type": "started"})
            await desktop.notify("Microphone", f"{session.name} connected")
        else:
            await self._stop(quiet=True)
            await session.send({"type": "error", "code": "no_audio_server", "module": self.name})

    async def _wait_for_source(self) -> bool:
        for _ in range(25):
            _, out = await desktop.run("pactl", "list", "short", "sources")
            if any(line.split("\t")[1:2] == [NODE] for line in out.splitlines()):
                return True
            if self.proc is None or self.proc.returncode is not None:
                return False
            await asyncio.sleep(0.2)
        return False

    async def _use(self, source: str):
        """Make it the default and move what is already recording, otherwise
        only apps started afterwards would follow."""
        await desktop.run("pactl", "set-default-source", source)
        _, out = await desktop.run("pactl", "list", "short", "source-outputs")
        for line in out.splitlines():
            await desktop.run("pactl", "move-source-output", line.split("\t")[0], source)

    async def _watch(self, session):
        """Tells the device when it is being listened to and when it may rest."""
        events = await self._events()
        last, resting = time.time(), False
        try:
            while session is self.owner:
                _, sources = await desktop.run("pactl", "list", "short", "sources")
                _, outputs = await desktop.run("pactl", "list", "short", "source-outputs")
                quiet = 0 if heard(sources, outputs) else time.time() - last
                if not quiet:
                    last = time.time()
                    if resting:
                        await session.send({"module": self.name, "type": "resume"})
                    resting = False
                elif quiet >= IDLE_SECONDS:
                    self.watcher = None  # so that stopping does not cancel this very task
                    await session.send({"module": self.name, "type": "idle"})
                    await self.closed(session)
                    return
                elif not resting and quiet >= PAUSE_SECONDS:
                    resting = True
                    await session.send({"module": self.name, "type": "pause"})
                await self._change(events, CHECK_SECONDS if resting or not quiet else PAUSE_SECONDS - quiet)
        finally:
            if events is not None and events.returncode is None:
                events.terminate()

    @staticmethod
    async def _events():
        """PulseAudio's own announcements: nothing is asked again and again."""
        try:
            return await asyncio.create_subprocess_exec(
                "pactl", "subscribe", stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.DEVNULL)
        except OSError:
            return None

    @staticmethod
    async def _change(events, seconds: float):
        """Until a program starts or stops recording from something, or [seconds] go by."""
        async def announced():
            while line := await events.stdout.readline():
                if b"source-output" in line:
                    return
            await asyncio.sleep(5)  # it died: look every now and then
        try:
            await asyncio.wait_for(announced() if events else asyncio.sleep(5), seconds)
        except asyncio.TimeoutError:
            pass

    def _audio(self, session, body):
        if session is not self.owner or self.proc is None or not body:
            return
        stdin = self.proc.stdin
        if stdin.is_closing() or stdin.transport.get_write_buffer_size() > self.backlog_limit:
            return
        stdin.write(body)

    async def _stop(self, quiet: bool = False):
        proc, owner = self.proc, self.owner
        self.proc = self.owner = None
        if self.watcher is not None:
            self.watcher.cancel()
            self.watcher = None
        if proc is None:
            return
        if self.started_at and owner is not None:
            usage.record(owner, self.name, "used", seconds=round(time.time() - self.started_at))
        if proc.returncode is None:
            proc.terminate()
            try:
                await asyncio.wait_for(proc.wait(), 2)
            except asyncio.TimeoutError:
                proc.kill()
        if self.previous_default and self.previous_default != NODE:
            _, out = await desktop.run("pactl", "list", "short", "sources")
            if any(l.split("\t")[1:2] == [self.previous_default] for l in out.splitlines()):
                await self._use(self.previous_default)
        self.previous_default = ""
        self.started_at = 0.0
        if not quiet and owner is not None:
            await desktop.notify("Microphone", f"{owner.name} disconnected")


MODULE = Mic
