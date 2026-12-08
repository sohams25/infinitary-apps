package com.getinfinitary.android

import androidx.test.core.app.ApplicationProvider
import com.getinfinitary.android.tasks.Words
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * The app speaks every language the catalog has (docs/android-app.md, "One design system"), for a bug where a phone set to
 * Vietnamese showed English because the build's own list of languages left Vietnamese out.
 */
@RunWith(RobolectricTestRunner::class)
class CatalogWordsTest {
    // Gradle runs the app's tests from android/app; the catalog sits at the repository's root.
    private fun catalog(tag: String) = JSONObject(File("../../src/shared/i18n/messages/$tag/phone.json").readText())

    @Test
    fun eachCatalogLanguageShowsItsOwnWords() {
        for (tag in CATALOG_LANGUAGES) {
            RuntimeEnvironment.setQualifiers(if ('-' in tag) "b+${tag.replace('-', '+')}" else tag)
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            assertEquals(tag, catalog(tag).getString("phoneTabHome"), context.getString(R.string.phoneTabHome))
        }
    }

    @Test
    fun aPhoneInVietnameseIsWordedInVietnamese() {
        RuntimeEnvironment.setQualifiers("vi")
        val words = Words(ApplicationProvider.getApplicationContext())
        assertEquals("vi", words.language)
        assertEquals(catalog("vi").getString("phoneTabTasks"), words(R.string.phoneTabTasks))
    }
}
