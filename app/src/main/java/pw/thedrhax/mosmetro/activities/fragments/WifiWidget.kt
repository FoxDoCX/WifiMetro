package pw.thedrhax.mosmetro.activities.fragments

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.widget.RemoteViews
import pw.thedrhax.mosmetro.R
import pw.thedrhax.mosmetro.activities.ConnectionServiceActivity

class WifiWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) {
        val views=RemoteViews(c.packageName,R.layout.radio_widget)
        views.setTextViewText(R.id.radio_status,TravelWidget.wifi(c))
        val refresh=Intent(c,WifiWidget::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS,manager.getAppWidgetIds(ComponentName(c,WifiWidget::class.java)))
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        views.setOnClickPendingIntent(R.id.radio_status,PendingIntent.getBroadcast(c,340,refresh,flags))
        views.setOnClickPendingIntent(R.id.radio_connect,PendingIntent.getActivity(c,341,
            Intent(c,ConnectionServiceActivity::class.java).putExtra("force",true),flags))
        manager.updateAppWidget(ids,views)
    }
}
