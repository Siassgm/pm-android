package planner

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** A task. A project is simply a node that has children. Everything optional is null by default. */
data class Node(
    val id: String,
    val title: String,
    val parentId: String? = null,
    val order: Double = 0.0,
    val estimateMin: Int? = null,
    val priority: Int? = null,
    val deadline: Instant? = null,
    val doneAt: Instant? = null,
    /** Default notification for new entries: signed minutes relative to start (-20 = 20 min before). */
    val notify: Int? = null,
    val updatedAt: Instant = Instant.EPOCH,
    val deletedAt: Instant? = null,
)

data class Dependency(val nodeId: String, val dependsOnId: String)

/** A template that generates timeline entries. Local wall-clock times; end <= start means it ends next day. */
data class Routine(
    val id: String,
    val nodeId: String,
    val days: Set<DayOfWeek>,
    val start: LocalTime,
    val end: LocalTime,
    val startsOn: LocalDate,
    val endsOn: LocalDate? = null,
    val updatedAt: Instant = Instant.EPOCH,
    val deletedAt: Instant? = null,
)

enum class EntryStatus { PLANNED, DONE, SKIPPED }

/** A concrete placement on the timeline. The only thing the views read. */
data class TimelineEntry(
    val id: String,
    val nodeId: String,
    val startAt: Instant,
    val endAt: Instant,
    /** Signed minutes relative to startAt; null = no notification. */
    val notify: Int? = null,
    val routineId: String? = null,
    val modified: Boolean = false,
    val status: EntryStatus = EntryStatus.PLANNED,
    val updatedAt: Instant = Instant.EPOCH,
    val deletedAt: Instant? = null,
)

data class Settings(
    val zone: ZoneId,
    val horizonWeeks: Int = 6,
    val topUpBelowWeeks: Int = 2,
)

data class EligibleItem(
    val node: Node,
    /** Already has a future planned entry. */
    val placed: Boolean,
    /** Has a planned entry that ended in the past. */
    val carriedOver: Boolean,
    /** Nearest ancestor that has a routine, so the UI can group the task under it. */
    val routineGroupNodeId: String?,
)

data class RoutineChange(
    val toUpsert: List<TimelineEntry>,
    /** Ids to soft-delete (set deleted_at and updated_at). */
    val toSoftDelete: List<String>,
)

data class ScheduledNotification(val entryId: String, val nodeId: String, val at: Instant)
