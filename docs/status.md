# Status

## The button that turns it on (2026-12-27, night)

**Confirmed on his phone:** he shut the PC down from Windows and turned it on with the app. Then: "no me gusta el botón de
encendido, porque es el mismo del micrófono", and it did not ask. Both were the same piece (`Ui.Hero`) in the same place, so
it was also easy to turn it on by mistake. Of three drawings he took the first one (the others: a slider, a line with a button).

- `Ui.Dial`: a round button, not a card, that asks before turning on, as turning off does. Only the circle takes touches.
- While it turns on, off or restarts, a ring fills with the time, ever slower: it is an estimate, and never full before it is so.
- **Found while trying it, in v34 too:** five or more quick touches on "Apagar" also landed on the "Apagar" that confirms
  it, and turned the PC off. Of touches in a row a sheet now takes none until they stop.
- The title of the screen was the PC's host name, "arch" ("queda feo"); then "La compu" (v38: "queda peor… no puede ser así de
  informal, pensá que es una aplicación más allá de que la use solo yo"). Now it is "Enlace", with the state under it, and every
  text speaks like a product: "PC", "Encender", "elementos pendientes", what happened and not "no pude" (`estilo`, `docs/look.md`).

## Turning the PC off and on, and quick touches (2026-12-27, later)

He tried the power menu: "para salir de ahí tengo que tocar sí o sí el botón de atrás". And asked for more: "no podemos
permitirnos que esto falle", nor "fallos por usarla rápido".

- **Sheets** (power, confirmations, unlink) close by touching anywhere else, or by pulling them down on a phone. The
  menu is three tiles. Cause: the theme they come from does not close by touching outside, and nobody had asked it to.
- **Off and on:** the app says "Apagando…" or "Reiniciando…" until it is so, then offers "Prender la compu". The packet
  goes every 4 s until the PC answers (90 s at most): the only one there was got lost if the PC was still going off. The
  microphone goes off with the PC. An order given over a link that had died is given again.
- **Quick touches** (`Ui.Once`): the second of a double one does nothing, on a sheet, a switch or what was under a sheet
  that has just closed. Only "next" counts each one. The widget and the light's tile work in order, the last one wins.
- **Microphone:** turned on and off quickly, the app could stay "on" with nothing behind, and the PC without its own
  microphone (a test in `test_modules.py` failed with the old code). With the PC off, from the widget or the tile, it
  opens the app, where the PC can be turned on, instead of trying for half a minute.
- **Two crashes, both already in v27**, found by random touches in seconds: closing or turning the app while the light's
  answer was on its way, and touching the microphone while leaving the app (from Android 14 on, an app out of sight may
  not turn one on). Closed and opened again at once, what waited for the PC could arrive twice.
- **Light:** touching a scene changed the bulb and not the screen, which kept the old level (v27 too).
- **Also:** "next" does not show if the player cannot skip (Brave says so; he had pressed it four times); the answer to it
  brings the new song; the light's scene that is on is filled; the app is not opened twice by its notification;
  `enlace usage` counts a drag as one use.

**Tried on the Android 14 emulator** with real touches on its touch screen, against a second service whose programs were
stand-ins: each way of closing a sheet, phone and tablet; double touches; twelve openings in a hurry; off, on, restart,
a PC that does not obey, one that hangs up just before the order; the microphone from the home screen, the tile and the
app, 19 touches 0.55 to 1.3 s apart, with the app and the PC agreeing at the end; the light, its tile and its widget
against the pretend bulb of the tests (`FakeBulb`), also with the PC gone; thousands of random touches 25 ms apart with
the PC coming and going (`monkey -p com.enlace.app --throttle 25`: worth repeating after touching the screen's code).
**Not checked:** turning the real PC off from the app, and the rest of it on his devices.

## Redesign by what he uses (2026-12-27)

The usage trace said it: from the phone, the microphone and little else; the buttons annoyed because they did not
show the level and did nothing with the PC off. He left the choices to Claude ("lo dejo todo a tu criterio").

- **Screen:** the microphone first (time running, bars that move with the voice), then light and volume with their
  level in a bar that is dragged. Two columns on the tablet. Light and dark. It looks for the PC by itself.
- **PC off:** the light still works (the app talks to the bulb) and there is "Prender la compu" (wake-on-LAN).
- **Out:** the board (never used), "Enviar lo que copié", the buttons that repeated what now has its place. Compartir
  stays in Android's menu; its card shows only while something waits.
- **New:** lock, restart and shut down from the corner; what is playing; a "Luz" quick-settings tile; the icon's
  "Micrófono" shortcut; a widget with the microphone and both levels; the microphone turns itself off after 30 minutes
  without anyone recording from it (it had been left on for 12 hours, twice).
- **Update card:** the same in his five Android apps, generated by estilo (`core/UpdateCard.java`).

**Battery** ("lo más optimizado posible"): with the app closed nothing runs. The microphone, which is what drains, is
captured and sent only while a program on the PC records from it (`pause`/`resume`, told by PulseAudio's events:
resumed in 14 ms in `interop.sh --mic`), in packets of 40 ms instead of 20, and without holding the Wi-Fi awake. A PC
that is off is looked for less and less often (3 s to 40 s), the widget is redrawn only if something changed, and what
waits to be shared is not tried from other networks. Not measured on a device: compare a night with the battery page.

Checked: PC and app tests; `tools/interop.sh --lamp`, which reads the real bulb and writes to it with the app's own
code, without the PC; a second connection to the bulb while one is open; `tools/screens.sh` in both themes and on the
tablet.

**On an Android 14 emulator**, the published v27 linked to a second service whose programs were stand-ins: the microphone
streams (96 kB/s), rests after 10 s with nobody recording (nothing sent), comes back, goes on with the app closed, and
turns off by touch and from its tile; the volume bar; lock; the question before shutting down; the PC gone. The update
card: a build numbered 2 became v27 by itself, also the first time, when Android asks for its permission. Cuaderno,
Bitácora and Atril, renumbered the same way, got to the system's installer; Cerebro only opens (its releases need his
Google account). **Not checked on his devices:** any of it. In particular:

