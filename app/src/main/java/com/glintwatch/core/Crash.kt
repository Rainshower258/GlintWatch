package com.glintwatch.core

import com.glintwatch.R
import com.glintwatch.i18n.msg

/** 模块故障写入本地日志，只有调试构建启用 logcat 镜像。 */
object Crash {
    const val TAG = "GlintWatch"

    fun log(module: String, t: Throwable) {
        AppLog.e(module, msg(R.string.crash_unexpected_error), t)
    }

    fun describe(t: Throwable): String =
        "${t.javaClass.simpleName}: ${t.message ?: msg(R.string.crash_no_details)}"
}
