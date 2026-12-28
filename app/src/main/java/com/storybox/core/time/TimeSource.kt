package com.storybox.core.time

interface TimeSource {
    fun now(): Long
}

object SystemTimeSource : TimeSource {
    override fun now(): Long = System.currentTimeMillis()
}

class FixedTimeSource(var current: Long = 0L) : TimeSource {
    override fun now(): Long = current
}
