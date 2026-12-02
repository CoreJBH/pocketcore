package com.corejbh.pocketcore.core

import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screen privacy setting (versionCode 30).
 *
 * The flag itself is the window's, but the two things that can be wrong without
 * a phone are decided here: that a store nobody has touched keeps the screens
 * hidden, and that the setting maps to `FLAG_SECURE` and to nothing else.
 *
 * The default is the part that matters. A user who never opens SETTINGS has a
 * descriptor and a balance on screen, and the recent-apps thumbnail is a picture
 * of the app that outlives it - so the protection has to be the state the app
 * starts in, with the switch as the way out of it.
 */
class ScreenPrivacyTest {

    @Test
    fun theDefaultSettingHidesTheScreens() {
        assertTrue(NodeSettingsState().screenPrivacy)
    }

    @Test
    fun theSettingIsTheOnlyThingThatChangesTheFlag() {
        assertEquals(WindowManager.LayoutParams.FLAG_SECURE, secureWindowFlag(true))
        assertEquals(0, secureWindowFlag(false))
    }

    @Test
    fun theSettingTravelsWithTheRestOfTheState() {
        // A state built from a stored choice carries it, so the activity that
        // watches the settings sees the change without another read.
        assertEquals(false, NodeSettingsState(screenPrivacy = false).screenPrivacy)
        assertEquals(true, NodeSettingsState(network = BitcoinNetwork.SIGNET).screenPrivacy)
    }
}
