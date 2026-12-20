package dev.jdtech.jellyfin.di

import android.app.Application
import android.content.Context
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** CE (#1240): the poster size [AppPreferencesInterfaceSettings] reads from its preference. */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class AppPreferencesInterfaceSettingsTest {
    private val stored =
        RuntimeEnvironment.getApplication().getSharedPreferences("interface", Context.MODE_PRIVATE)
    private val settings = AppPreferencesInterfaceSettings(AppPreferences(stored))

    @Test
    fun `the poster size is medium when nothing is stored`() = runTest {
        assertEquals(PosterSize.MEDIUM, settings.posterSize.first())
    }

    @Test
    fun `the poster size reads its preference`() = runTest {
        stored.edit().putString("pref_poster_size", "small").commit()

        assertEquals(PosterSize.SMALL, settings.posterSize.first())
    }

    @Test
    fun `an unknown poster size is medium`() = runTest {
        stored.edit().putString("pref_poster_size", "huge").commit()

        assertEquals(PosterSize.MEDIUM, settings.posterSize.first())
    }
}
