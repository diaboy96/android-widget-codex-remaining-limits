package app.codexusage.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() = scope.cancel()

    private fun repo() = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "s.preferences_pb") })

    @Test
    fun defaults() = runBlocking {
        val s = repo().current()
        assertEquals(15, s.syncIntervalMinutes)
        assertFalse("notifications must be opt-in", s.notificationsEnabled)
        assertEquals(setOf(20, 10, 0), s.thresholds)
        assertEquals(ThemeMode.SYSTEM, s.theme)
        assertTrue(s.showDot)
        assertFalse(s.widgetShowAdditional)
    }

    @Test
    fun persistsChanges() = runBlocking {
        val r = repo()
        r.setSyncInterval(60)
        r.setTheme(ThemeMode.DARK)
        r.setThresholds(setOf(50, 5))
        r.setNotificationsEnabled(true)
        val s = r.current()
        assertEquals(60, s.syncIntervalMinutes)
        assertEquals(ThemeMode.DARK, s.theme)
        assertEquals(setOf(50, 5), s.thresholds)
        assertTrue(s.notificationsEnabled)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsupportedInterval() = runBlocking {
        repo().setSyncInterval(5)
    }
}
