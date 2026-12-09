package com.easyswipe.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** 1x1 홈 화면 위젯: 누를 때마다 스크롤 버튼을 시작/종료한다. */
public class SwipeWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) manager.updateAppWidget(id, build(context));
    }

    static void updateAll(Context context) {
        AppWidgetManager m = AppWidgetManager.getInstance(context);
        int[] ids = m.getAppWidgetIds(new ComponentName(context, SwipeWidget.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews v = build(context);
        for (int id : ids) m.updateAppWidget(id, v);
    }

    private static RemoteViews build(Context c) {
        boolean on = Control.isShowing(c);
        int color = on ? Prefs.color(c) : 0xFF8A8A8A;

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setInt(R.id.widget_circle, "setColorFilter", color);
        v.setInt(R.id.widget_arrows, "setColorFilter", on ? Prefs.contrastColor(color) : 0xFFE0E0E0);
        v.setTextViewText(R.id.widget_label, Lang.s(c, on ? R.string.widget_on : R.string.widget_off));

        Intent i = new Intent(c, ToggleActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        PendingIntent pi = PendingIntent.getActivity(c, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        v.setOnClickPendingIntent(R.id.widget_root, pi);
        return v;
    }
}
