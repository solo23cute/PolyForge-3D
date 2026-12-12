package com.example.crash

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Writes crash reports to app storage and shows them on the next start.
 *
 * A report is a text file with the time, the app version, the device, the
 * thread and the full stack trace. The app keeps the five newest files.
 */
object CrashReporter {

    private const val PREFS = "crash_reports"
    private const val KEY_SEEN = "seen_file"
    private const val DIR_NAME = "crashes"
    private const val MAX_FILES = 5

    private val installed = AtomicBoolean(false)

    /** Captures every uncaught exception, then lets the system handle it. */
    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { record(appContext, thread.name, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    /** The newest report, but only when the user has not seen it yet. */
    fun unreadReport(context: Context): File? {
        val file = latest(context) ?: return null
        val seen = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SEEN, null)
        return if (file.name == seen) null else file
    }

    fun markSeen(context: Context, file: File) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SEEN, file.name)
            .apply()
    }

    /** Opens the Android share sheet for one report file. */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "PolyForge 3D crash report")
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "Crash report", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share crash report"))
    }

    /** Writes one report. Safe to call from the crashing thread. */
    fun record(context: Context, threadName: String, error: Throwable): File? {
        return runCatching {
            val dir = dir(context).apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val file = File(dir, "crash_$stamp.txt")
            val stack = StringWriter().also { error.printStackTrace(PrintWriter(it)) }
            file.writeText(
                buildString {
                    appendLine("PolyForge 3D crash report")
                    appendLine("Time: ${Date()}")
                    appendLine("App: ${versionName(context)} (${versionCode(context)})")
                    appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                    appendLine("Thread: $threadName")
                    appendLine()
                    append(stack.toString())
                }
            )
            dir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(MAX_FILES)
                ?.forEach { it.delete() }
            file
        }.getOrNull()
    }

    /** Crashes the app shortly, so the crash dialog can be checked on a phone. */
    fun triggerTestCrash() {
        Handler(Looper.getMainLooper()).postDelayed(
            { throw IllegalStateException("Test crash from the Library screen") },
            500L
        )
    }

    internal fun clearAll(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun latest(context: Context): File? =
        dir(context).listFiles()?.maxByOrNull { it.lastModified() }

    private fun dir(context: Context) = File(context.filesDir, DIR_NAME)

    private fun versionName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
            .getOrNull() ?: "?"

    @Suppress("DEPRECATION")
    private fun versionCode(context: Context): Long =
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else info.versionCode.toLong()
        }.getOrDefault(0L)
}
