package dev.x3d.dayline.domain

import dev.x3d.dayline.domain.model.Lesson
import dev.x3d.dayline.domain.time.UntisDate
import dev.x3d.dayline.domain.time.UntisTime

data class LessonChange(val before: Lesson?, val after: Lesson)

fun interface LessonAlerts {
    fun post(change: LessonChange)
}

fun lessonChanges(
    cached: List<Lesson>,
    incoming: List<Lesson>,
    today: UntisDate = UntisDate.today(),
    now: UntisTime = UntisTime.now(),
): List<LessonChange> {
    if (cached.isEmpty()) return emptyList()
    val byId = cached.associateBy { it.id }
    // A substitution can replace the period ID. Only pair unambiguous slots.
    val ids = incoming.mapTo(mutableSetOf()) { it.id }
    val removed = cached.filter { it.id !in ids }.groupBy { it.date to it.start }
    val added = incoming.filter { it.id !in byId }.groupBy { it.date to it.start }
    return incoming.mapNotNull { next ->
        if (next.date < today || (next.date == today && next.end <= now)) return@mapNotNull null
        val slot = next.date to next.start
        val old = byId[next.id] ?: removed[slot]?.singleOrNull()?.takeIf { added[slot]?.size == 1 }
        val changed = when {
            old == null -> true
            old.isCancelled && next.isCancelled -> false
            else -> old.status != next.status || old.date != next.date ||
                old.start != next.start || old.end != next.end ||
                old.subjectLabel != next.subjectLabel || old.roomLabel != next.roomLabel ||
                old.teacherLabel != next.teacherLabel || old.substText != next.substText
        }
        if (changed) LessonChange(old, next) else null
    }
}
