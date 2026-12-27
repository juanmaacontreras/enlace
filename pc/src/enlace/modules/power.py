"""power: lock, restart or shut down this PC, and what a device needs to turn it on.

Turning on is not done here (this PC is off then): the app broadcasts the
usual wake-on-LAN packet with the hardware address it learned from `get`.
`wakes` says if the network card is set to listen for it while off.

Does not: suspend (waking up is not reliable on every graphics card), or ask
for confirmation: the app does, before anything that closes programs.
"""

from __future__ import annotations

import json
from pathlib import Path

from .. import desktop, usage
from . import Module

COMMANDS = {
    "lock": ("loginctl", "lock-session"),
    "restart": ("systemctl", "reboot"),
    "off": ("systemctl", "poweroff"),
}


def parse_link(route: str, addr: str) -> tuple[str, dict] | None:
    """(interface, its hardware and broadcast addresses) of the way out to the network."""
    try:
        device = json.loads(route)[0]["dev"]
        link = next(one for one in json.loads(addr) if one.get("ifname") == device)
        cast = next((i["broadcast"] for i in link["addr_info"] if i["family"] == "inet" and "broadcast" in i), "")
        return device, {"mac": link["address"], "broadcast": cast}
    except (ValueError, KeyError, IndexError, StopIteration, TypeError):
        return None


def wakes(device: str, sys: Path = Path("/sys/class/net")) -> bool:
    try:
        return (sys / device / "device/power/wakeup").read_text().strip() == "enabled"
    except OSError:
        return False


class Power(Module):
    name = "power"

    async def handle(self, session, header, body):
        kind, what = header.get("type"), header.get("what")
        if kind == "get":
            _, route = await desktop.run("ip", "-j", "route", "get", "1.1.1.1")
            _, addr = await desktop.run("ip", "-j", "addr")
            found = parse_link(route, addr)
            out = {"module": self.name, "type": "state"}
            await session.send(out | ({**found[1], "wakes": wakes(found[0])} if found else {"wakes": False}))
        elif kind == "do" and what in COMMANDS:
            usage.record(session, self.name, "do", id=what)
            code, _ = await desktop.run(*await self._command(what))
            await session.send({"module": self.name, "type": "done", "what": what, "ok": code == 0})
        else:
            await session.send({"type": "error", "code": "bad_request", "module": self.name})

    @staticmethod
    async def _command(what: str) -> tuple[str, ...]:
        if what != "lock":
            return COMMANDS[what]
        # A user service belongs to no session, so it has to name the one on the screen.
        _, out = await desktop.run("sh", "-c", 'loginctl show-user "$(id -u)" -p Display --value')
        return (*COMMANDS[what], out.strip()) if out.strip() else COMMANDS[what]


MODULE = Power
