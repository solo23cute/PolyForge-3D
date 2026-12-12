package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.crash.CrashReporter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CrashReporterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        CrashReporter.clearAll(context)
    }

    @After
    fun tearDown() {
        CrashReporter.clearAll(context)
    }

    @Test
    fun recordsCrashWithDeviceAndStackTrace() {
        val error = IllegalStateException("ArFloorController failed")

        val file = CrashReporter.record(context, "AR render thread", error)

        assertNotNull(file)
        assertTrue(file!!.exists())
        val text = file.readText()
        assertTrue(text.contains("PolyForge 3D crash report"))
        assertTrue(text.contains("Thread: AR render thread"))
        assertTrue(text.contains("IllegalStateException: ArFloorController failed"))
        assertEquals(file.name, CrashReporter.unreadReport(context)?.name)
    }

    @Test
    fun seenReportIsNotShownAgain() {
        val file = CrashReporter.record(context, "main", RuntimeException("boom"))!!

        CrashReporter.markSeen(context, file)

        assertNull(CrashReporter.unreadReport(context))
    }

    @Test
    fun keepsOnlyNewestFiveReports() {
        repeat(7) { index ->
            CrashReporter.record(context, "main", RuntimeException("crash $index"))!!
            Thread.sleep(2)
        }

        val dir = java.io.File(context.filesDir, "crashes")
        assertEquals(5, dir.listFiles()?.size)
    }
}
