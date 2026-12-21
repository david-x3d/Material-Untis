package dev.x3d.dayline.sync

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import dev.x3d.dayline.MainActivity
import dev.x3d.dayline.R
import dev.x3d.dayline.domain.LessonAlerts
import dev.x3d.dayline.domain.LessonChange
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class AndroidLessonAlerts(private val context: Context) : LessonAlerts {
    override fun post(change: LessonChange) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (!manager.areNotificationsEnabled()) return
        val channel = NotificationChannel(
            "timetable", context.getString(R.string.alert_channel), NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)
        val (old, lesson) = change
        val kind = when {
            lesson.isCancelled -> R.string.alert_cancel
            old?.isCancelled == true -> R.string.alert_back
            lesson.isIrregular || old != null && (old.teacherLabel != lesson.teacherLabel ||
                old.subjectLabel != lesson.subjectLabel) -> R.string.alert_sub
            else -> R.string.alert_change
        }
        val date = lesson.date.toLocalDate().format(
            DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(context.resources.configuration.locales[0]),
        )
        fun transition(from: String?, to: String): String =
            if (!lesson.isCancelled && from != null && from != to) "$from → $to" else to

        val title = "${context.getString(kind)} · $date · ${lesson.start.format()}"
        val body = buildList {
            add(transition(old?.subjectLabel, lesson.subjectLabel))
            if (lesson.roomLabel != "—" || old?.room != null) {
                add(context.getString(R.string.alert_room, transition(old?.roomLabel, lesson.roomLabel)))
            }
            if (!lesson.isCancelled && lesson.teacher != null) {
                add(transition(old?.teacherLabel, lesson.teacherLabel))
            }
            lesson.substText?.take(80)?.let { add(it) }
        }.joinToString(" · ")
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(lesson.id.toString(), 1, notification)
    }
}
