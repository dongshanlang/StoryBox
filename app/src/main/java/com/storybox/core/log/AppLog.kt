package com.storybox.core.log

import android.util.Log

object AppLog {
    private fun log(level: Int, tag: String, message: String, throwable: Throwable?) {
        try {
            when (level) {
                0 -> if (throwable != null) Log.d(tag, message, throwable) else Log.d(tag, message)
                1 -> if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
                else -> if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
            }
        } catch (_: Throwable) {
            println("[$tag] $message${throwable?.let { ": ${it.message}" } ?: ""}")
        }
    }

    fun d(tag: String, message: String) = log(0, tag, message, null)
    fun w(tag: String, message: String, throwable: Throwable? = null) = log(1, tag, message, throwable)
    fun e(tag: String, message: String, throwable: Throwable? = null) = log(2, tag, message, throwable)
}
