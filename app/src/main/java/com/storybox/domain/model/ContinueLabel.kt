package com.storybox.domain.model

enum class ContinueKind { NONE, CONTINUE, FINISHED }

/**
 * 续播入口的结构化描述，文案由 UI 用字符串资源渲染。
 * [trackIndex] 为专辑内 1 基序号。
 */
data class ContinueLabel(
    val kind: ContinueKind,
    val trackIndex: Int? = null,
    val positionMs: Long = 0L
)
