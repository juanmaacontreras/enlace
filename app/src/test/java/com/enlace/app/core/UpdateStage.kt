package com.enlace.app.core

import android.app.Activity
import android.os.SystemClock

/** Puts the update card in one of its steps, for the drawn screens. [percent] null: not downloading yet. */
object UpdateStage {
    fun show(activity: Activity, version: Long, percent: Int?) {
        UpdateCard.offered = version
        UpdateCard.step = if (percent == null) UpdateCard.Step.NEW else UpdateCard.Step.DOWNLOADING
        UpdateCard.percent = percent ?: 0
        UpdateCard.show(activity, UpdateCard.Look.SYSTEM)
    }

    fun quiet() { UpdateCard.askedAt = SystemClock.elapsedRealtime().coerceAtLeast(1) }

    fun clear() {
        UpdateCard.offered = 0
        UpdateCard.step = UpdateCard.Step.NEW
    }
}
