package com.enlace.app

import com.enlace.app.modules.mic.MicProvider
import com.enlace.app.modules.mic.MicService
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** contract/inicio.json, the half of here. */
@RunWith(RobolectricTestRunner::class)
class InicioContractTest {
    private val contract = JSONObject(File("../contract/inicio.json").readText())

    @Test fun `Inicio is told what it expects`() {
        val states = contract.getJSONObject("states")
        assertEquals(MicService.State.entries.map { it.name }.toSet(), states.keys().asSequence().toSet())
        for (state in MicService.State.entries) assertEquals(states.getJSONObject(state.name).toString(), MicProvider.state(state).toString())
        assertEquals(contract.getString("authority"), MicProvider.AUTHORITY)
        assertEquals(contract.getJSONObject("caller").getString("package"), MicProvider.INICIO)
        assertEquals(contract.getJSONObject("caller").getString("sha256"), MicProvider.KEY)
        assertEquals(contract.getJSONObject("changed").getString("broadcast"), MicProvider.CHANGED)
    }

    @Test fun `nobody else is answered`() {
        val provider = Robolectric.setupContentProvider(MicProvider::class.java, MicProvider.AUTHORITY)
        assertThrows(SecurityException::class.java) { provider.call("state", null, null) }
        assertThrows(SecurityException::class.java) { provider.call("toggle", null, null) }
    }
}
