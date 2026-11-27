package com.volkan.core

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * Cihaz yöneticisi. Hiçbir yetkiyi kullanmaz (tek policy force-lock, çağrılmaz); etkin cihaz
 * yöneticisi olan uygulama yönetici yetkisi kaldırılmadan sistem tarafından kaldırılamaz.
 * Yetkiyi kaldırma ekranını (DeviceAdminAdd) sıkı mod korur.
 */
class GuardAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        GuardEngine.noteAdminEnabled()
        EventLog.log(context, EventLog.INFO, context.packageName, null, "cihaz yöneticisi", null, "etkinleşti")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        context.getString(R.string.core_admin_disable_warning, context.getString(R.string.app_name))

    override fun onDisabled(context: Context, intent: Intent) {
        EventLog.log(context, EventLog.GUARD, context.packageName, null, "cihaz yöneticisi", null, "kaldırıldı")
    }
}
