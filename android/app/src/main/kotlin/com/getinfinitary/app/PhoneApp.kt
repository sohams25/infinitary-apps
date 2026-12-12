package com.getinfinitary.app

import android.app.Application
import androidx.glance.appwidget.updateAll
import com.getinfinitary.kit.PhoneFormats
import com.getinfinitary.kit.PhoneWords
import com.getinfinitary.kit.PhoneSaved
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.withContext

/**
 * The process: the kit reads its words from the app's resources and its dates' patterns from Android's, and one
 * PhoneHome outlives each activity. The widget's record is written from it, whichever window shows.
 */
class PhoneApp : Application() {
    lateinit var home: PhoneHome
        private set
    lateinit var appearance: PhoneAppearance
        private set
    lateinit var saved: PhoneSaved
        private set
    lateinit var glance: GlanceWriter
        private set

    override fun onCreate() {
        super.onCreate()
        PhoneWords.source = ResourceWords(resources, packageName)
        PhoneFormats.skeletons = { skeleton, locale -> android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton) }
        saved = PreferencesSaved(this)
        appearance = PhoneAppearance(saved)
        val scope = MainScope()
        CardFileStore.clearLeftovers(this, scope)
        home = PhoneHome(this, scope, packageManager.getPackageInfo(packageName, 0).versionName) {
            saved.read(PhoneHome.ASKED_NOTIFICATIONS) != null
        }
        val store = GlanceStore(this)
        glance = GlanceWriter(MainScope(), home.screen, appearance, keep = { record ->
            withContext(Dispatchers.IO) { store.write(record) }
            GlanceWidget().updateAll(this@PhoneApp)
        })
    }
}
