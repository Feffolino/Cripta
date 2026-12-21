package com.cripta.app.ui.viewer

import android.app.Application
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.view.OrientationEventListener.ORIENTATION_UNKNOWN
import androidx.activity.ComponentActivity
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MenuOrientationTest {
    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()

    @Before
    fun addAccelerometer() {
        val sensors = RuntimeEnvironment.getApplication().getSystemService(SensorManager::class.java)
        shadowOf(sensors).addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
    }

    private fun menu(landscape: Boolean = false) = MenuOrientation(activity, landscape)

    private fun settle(millis: Long = 1_500) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    /** What the player does for a landscape video. */
    private fun playLandscapeVideo() {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    @Test
    fun flatPhoneGetsTheOrientationOfBeforeUntilItIsHeld() {
        val menu = menu()
        playLandscapeVideo()
        menu.onOrientationChanged(270)
        menu.onOrientationChanged(ORIENTATION_UNKNOWN)

        menu.close()
        settle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)

        menu.onOrientationChanged(2)
        settle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun menusOpenedSidewaysComeBackSideways() {
        val menu = menu(landscape = true)
        playLandscapeVideo()

        menu.close()

        assertEquals(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE, activity.requestedOrientation)
    }

    @Test
    fun heldPhoneIsFollowedAtOnce() {
        val menu = menu()
        playLandscapeVideo()
        menu.onOrientationChanged(270)

        menu.close()

        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)
    }

    @Test
    fun aShortLiftIsNotTakenAsHeld() {
        val menu = menu()
        menu.close()

        menu.onOrientationChanged(90)
        settle(200)
        menu.onOrientationChanged(ORIENTATION_UNKNOWN)
        settle()

        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
    }

    @Test
    fun anEarlierVisitDoesNotUndoALaterPlayer() {
        val menu = menu()
        menu.close()
        playLandscapeVideo()

        menu.onOrientationChanged(90)
        settle()

        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
    }
}
