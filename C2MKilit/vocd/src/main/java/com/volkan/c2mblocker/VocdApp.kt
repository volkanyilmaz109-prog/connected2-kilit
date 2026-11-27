package com.volkan.c2mblocker

import android.app.Application
import com.volkan.core.AppConfig
import com.volkan.core.Core

class VocdApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Core.init(
            AppConfig(
                // 4.0'dan beri bu ad: şifre ve ayarlar bunda saklı, değiştirme.
                prefsName = "c2m_blocker",
                serviceClass = BlockerService::class.java,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                releaseTagPrefix = "v",
                apkPrefix = "VOCD-",
            )
        )
        VocdActions.register()
    }
}
