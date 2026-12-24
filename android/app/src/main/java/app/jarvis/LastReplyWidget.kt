package app.jarvis

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home screen widget that shows Crimson's last reply. Tapping it opens the app. */
class LastReplyWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, build(context))
    }

    companion object {
        fun build(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.crimson_last_widget)
            val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
            val text = p.getString("last_reply", "") ?: ""
            v.setTextViewText(R.id.last_text, if (text.isBlank()) ctx.getString(R.string.last_empty) else text)
            val i = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            v.setOnClickPendingIntent(
                R.id.last_root,
                PendingIntent.getActivity(ctx, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
            return v
        }

        fun refresh(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, LastReplyWidget::class.java))
            for (id in ids) m.updateAppWidget(id, build(ctx))
        }
    }
}
