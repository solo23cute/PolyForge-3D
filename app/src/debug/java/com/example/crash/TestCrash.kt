package com.example.crash

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/** Debug builds only: a long press crashes the app on purpose. */
fun Modifier.testCrashOnLongPress(): Modifier = pointerInput(Unit) {
    detectTapGestures(
        onLongPress = {
            Handler(Looper.getMainLooper()).post {
                throw IllegalStateException("Test crash from the Library screen")
            }
        }
    )
}
