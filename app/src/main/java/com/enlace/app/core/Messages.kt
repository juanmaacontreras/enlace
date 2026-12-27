package com.enlace.app.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Every message the app sends, one builder each, so ContractTest can compare
 * them with contract/fixtures.json (which the PC parses in its own tests).
 */
object Messages {
    fun hello(
        deviceId: String, deviceName: String, modules: List<String>,
        pair: String? = null, token: String? = null,
    ): JSONObject {
        val msg = JSONObject()
            .put("type", "hello")
            .put("v", Protocol.VERSION)
            .put("device", JSONObject().put("id", deviceId).put("name", deviceName))
            .put("modules", JSONArray(modules))
        if (pair != null) msg.put("pair", pair)
        if (token != null) msg.put("token", token)
        return msg
    }

    fun discoveryAsk(pcId: String): JSONObject =
        JSONObject().put("enlace", Protocol.VERSION).put("find", pcId)

    fun micStart(rate: Int, channels: Int): JSONObject = JSONObject()
        .put("module", "mic").put("type", "start")
        .put("format", "s16le").put("rate", rate).put("channels", channels)
        .put("rests", true)  // it understands pause, resume and idle

    fun micAudio(): JSONObject = JSONObject().put("module", "mic").put("type", "audio")

    fun micStop(): JSONObject = JSONObject().put("module", "mic").put("type", "stop")

    fun shareItem(mime: String, name: String?, toClipboard: Boolean): JSONObject {
        val msg = JSONObject().put("module", "share").put("type", "item").put("mime", mime)
        if (name != null) msg.put("name", name)
        return msg.put("to", if (toClipboard) "clipboard" else "downloads")
    }

    fun actionsList(): JSONObject = JSONObject().put("module", "actions").put("type", "list")

    fun actionsRun(id: String): JSONObject =
        JSONObject().put("module", "actions").put("type", "run").put("id", id)

    fun inboxList(): JSONObject = JSONObject().put("module", "inbox").put("type", "list")

    fun inboxGet(id: String): JSONObject =
        JSONObject().put("module", "inbox").put("type", "get").put("id", id)

    fun inboxDone(id: String): JSONObject =
        JSONObject().put("module", "inbox").put("type", "done").put("id", id)

    fun lampGet(): JSONObject = JSONObject().put("module", "lamp").put("type", "get")

    fun lampSet(on: Boolean?, brightness: Int?, temp: Int?): JSONObject =
        JSONObject().put("module", "lamp").put("type", "set").apply {
            if (on != null) put("on", on)
            if (brightness != null) put("brightness", brightness)
            if (temp != null) put("temp", temp)
        }

    fun soundGet(): JSONObject = JSONObject().put("module", "sound").put("type", "get")

    fun soundVolume(volume: Int): JSONObject =
        JSONObject().put("module", "sound").put("type", "set").put("volume", volume)

    fun soundMute(muted: Boolean): JSONObject =
        JSONObject().put("module", "sound").put("type", "set").put("muted", muted)

    /** [what]: play-pause, next or previous. */
    fun soundPlayer(what: String): JSONObject =
        JSONObject().put("module", "sound").put("type", "player").put("do", what)

    fun powerGet(): JSONObject = JSONObject().put("module", "power").put("type", "get")

    /** [what]: lock, restart or off. */
    fun powerDo(what: String): JSONObject =
        JSONObject().put("module", "power").put("type", "do").put("what", what)
}
