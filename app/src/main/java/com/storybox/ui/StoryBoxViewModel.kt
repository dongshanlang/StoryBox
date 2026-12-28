package com.storybox.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.storybox.AppContainer

/** 由 MainActivity 在内容根部提供，仅用于给 ViewModel 注入依赖。 */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> {
    error("AppContainer 未提供")
}

/**
 * 统一的 ViewModel 工厂辅助：按 key 从当前 ViewModelStoreOwner 获取或创建 ViewModel。
 * 所有 ViewModel 通过 AppContainer 拿依赖，不直接访问数据库或 ExoPlayer。
 */
@androidx.compose.runtime.Composable
inline fun <reified VM : ViewModel> storyBoxViewModel(
    key: String? = null,
    noinline creator: (AppContainer) -> VM
): VM {
    val container = LocalAppContainer.current
    return viewModel(
        key = key,
        factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return creator(container) as T
            }
        }
    )
}
