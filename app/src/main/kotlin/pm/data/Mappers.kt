package pm.data

import planner.*
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private fun Long?.inst() = this?.let { Instant.ofEpochMilli(it) }
private fun Instant?.ms() = this?.toEpochMilli()

fun NodeEntity.toDomain() = Node(id, title, parentId, sortOrder, estimateMin, priority, deadline.inst(), doneAt.inst(), notify, Instant.ofEpochMilli(updatedAt), deletedAt.inst())
fun Node.toEntity() = NodeEntity(id, parentId, title, order, estimateMin, priority, deadline.ms(), doneAt.ms(), notify, updatedAt.toEpochMilli(), deletedAt.ms())

fun DependencyEntity.toDomain() = Dependency(nodeId, dependsOnId)

private fun daysToMask(days: Set<DayOfWeek>) = days.fold(0) { m, d -> m or (1 shl (d.value - 1)) }
private fun maskToDays(mask: Int) = DayOfWeek.values().filter { mask and (1 shl (it.value - 1)) != 0 }.toSet()

fun RoutineEntity.toDomain() = Routine(id, nodeId, maskToDays(daysMask), LocalTime.ofSecondOfDay(startMin * 60L), LocalTime.ofSecondOfDay(endMin * 60L),
    LocalDate.ofEpochDay(startsOn), endsOn?.let { LocalDate.ofEpochDay(it) }, Instant.ofEpochMilli(updatedAt), deletedAt.inst())
fun Routine.toEntity() = RoutineEntity(id, nodeId, daysToMask(days), start.hour * 60 + start.minute, end.hour * 60 + end.minute,
    startsOn.toEpochDay(), endsOn?.toEpochDay(), updatedAt.toEpochMilli(), deletedAt.ms())

fun EntryEntity.toDomain() = TimelineEntry(id, nodeId, Instant.ofEpochMilli(startAt), Instant.ofEpochMilli(endAt), notify, routineId,
    modified, EntryStatus.valueOf(status), Instant.ofEpochMilli(updatedAt), deletedAt.inst())
fun TimelineEntry.toEntity() = EntryEntity(id, nodeId, startAt.toEpochMilli(), endAt.toEpochMilli(), notify, routineId,
    modified, status.name, updatedAt.toEpochMilli(), deletedAt.ms())

fun SettingsEntity?.toDomain(): Settings = if (this == null) Settings(ZoneId.systemDefault())
    else Settings(ZoneId.of(zoneId), horizonWeeks, topUpBelowWeeks)
