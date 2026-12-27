"""lamp: the state of the default bulb and its brightness, for the app's slider.

The device talks to the bulb by itself when it can (it then works with this PC
off); for that it gets, over the pinned link, what a paired device needs: the
bulb's address and key. `set` is the way in when that direct path fails.

Does not: colours, or bulbs other than the default one (`enlace lamp` does).
"""

from __future__ import annotations

import asyncio

from .. import lamps, usage
from . import Module


def direct(lamp: lamps.Lamp) -> dict | None:
    """What a device needs to reach the bulb without this PC, once the PC has found it."""
    known = lamps._cache().get(lamp.id) or {}
    if not known.get("ip"):
        return None
    return {"id": lamp.id, "key": lamp.key, "ip": known["ip"], "version": known["version"]}


def answer(lamp: lamps.Lamp | None, state: dict | None) -> dict:
    out: dict = {"module": Lamp.name, "type": "state"}
    if lamp is not None:
        out["name"] = lamp.name
        out["reachable"] = state is not None
    if state is not None:
        out |= {k: state[k] for k in ("on", "brightness", "temp")}
    return out


class Lamp(Module):
    name = "lamp"

    async def handle(self, session, header, body):
        kind = header.get("type")
        lamp = next(iter(sorted(lamps.read(), key=lambda one: not one.default)), None)
        if kind == "get":
            state = await self._try(lamps.state, lamp, True) if lamp else None
            out = answer(lamp, state)
            if lamp and (way := direct(lamp)):
                out["direct"] = way
            await session.send(out)
        elif kind == "set" and (wanted := self._wanted(header)) is not None:
            state = await self._try(lamps.apply, lamp, **wanted) if lamp else None
            usage.record(session, self.name, "set", drag=True, id="+".join(sorted(wanted)))
            await session.send(answer(lamp, state))
        else:
            await session.send({"type": "error", "code": "bad_request", "module": self.name})

    @staticmethod
    def _wanted(header) -> dict | None:
        """Only whole percentages and a switch get through to the bulb."""
        wanted: dict = {}
        if "on" in header:
            if not isinstance(header["on"], bool):
                return None
            wanted["on"] = header["on"]
        for key in ("brightness", "temp"):
            if key in header:
                value = header[key]
                if type(value) is not int or not 0 <= value <= 100:
                    return None
                wanted[key] = str(value)
        return wanted or None

    @staticmethod
    async def _try(call, *args, **kwargs):
        try:
            return await asyncio.to_thread(call, *args, **kwargs)
        except (lamps.LampError, OSError):
            return None


MODULE = Lamp
