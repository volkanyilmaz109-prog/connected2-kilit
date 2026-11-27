package com.volkan.voc2

import android.os.Bundle
import android.os.StrictMode
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.volkan.core.ui.C2MTheme
import com.volkan.core.ui.CoreApp
import com.volkan.voc2.ui.Voc2Panel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (BuildConfig.DEBUG) {
            // Yalnızca debug: arayüz iş parçacığındaki disk erişimini logcat'e yaz (çökertmez).
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().penaltyLog().build()
            )
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Şifre ekran görüntüsüne ve son uygulamalar önizlemesine düşmesin.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            C2MTheme {
                CoreApp { onLock -> Voc2Panel(onLock) }
            }
        }
    }
}
