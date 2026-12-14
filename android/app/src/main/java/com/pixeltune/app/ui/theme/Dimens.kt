package com.pixeltune.app.ui.theme

import androidx.compose.ui.unit.dp

/** 统一的间距与圆角，避免各页面各写一套。 */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 28.dp
}

object Radius {
    val sm = 10.dp
    val md = 14.dp
    val lg = 18.dp
    val xl = 24.dp
}

/** 平板 / 横屏时限制内容宽度，避免一行拉得太长。 */
val ContentMaxWidth = 640.dp
