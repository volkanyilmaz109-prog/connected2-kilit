package com.volkan.c2mblocker

import android.app.Application
import com.volkan.core.AppConfig
import com.volkan.core.Core
import com.volkan.core.Healer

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
                partnerService = "com.volkan.voc2/com.volkan.voc2.C2LockService",
            )
        )
        VocdActions.register()
        // Faz 6: ADB izni verildiyse kendini (ve istenirse diğer uygulamayı) onar.
        Healer.install(this)
    }
}
