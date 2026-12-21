package dev.x3d.dayline

import dev.x3d.dayline.domain.LessonChange
import dev.x3d.dayline.domain.lessonChanges
import dev.x3d.dayline.domain.model.*
import dev.x3d.dayline.domain.time.UntisDate
import dev.x3d.dayline.domain.time.UntisTime
import org.junit.Assert.*
import org.junit.Test

class LessonChangesTest {
    private val day = UntisDate(20261105)
    private val lesson = Lesson(
        1L, day, UntisTime(800), UntisTime(845), NamedRef(1, "D", "Deutsch"),
        null, NamedRef(2, "101", ""), null, LessonStatus.NORMAL, LessonType.LESSON, null, null, null,
    )
    private val cancelled = lesson.copy(status = LessonStatus.CANCELLED)

    @Test fun silentBaselineAndPast() {
        assertTrue(lessonChanges(emptyList(), listOf(cancelled), day, UntisTime(700)).isEmpty())
        assertTrue(lessonChanges(listOf(lesson), listOf(cancelled), day, lesson.end).isEmpty())
    }

    @Test fun cancellationAndReinstatement() {
        fun diff(a: Lesson, b: Lesson) = lessonChanges(listOf(a), listOf(b), day, UntisTime(700))
        assertEquals(LessonChange(lesson, cancelled), diff(lesson, cancelled).single())
        assertTrue(diff(cancelled, cancelled).isEmpty())
        assertEquals(LessonChange(cancelled, lesson), diff(cancelled, lesson).single())
    }

    @Test fun replacementAndRoomChange() {
        val moved = lesson.copy(room = NamedRef(3, "202", ""))
        val replacement = moved.copy(id = 2L, subject = NamedRef(4, "M", "Mathe"))
        for (next in listOf(moved, replacement)) {
            val changes = lessonChanges(listOf(lesson), listOf(next), day, UntisTime(700))
            assertEquals(LessonChange(lesson, next), changes.single())
        }
    }
}
