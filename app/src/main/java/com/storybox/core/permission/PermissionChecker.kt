package com.storybox.core.permission

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract

/**
 * 源文件可读性校验。SAF 权限按 tree（目录）授予，判断"文件所属 tree 是否仍持读权限"即可，
 * 无需逐个打开文件（120 集时逐条 openInputStream 会导致 10s+ 的打开延迟）。
 */
class PermissionChecker(private val context: Context) {

    /** 一次性读取当前仍持有的持久读权限（tree 或单独 document）。 */
    fun readableRoots(): List<Uri> = try {
        context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri }
    } catch (t: Throwable) {
        emptyList()
    }

    /** 单条判断：命中单独授权，或落在某个持久 tree 下，均视为可读。 */
    fun canRead(uri: Uri): Boolean = isReadable(readableRoots(), uri)

    /** 批量判断；不 openInputStream，IO 从 O(N) 次降到 O(1) 次。 */
    fun isReadable(roots: List<Uri>, uri: Uri): Boolean = roots.any { root ->
        if (root == uri) return@any true
        root.authority == uri.authority && isUnder(root, uri)
    }

    private fun isUnder(tree: Uri, file: Uri): Boolean = try {
        val treeId = DocumentsContract.getTreeDocumentId(tree)
        val fileId = DocumentsContract.getDocumentId(file)
        fileId == treeId || fileId.startsWith("$treeId/")
    } catch (t: Throwable) {
        false
    }
}