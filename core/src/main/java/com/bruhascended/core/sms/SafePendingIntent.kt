package com.bruhascended.core.sms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Drop-in replacements for the PendingIntent factories, called from the android-smsmms library
 * after the build rewrites its bytecode (see buildSrc PendingIntentFlagsFactory). Android 12+
 * rejects PendingIntents that state neither FLAG_IMMUTABLE nor FLAG_MUTABLE. The library only
 * reads its own extras and the result code, so immutable intents keep its behaviour.
 */
object SafePendingIntent {
    private const val MUTABILITY = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_MUTABLE

    private fun withMutability(flags: Int) =
        if (flags and MUTABILITY != 0) flags else flags or PendingIntent.FLAG_IMMUTABLE

    @JvmStatic
    fun getBroadcast(context: Context, requestCode: Int, intent: Intent, flags: Int): PendingIntent =
        PendingIntent.getBroadcast(context, requestCode, intent, withMutability(flags))

    @JvmStatic
    fun getService(context: Context, requestCode: Int, intent: Intent, flags: Int): PendingIntent =
        PendingIntent.getService(context, requestCode, intent, withMutability(flags))

    @JvmStatic
    fun getActivity(context: Context, requestCode: Int, intent: Intent, flags: Int): PendingIntent =
        PendingIntent.getActivity(context, requestCode, intent, withMutability(flags))
}
