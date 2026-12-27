"""sound: the PC's volume, and what is playing on it.

Every answer is the whole state after the change, so the app always shows the
real level and never a guess.

Does not: choose the output device, or raise the volume over 100 %.
"""

from __future__ import annotations

import asyncio
import time

from .. import desktop, usage
from . import Module

SINK = "@DEFAULT_AUDIO_SINK@"
DO = ("play-pause", "next", "previous")
MPRIS = "org.mpris.MediaPlayer2"
SETTLE_SECONDS = 0.6  # what a player may take to do what it was told
FIELDS = "\x1f".join(("{{playerInstance}}", "{{playerName}}", "{{status}}", "{{title}}", "{{artist}}"))


def parse_volume(out: str) -> dict:
    """`Volume: 0.75 [MUTED]` as wpctl says it; empty if there is no audio."""
    words = out.split()
    try:
        return {"volume": min(100, round(float(words[1]) * 100)), "muted": "[MUTED]" in out}
    except (IndexError, ValueError):
        return {}


def pick_player(out: str) -> tuple[str, dict] | None:
    """The player that is playing, or else the first that has something: (its name for playerctl, what to show)."""
    best = None
    for line in out.splitlines():
        parts = line.split("\x1f")
        if len(parts) != 5 or not parts[3].strip():
            continue
        instance, app, status, title, artist = (p.strip() for p in parts)
        found = instance, {"title": title[:200], "artist": artist[:200], "app": app[:1].upper() + app[1:],
                           "playing": status == "Playing"}
        if found[1]["playing"]:
            return found
        best = best or found
    return best


async def _player():
    return pick_player((await desktop.run("playerctl", "-a", "metadata", "--format", FIELDS, timeout=3))[1])


async def _settle(before) -> None:
    """Until the player has done it: answering at once would bring the song it is leaving."""
    until = time.monotonic() + SETTLE_SECONDS
    while time.monotonic() < until:
        now = await _player()
        if now is not None and now != before:
            return
        await asyncio.sleep(0.05)


async def _skips(instance: str) -> bool:
    """Is there a next one? A video in the browser has none, and a button for it would do nothing."""
    _, out = await desktop.run("busctl", "--user", "get-property", f"{MPRIS}.{instance}", "/org/mpris/MediaPlayer2",
                               f"{MPRIS}.Player", "CanGoNext", timeout=3)
    return out.strip() != "b false"


async def state() -> dict:
    out = {"module": Sound.name, "type": "state"} | parse_volume((await desktop.run("wpctl", "get-volume", SINK))[1])
    if player := await _player():
        out["player"] = player[1] | {"next": await _skips(player[0])}
    return out


class Sound(Module):
    name = "sound"

    async def handle(self, session, header, body):
        kind, volume, muted = header.get("type"), header.get("volume"), header.get("muted")
        if kind == "set" and type(volume) is int and 0 <= volume <= 100:
            await desktop.run("wpctl", "set-volume", SINK, f"{volume / 100:.2f}")
            await desktop.run("wpctl", "set-mute", SINK, "0")  # moving it is asking to hear it
            usage.record(session, self.name, "volume", drag=True)
        elif kind == "set" and isinstance(muted, bool):
            await desktop.run("wpctl", "set-mute", SINK, str(int(muted)))
            usage.record(session, self.name, "mute")
        elif kind == "player" and header.get("do") in DO:
            if player := await _player():
                await desktop.run("playerctl", "-p", player[0], header["do"], timeout=3)
                await _settle(player)
            usage.record(session, self.name, "player", id=header["do"])
        elif kind != "get":
            await session.send({"type": "error", "code": "bad_request", "module": self.name})
            return
        await session.send(await state())


MODULE = Sound
