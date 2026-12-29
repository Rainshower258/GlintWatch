package com.glintwatch

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.StrictMode
import android.util.Log
import com.glintwatch.core.AppLog
import com.glintwatch.i18n.LanguageSettings
import com.glintwatch.i18n.msg

/**
 * 全局初始化与异常兜底：
 * - 启动全局持久化日志中心（默认全保留 + 20MB 软熔断）；
 * - 任何未捕获异常先同步落盘日志再交给系统默认处理器。
 */
class GlintWatchApp : Application() {
    internal lateinit var languages: LanguageSettings
        private set

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::languages.isInitialized) languages.refresh()
    }

    override fun onCreate() {
        super.onCreate()
        languages = LanguageSettings(this)
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val logHub = AppLog.init(this, mirrorToLogcat = debuggable)
        logHub.i("app", msg(R.string.app_glintwatch_started))
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            if (debuggable) Log.e(TAG, msg(R.string.app_uncaught_exception_on_thread, t.name), e)
            logHub.flushCrash(t.name, e)
            prev?.uncaughtException(t, e)
        }
        // 仅 debug 包：主线程磁盘/网络访问、未关闭的资源、泄漏的注册等只记日志（logcat 标签 StrictMode）。
        // 用 FLAG_DEBUGGABLE 判断，避免为此打开 AGP 9 默认关闭的 BuildConfig。
        if (debuggable) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectAll().penaltyLog().build())
        }
    }

    companion object {
        const val TAG = "GlintWatch"
    }
}
