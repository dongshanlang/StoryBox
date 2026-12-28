package com.storybox.data.file

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.storybox.core.log.AppLog

/**
 * SAF tree 授权记录：持久化 URI 权限并记录已导入过的根目录（上限内的浅备份）。
 * 权限丢失时读取方通过 [isReadable] 判定并提示重新授权。
 */
class SafPermissionStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun roots(): Set<String> =
        prefs.getStringSet(KEY_ROOTS, emptySet())?.toSet() ?: emptySet()

    fun persist(uri: Uri): Boolean {
        return try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            val updated = roots() + uri.toString()
            prefs.edit().putStringSet(KEY_ROOTS, updated).apply()
            true
        } catch (e: SecurityException) {
            AppLog.e(TAG, "takePersistableUriPermission failed", e)
            false
        } catch (e: Exception) {
            AppLog.e(TAG, "persist uri permission failed", e)
            false
        }
    }

    fun remove(uri: Uri) {
        val updated = roots() - uri.toString()
        prefs.edit().putStringSet(KEY_ROOTS, updated).apply()
        try {
            context.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: SecurityException) {
            AppLog.w(TAG, "releasePersistableUriPermission failed", e)
        }
    }

    fun persistedRoots(): List<Uri> = roots().map { Uri.parse(it) }

    /** 启动校验：仍持有持久读权限的根目录。 */
    fun validRoots(): List<Uri> {
        val persisted = try {
            context.contentResolver.persistedUriPermissions
        } catch (e: Exception) {
            AppLog.e(TAG, "read persistedUriPermissions failed", e)
            emptyList()
        }
        return persistedRoots().filter { uri ->
            persisted.any { it.uri == uri && it.isReadPermission }
        }
    }

    companion object {
        private const val TAG = "SafPermissionStore"
        private const val PREFS_NAME = "saf_permissions"
        private const val KEY_ROOTS = "roots"
    }
}
