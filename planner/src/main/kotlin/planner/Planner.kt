package planner

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/*
 * Pure planner logic. No Android, no storage, no clock: "now" is always a parameter.
 * Spec: "Project Manager: Core Spec v0.1".
 */

const val DEFAULT_DURATION_MIN = 30

// ---------------------------------------------------------------- eligible list

/** 3.1 and 3.2. Leaves that are not done, have no routine and whose dependencies are done. */
fun eligible(
    nodes: List<Node>,
    entries: List<TimelineEntry>,
    deps: List<Dependency>,
    routines: List<Routine>,
    now: Instant,
): List<EligibleItem> {
    val live = nodes.filter { it.deletedAt == null }
    val byId = live.associateBy { it.id }
    val parents = live.mapNotNull { it.parentId }.toSet()
    val routineNodes = routines.filter { it.deletedAt == null }.map { it.nodeId }.toSet()
    val liveEntries = entries.filter { it.deletedAt == null }

    fun depsDone(id: String) = deps.filter { it.nodeId == id }.all {
        val d = byId[it.dependsOnId]
        d == null || d.doneAt != null
    }

    fun ancestorsOf(n: Node): List<Node> {
        val out = mutableListOf<Node>()
        var p = n.parentId?.let { byId[it] }
        while (p != null && out.size < 64) { out += p; p = p.parentId?.let { byId[it] } }
        return out
    }

    val items = live.filter {
        it.id !in parents && it.doneAt == null && it.id !in routineNodes && depsDone(it.id)
    }.map { n ->
        val mine = liveEntries.filter { it.nodeId == n.id && it.status == EntryStatus.PLANNED }
        EligibleItem(
            node = n,
            placed = mine.any { it.endAt.isAfter(now) },
            carriedOver = mine.any { it.endAt.isBefore(now) },
            routineGroupNodeId = ancestorsOf(n).firstOrNull { it.id in routineNodes }?.id,
        )
    }

    fun parentPath(n: Node): List<Double> = ancestorsOf(n).reversed().map { it.order }
    val pathCmp = Comparator<List<Double>> { a, b ->
        for (i in 0 until minOf(a.size, b.size)) { val c = a[i].compareTo(b[i]); if (c != 0) return@Comparator c }
        a.size.compareTo(b.size)
    }
    return items.sortedWith(
        compareByDescending<EligibleItem> { it.carriedOver }
            .thenComparator { a, b -> pathCmp.compare(parentPath(a.node), parentPath(b.node)) }
            .thenBy { it.node.parentId ?: "" }
            .thenByDescending { it.node.priority ?: Int.MIN_VALUE }
            .thenComparator { a, b ->
                // null estimate first, then shorter to longer
                val x = a.node.estimateMin; val y = b.node.estimateMin
                when { x == null && y == null -> 0; x == null -> -1; y == null -> 1; else -> x.compareTo(y) }
            }
            .thenBy { it.node.order }
            .thenBy { it.node.id }
    )
}

// ---------------------------------------------------------------- views

/** One query for every view: entries overlapping [from, to). */
fun window(entries: List<TimelineEntry>, from: Instant, to: Instant): List<TimelineEntry> =
    entries.filter { it.deletedAt == null && it.startAt < to && it.endAt > from }.sortedBy { it.startAt }

data class SnapshotItem(val entry: TimelineEntry, val title: String)

/** What the widget shows: the next 24 hours, skipped entries left out. */
fun snapshot(entries: List<TimelineEntry>, nodes: List<Node>, now: Instant): List<SnapshotItem> {
    val titles = nodes.associate { it.id to it.title }
    return window(entries, now, now.plus(Duration.ofHours(24)))
        .filter { it.status != EntryStatus.SKIPPED }
        .map { SnapshotItem(it, titles[it.nodeId] ?: "") }
}

// ---------------------------------------------------------------- generator

private fun occurrences(r: Routine, zone: ZoneId, horizonWeeks: Int, now: Instant, notify: Int?): List<TimelineEntry> {
    val today = now.atZone(zone).toLocalDate()
    val last = today.plusWeeks(horizonWeeks.toLong())
    var d: LocalDate = today.minusDays(1)          // yesterday only matters for an overnight entry still running
    if (r.startsOn.isAfter(d)) d = r.startsOn
    val until = r.endsOn?.let { if (it.isBefore(last)) it else last } ?: last
    val out = mutableListOf<TimelineEntry>()
    while (!d.isAfter(until)) {
        if (d.dayOfWeek in r.days) {
            val start = d.atTime(r.start).atZone(zone).toInstant()
            val endDate = if (r.end <= r.start) d.plusDays(1) else d
            val end = endDate.atTime(r.end).atZone(zone).toInstant()
            if (!d.isBefore(today) || end.isAfter(now)) {
                out += TimelineEntry(
                    id = uuidV5(ENTRY_NAMESPACE, "${r.id}|$d").toString(),
                    nodeId = r.nodeId, startAt = start, endAt = end,
                    notify = notify, routineId = r.id, updatedAt = now,
                )
            }
        }
        d = d.plusDays(1)
    }
    return out
}

/**
 * 3.5. New entries for every active routine up to the horizon. Never backfills the past.
 * Idempotent: an id that already exists in [existing] (including deleted and skipped rows) is never recreated.
 */
