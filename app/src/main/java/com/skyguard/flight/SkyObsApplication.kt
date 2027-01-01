package com.skyguard.flight

import android.app.Application
import android.content.res.Configuration

class SkyObsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FeedSettings.load(this)
        val budget = RequestBudgetInterceptor(this)
        VariFlightDirectClient.onRequest = budget::recordExternalRequest
        VariFlightDirectClient.insightAllowed = {
            budget.monthlyQuotaRows().any { it.key == "variflight_mcp" && it.used < it.limit }
        }
        weatherRequestObserver = budget::recordExternalRequest
        appLanguageLocale = resources.configuration.locales[0]
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        appLanguageLocale = newConfig.locales[0]
    }
}
