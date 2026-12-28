package com.storybox.core.permission

import android.content.Context
import android.net.Uri

class PermissionChecker(private val context: Context) {
    fun canRead(uri: Uri): Boolean {
        return try {
            val persisted = context.contentResolver.persistedUriPermissions
            if (persisted.any { it.uri == uri && it.isReadPermission }) return true
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (t: Throwable) {
            false
        }
    }
}