fun generate(
    routines: List<Routine>,
    existing: List<TimelineEntry>,
    settings: Settings,
    now: Instant,
    nodes: List<Node> = emptyList(),
): List<TimelineEntry> {
    val have = existing.map { it.id }.toSet()
    val notifyOf = nodes.associate { it.id to it.notify }
    return routines.filter { it.deletedAt == null }.flatMap { r ->
        occurrences(r, settings.zone, settings.horizonWeeks, now, notifyOf[r.nodeId]).filter { it.id !in have }
    }
}

/** True when any active routine's generated coverage is shorter than the top-up threshold. */
fun needsTopUp(routines: List<Routine>, existing: List<TimelineEntry>, settings: Settings, now: Instant): Boolean {
    val zone = settings.zone
    val today = now.atZone(zone).toLocalDate()
    val threshold = today.plusWeeks(settings.topUpBelowWeeks.toLong())
    return routines.filter { it.deletedAt == null }.any { r ->
        val needed = r.endsOn?.let { if (it.isBefore(threshold)) it else threshold } ?: threshold
        if (needed.isBefore(today) || needed.isBefore(r.startsOn)) return@any false
        val lastDate = existing.filter { it.routineId == r.id }
            .maxOfOrNull { it.startAt.atZone(zone).toLocalDate() }
        lastDate == null || lastDate.isBefore(needed)
    }
}

// ---------------------------------------------------------------- routine edits

/**
 * 3.6. [updated] = the routine as edited ("from now on"), or null to delete the routine.
 * Past entries, modified entries, skipped entries and tombstones are never touched, except that
 * deleting a routine also removes modified future entries when [includeModified] is true.
 */
fun applyRoutineChange(
    routineId: String,
    updated: Routine?,
    entries: List<TimelineEntry>,
    settings: Settings,
    now: Instant,
    includeModified: Boolean = false,
    nodes: List<Node> = emptyList(),
): RoutineChange {
    val mine = entries.filter { it.routineId == routineId }
    fun future(e: TimelineEntry) = e.startAt.isAfter(now)

    if (updated == null || updated.deletedAt != null) {
        val del = mine.filter { it.deletedAt == null && future(it) && (includeModified || !it.modified) }
        return RoutineChange(emptyList(), del.map { it.id })
    }
    val notify = nodes.firstOrNull { it.id == updated.nodeId }?.notify
    val desired = occurrences(updated, settings.zone, settings.horizonWeeks, now, notify).associateBy { it.id }
    val upserts = mutableListOf<TimelineEntry>()
    val deletes = mutableListOf<String>()

    for (e in mine) {
        if (e.deletedAt != null || e.modified || e.status != EntryStatus.PLANNED || !future(e)) continue
        val d = desired[e.id]
        if (d != null && future(d)) {
            if (d.startAt != e.startAt || d.endAt != e.endAt) upserts += e.copy(startAt = d.startAt, endAt = d.endAt, updatedAt = now)
        } else deletes += e.id
    }
    val known = mine.map { it.id }.toSet()
    for ((id, d) in desired) if (id !in known && future(d)) upserts += d
    return RoutineChange(upserts, deletes)
}

// ---------------------------------------------------------------- placement

/** Entries that a candidate slot overlaps; the UI shows a plain confirm dialog when this is not empty. */
fun overlaps(entries: List<TimelineEntry>, startAt: Instant, endAt: Instant): List<TimelineEntry> =
    entries.filter { it.deletedAt == null && it.status != EntryStatus.SKIPPED && it.startAt < endAt && it.endAt > startAt }
        .sortedBy { it.startAt }

/** A one-off entry for dropping a task on the timeline. Copies the node's default notify. */
fun newPlacement(node: Node, startAt: Instant, now: Instant, durationMin: Int? = null, id: String = UUID.randomUUID().toString()): TimelineEntry {
    val minutes = durationMin ?: node.estimateMin ?: DEFAULT_DURATION_MIN
    return TimelineEntry(
        id = id, nodeId = node.id, startAt = startAt, endAt = startAt.plus(Duration.ofMinutes(minutes.toLong())),
        notify = node.notify, updatedAt = now,
    )
}

// ---------------------------------------------------------------- notifications and completion

/** 3.7. Planned entries whose notification moment (start + signed offset) falls in the next 24 hours. */
fun notificationsDue(entries: List<TimelineEntry>, now: Instant): List<ScheduledNotification> {
    val limit = now.plus(Duration.ofHours(24))
    return entries.filter { it.deletedAt == null && it.status == EntryStatus.PLANNED && it.notify != null }
        .map { ScheduledNotification(it.id, it.nodeId, it.startAt.plus(Duration.ofMinutes(it.notify!!.toLong()))) }
        .filter { it.at.isAfter(now) && !it.at.isAfter(limit) }
        .sortedBy { it.at }
}

/** 3.3. After a task is marked done: the parent project id if no undone children remain, else null. */
fun completionOffer(nodes: List<Node>, justDoneId: String): String? {
    val live = nodes.filter { it.deletedAt == null }
    val n = live.firstOrNull { it.id == justDoneId } ?: return null
    if (n.doneAt == null) return null
    val parent = live.firstOrNull { it.id == n.parentId } ?: return null
    if (parent.doneAt != null) return null
    return if (live.filter { it.parentId == parent.id }.all { it.doneAt != null }) parent.id else null
}

/** Display value: (done, total) among a project's direct children. */
fun progress(nodes: List<Node>, projectId: String): Pair<Int, Int> {
    val kids = nodes.filter { it.deletedAt == null && it.parentId == projectId }
    return kids.count { it.doneAt != null } to kids.size
}
