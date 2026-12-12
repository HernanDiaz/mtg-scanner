package com.hernan.mtgscanner.ui

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator
import com.hernan.mtgscanner.data.appContext

private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
private val vibrator by lazy { runCatching { appContext.getSystemService(Vibrator::class.java) }.getOrNull() }

/** Pitido y vibración al añadir una carta; si fallan (sin altavoz o vibrador, en pruebas), la carta se añade igual. */
actual fun scanFeedback(needsReview: Boolean) {
    runCatching { tone?.startTone(if (needsReview) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, 120) }
    runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)) }
}
