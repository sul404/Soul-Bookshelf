package com.example.myapplication

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.content.pm.PackageManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class ForegroundLifecycleTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    @Test fun stopReleasesReaderWorkAndResumeReopensOnlyOnce() {
        var opens=0;var closes=0
        compose.setContent { ForegroundContent { DisposableEffect(Unit) { opens++;onDispose { closes++ } };Text("Visible") } }
        compose.waitForIdle()
        assertEquals(1,opens)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertEquals(1,closes)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(2,opens)
        assertEquals(1,closes)
    }
    @Test fun manifestHasNoTelemetryJobOrAlarmEntryPoints() {
        val context=compose.activity
        val info=context.packageManager.getPackageInfo(context.packageName,PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS)
        assertFalse(info.requestedPermissions.orEmpty().contains("android.permission.INTERNET"))
        assertFalse(info.services.orEmpty().any { it.name.contains("JobInfoScheduler") || it.name.contains("TransportBackendDiscovery") })
        assertFalse(info.receivers.orEmpty().any { it.name.contains("AlarmManagerScheduler") })
        assertFalse(info.providers.orEmpty().any { it.name.contains("MlKitInitProvider") })
    }
}
