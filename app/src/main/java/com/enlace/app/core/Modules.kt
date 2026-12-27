package com.enlace.app.core

import android.view.View
import com.enlace.app.MainActivity
import com.enlace.app.modules.actions.ActionsModule
import com.enlace.app.modules.inbox.InboxModule
import com.enlace.app.modules.lamp.LampModule
import com.enlace.app.modules.mic.MicModule
import com.enlace.app.modules.power.PowerModule
import com.enlace.app.modules.share.ShareModule
import com.enlace.app.modules.sound.SoundModule

/**
 * A feature of the link. Each one lives in its own package under modules/.
 *
 * To add one: create the package, implement this, and add it to [Modules.all]
 * (plus its manifest entries if it has a service or activity). The PC side is
 * a file in pc/src/enlace/modules/. A module the PC does not have is simply
 * not shown. See docs/modules.md.
 */
interface Module {
    /** The same name the PC module uses; it travels in every frame. */
    val name: String

    /** On a wide screen the cards go in two columns: this one goes in the second. */
    val second: Boolean get() = false

    /**
     * The module's card, or null if it has nothing to show now. Asked again whenever the PC comes or goes
     * ([MainActivity.online]): without the PC, most have nothing.
     */
    fun card(activity: MainActivity): View?

    /** A round button for the corner of the screen, or null. */
    fun corner(activity: MainActivity): View? = null

    /** The screen opened. The PC may not be there: only for what does without it. */
    fun open(activity: MainActivity) {}

    /** The PC has just been reached: bring what the card shows up to date. */
    fun refresh(activity: MainActivity) {}

    /** Every few seconds while the screen is open and the PC answers. */
    fun tick(activity: MainActivity) {}

    /** The screen is no longer seen. */
    fun leave(activity: MainActivity) {}
}

object Modules {
    val all: List<Module> = listOf(PowerModule, MicModule, ShareModule, InboxModule, LampModule, SoundModule, ActionsModule)
    /** What is offered to the PC in the handshake. */
    val names: List<String> get() = all.map { it.name }
}
