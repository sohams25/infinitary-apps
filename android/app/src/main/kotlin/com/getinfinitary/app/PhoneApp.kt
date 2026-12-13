package com.getinfinitary.app

import android.app.Application
import com.getinfinitary.kit.PhoneFormats
import com.getinfinitary.kit.PhoneWords
import com.getinfinitary.kit.PhoneSaved
import kotlinx.coroutines.MainScope

/**
 * The process: the kit reads its words from the app's resources and its dates' patterns from Android's, and one
 * PhoneHome outlives each activity.
 */
class PhoneApp : Application() {
    lateinit var home: PhoneHome
        private set
    lateinit var appearance: PhoneAppearance
        private set
    lateinit var saved: PhoneSaved
        private set

    override fun onCreate() {
        super.onCreate()
        PhoneWords.source = ResourceWords(resources, packageName)
        PhoneFormats.skeletons = { skeleton, locale -> android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton) }
        saved = PreferencesSaved(this)
        appearance = PhoneAppearance(saved)
        home = PhoneHome(this, MainScope(), packageManager.getPackageInfo(packageName, 0).versionName) {
            saved.read(PhoneHome.ASKED_NOTIFICATIONS) != null
        }
    }
}
