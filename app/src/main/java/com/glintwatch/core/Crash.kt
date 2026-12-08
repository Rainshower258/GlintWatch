package com.glintwatch.core

/** 模块故障写入本地日志，只有调试构建启用 logcat 镜像。 */
object Crash {
    const val TAG = "GlintWatch"

    fun log(module: String, t: Throwable) {
        AppLog.e(module, "未预期异常", t)
    }

    fun describe(t: Throwable): String =
        "${t.javaClass.simpleName}: ${t.message ?: "无详细信息"}"
}
