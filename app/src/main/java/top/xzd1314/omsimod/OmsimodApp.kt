// SPDX-License-Identifier: AGPL-3.0-only
package top.xzd1314.omsimod

import android.app.Application
import android.content.Context
import android.util.Log
import java.io.File

/** 崩溃兜底：把堆栈写到应用外部目录，并标记下次启动进入安全模式。 */
class OmsimodApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val dir = getExternalFilesDir(null) ?: filesDir
                File(dir, "crash.log").appendText(
                    "\n==== ${System.currentTimeMillis()} ====\n" + Log.getStackTraceString(error),
                )
                runCatching {
                    File("/storage/emulated/0/Download/omsipmxtool-crash.log").appendText(
                        "\n==== ${System.currentTimeMillis()} ====\n" + Log.getStackTraceString(error),
                    )
                }
                getSharedPreferences("omsimod", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("last_crash", true)
                    .putString("last_crash_trace", Log.getStackTraceString(error).take(6000))
                    .apply()
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
