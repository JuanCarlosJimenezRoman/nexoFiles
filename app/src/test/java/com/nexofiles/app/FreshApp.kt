package com.nexofiles.app

import android.os.Looper
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.lifecycle.ViewModelProvider
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowEnvironment

/** Prepares what Robolectric does not reset between tests. Must run before the activity starts. */
open class FreshApp : ExternalResource() {
    override fun before() {
        // Android's permission check expects a shared volume.
        ShadowEnvironment.addExternalDir("shared")
        // androidx caches the first Application, with its data folder, for the whole process.
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
    }
}

/** Wait for background work. Robolectric delivers its results to the main thread only when asked. */
fun ComposeTestRule.waitFor(what: String, condition: () -> Boolean) = waitUntil(what, 15_000) {
    shadowOf(Looper.getMainLooper()).idle()
    condition()
}
