package com.avafli.avaflisdk

import android.content.Context
import com.avafli.avaflisdk.storage.PreferencesStorage
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3.4.2: the drawer-on-screen report is sent once per local day; the mark
 * lives in preferences and is cleared on rejoin like the other daily marks.
 */
class DrawerViewReportingTest {

    private fun prefs(): PreferencesStorage {
        val sharedPrefs = InMemorySharedPreferences()
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.packageName } returns "com.example.app"
        every { context.getSharedPreferences(any(), any()) } returns sharedPrefs
        return PreferencesStorage(context)
    }

    @Test
    fun `report is due with no mark or a mark from another day, not twice a day`() {
        assertTrue(Avafli.drawerViewReportDue(null, "2026-12-10"))
        assertTrue(Avafli.drawerViewReportDue("2026-12-09", "2026-12-10"))
        assertFalse(Avafli.drawerViewReportDue("2026-12-10", "2026-12-10"))
    }

    @Test
    fun `the mark round-trips and is cleared on rejoin`() {
        val prefs = prefs()
        assertNull(prefs.getLastDrawerSeenDay())
        prefs.saveLastDrawerSeenDay("2026-12-10")
        assertEquals("2026-12-10", prefs.getLastDrawerSeenDay())
        prefs.clearForRejoin()
        assertNull(prefs.getLastDrawerSeenDay())
    }

    @Test
    fun `an uninitialised SDK ignores the call`() {
        Avafli.resetForTests()
        Avafli.noteExperienceShown()   // no api, no prefs: must not throw
    }
}
