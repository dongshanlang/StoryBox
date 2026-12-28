package com.storybox.data.file

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.storybox.core.log.AppLog
import com.storybox.domain.repository.SourceFileDeleter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 物理删除源音频文件的唯一实现：仅在家长显式勾选“同时删除源音频文件”并二次确认后调用。
 * 只允许通过 DocumentsContract 删除外部存储 provider 或已持久授权 tree 下的文档；file:// 一律拒绝。
 */
class AndroidSourceFileDeleter(
    private val context: Context,
    private val permissionStore: SafPermissionStore
) : SourceFileDeleter {

    override suspend fun delete(uri: String): Boolean = withContext(Dispatchers.IO) {
        val parsed = try {
            Uri.parse(uri)
        } catch (e: Exception) {
            AppLog.e(TAG, "parse uri failed", e)
            return@withContext false
        }
        if (parsed.scheme != ContentResolver.SCHEME_CONTENT) return@withContext false
        if (!isAllowedAuthority(parsed)) {
            AppLog.w(TAG, "delete rejected: authority not allowed")
            return@withContext false
        }
        try {
            if (!DocumentsContract.isDocumentUri(context, parsed)) return@withContext false
            DocumentsContract.deleteDocument(context.contentResolver, parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "deleteSourceFile failed", e)
            false
        }
    }

    private fun isAllowedAuthority(uri: Uri): Boolean {
        val authority = uri.authority ?: return false
        if (authority == EXTERNAL_STORAGE_AUTHORITY) return true
        return permissionStore.persistedRoots().any { it.authority == authority }
    }

    companion object {
        private const val TAG = "AndroidSourceFileDeleter"
        private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    }
}
