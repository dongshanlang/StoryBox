package com.storybox.core.result

sealed interface AppResult<out T> {
    data class Ok<T>(val data: T) : AppResult<T>
    data class Err(
        val code: ErrorCode,
        val message: String,
        val cause: Throwable? = null
    ) : AppResult<Nothing>
}

enum class ErrorCode { IO, PERMISSION, DB, DECODE, UNKNOWN }
