package app.rigremote.remote

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import app.rigremote.RigApp

/** Home-screen widget: battery, live temperature and a Start/Stop button. */
class RigWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as RigApp
        manager.updateAppWidget(ids, RemoteSurfaces.widgetViews(context, app.remote.latest))
    }
}