- "Prender la compu": it works since (above). The network card is set by the dotfiles' `bootstrap` (`nmcli … wake-on-lan magic`).
- The widget on HyperOS and One UI; if the one that was there took the new shape by itself.
- Lock and shut down from the phone: the commands were not run, not to turn his PC off.

## Verified without a device (2026-11-12)

- PC tests, app contract tests, `tools/interop.sh --mic` (pairing, refusals, discovery, the three
  modules, test tone recorded back from the `enlace-mic` source), `tools/screens.sh`.
- Real service on the PC: text and a JPEG shared into the Wayland clipboard as `image/png`.

## Confirmed on the phone (Redmi Note 11, Android 13, app v4) — 2026-11-13

- Install from the GitHub release, QR scan and pairing ("vinculó y anda", the user).
- Microphone: the PC had `enlace-mic` ("Redmi Note 11 (Enlace)") as its default source and a
  3-second recording from it peaked at -16 dBFS.
- Microphone with the phone suspended (screen off): the user dictated a message through it and
  it was understood. HyperOS did not stop the service in that test.

## Lamp (2026-11-13)

- `enlace lamp` against the real bulb ("Lámpara de la habitación", Tuya protocol 3.5, Wi-Fi):
  on/off/toggle, brightness absolute and relative, temperature, colour by name and hex; state
  read back from the bulb matched. A toggle takes about 0.6 s from the shell.
- Keys came from `Smart Life` by QR (`enlace lamp link <user code>`); re-pairing a bulb in the
  app changes its key, so link again after that. The second bulb ("Luz") was offline.

## Usage trace and lamp signals (2026-11-15)

- The service writes one line per use to `~/.local/state/enlace/usage.jsonl` (device, module,
  kind, size; never content) and `enlace usage` counts them. Tested with the modules' own
  handlers; no real device has written a line yet.
- `enlace lamp signal done|ask|note` pulses the lamp in colour and leaves it as it was. Run
  against the real bulb with the lamp on (white) and off: the state read back afterwards
  matched. Found on the way: a write that carries a colour puts the bulb in colour mode even
  if it also says "white", so the restore sends only the values of the mode in use. Nobody
  has yet said how the pulses look in the room.
- Claude Code uses it through `claude-signal` (dotfiles): green when a turn of 3 minutes or
  more ends, orange on a permission prompt, quiet from 00:00 to 08:00.

## Presence (2026-11-15)

- The service remembers the address and hardware address each device last connected from;
  `enlace present --device NAME` answers home (0), away (1) or unknown (2) with one ping and
  the kernel's neighbour table, nothing running on the device.
- Used by `away-mode` (dotfiles, hypridle at 3 idle minutes): phone clearly gone -> pause,
  lamp off, lock; lamp back on at the first input if it was switched off by it.
- Checked on the real network: the router reads as there, an unused address as gone. Not
  checked: a real phone, asleep on Wi-Fi and after leaving (the phone has to open the app
  once after this version so its address is known).
## Share queue (2026-11-15)

- Shared with the PC out of reach (away from home, PC off): the item is kept in the app's
  storage and delivered to the PC's Downloads when the app next connects, or by a system job
  (`OutboxJob`, Wi-Fi only, retried every 15 minutes while something waits; nothing scheduled
  otherwise). Queued text arrives as `nota <date>.txt`, never in the clipboard: it would
  replace what is copied at that moment. Unsent items are dropped after 14 days.
- Every share is now copied to a file and streamed, so a large video costs disk, not memory.
- Checked: `OutboxTest`, `tools/interop.sh` (a file streamed from disk arrives identical),
  `tools/screens.sh` (screen 3: PC out of reach, two items waiting). Not checked: any of it on
  a device; in particular whether HyperOS lets the job run with the app closed.

## Not yet verified on a real device

Still to check on either device:

- Microphone over a long call (an hour with the screen off), delay, the quick-settings tile,
  stop from the notification.
- Compartir → A la compu from Gallery, Chrome and WhatsApp; "Enviar a la compu" on selected text.
- `enlace send` (inbox): a text, an image and a PDF from the PC, received on opening the app.
- Whether HyperOS kills the microphone service in the background (if so: battery "no restrictions").

## Next

- Retire the old path in dotfiles once the microphone is confirmed: `phone-mic`,
  `phone-mic.service`, the phone entries of `audio-in`, `clipdrop` and LocalSend.
