package pm.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import planner.*
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** Engine service: wires the pure planner to Room. All business rules live in the planner module. */
class Repository(private val db: AppDatabase, private val clock: () -> Instant = { Instant.now() }) {

    // ---- reads
    fun observeNodes(): Flow<List<Node>> =
        db.nodes().observeAll().map { l -> l.filter { it.deletedAt == null }.map { it.toDomain() } }

    fun observeWindow(from: Instant, to: Instant): Flow<List<TimelineEntry>> =
        db.entries().observeWindow(from.toEpochMilli(), to.toEpochMilli()).map { l -> l.map { it.toDomain() } }

    fun observeRoutines(): Flow<List<Routine>> =
        db.routines().observeAll().map { l -> l.filter { it.deletedAt == null }.map { it.toDomain() } }

    suspend fun settings(): Settings = db.settings().get().toDomain()

    suspend fun eligible(): List<EligibleItem> = eligible(
        nodes = db.nodes().getAll().map { it.toDomain() },
        entries = db.entries().getAll().map { it.toDomain() },
        deps = db.deps().getAll().filter { it.deletedAt == null }.map { it.toDomain() },
        routines = db.routines().getAll().map { it.toDomain() },
        now = clock(),
    )

    suspend fun snapshot(): List<SnapshotItem> = snapshot(
        db.entries().getAll().map { it.toDomain() }, db.nodes().getAll().map { it.toDomain() }, clock(),
    )

    // ---- tasks
    suspend fun addTask(
        title: String, parentId: String? = null, estimateMin: Int? = null,
        priority: Int? = null, deadline: Instant? = null, notify: Int? = null,
    ): Node {
        val now = clock()
        val order = (db.nodes().getAll().filter { it.deletedAt == null && it.parentId == parentId }
            .maxOfOrNull { it.sortOrder } ?: 0.0) + 1.0
        val n = Node(UUID.randomUUID().toString(), title, parentId, order, estimateMin, priority, deadline, null, notify, now)
        db.nodes().upsert(listOf(n.toEntity()))
        return n
    }

    suspend fun saveNode(node: Node) = db.nodes().upsert(listOf(node.copy(updatedAt = clock()).toEntity()))

    /** Returns a project id when this was its last undone child (show the congratulation + offer). */
    suspend fun setDone(nodeId: String, done: Boolean): String? {
        val now = clock()
        val all = db.nodes().getAll().map { it.toDomain() }
        val n = all.firstOrNull { it.id == nodeId } ?: return null
        val updated = n.copy(doneAt = if (done) now else null, updatedAt = now)
        db.nodes().upsert(listOf(updated.toEntity()))
        return if (done) completionOffer(all.map { if (it.id == nodeId) updated else it }, nodeId) else null
    }

    /** Soft-deletes a task, its subtree, and their routines and entries. */
    suspend fun deleteNode(nodeId: String) = db.withTransaction {
        val now = clock()
        val nodes = db.nodes().getAll()
        val ids = mutableSetOf(nodeId)
        var grew = true
        while (grew) grew = ids.addAll(nodes.filter { it.parentId in ids }.map { it.id })
        db.nodes().upsert(nodes.filter { it.id in ids && it.deletedAt == null }
            .map { it.copy(deletedAt = now.toEpochMilli(), updatedAt = now.toEpochMilli()) })
        db.routines().upsert(db.routines().getAll().filter { it.nodeId in ids && it.deletedAt == null }
            .map { it.copy(deletedAt = now.toEpochMilli(), updatedAt = now.toEpochMilli()) })
        db.entries().softDelete(db.entries().getAll().filter { it.nodeId in ids && it.deletedAt == null }.map { it.id }, now.toEpochMilli())
    }

    // ---- timeline
    suspend fun overlapsFor(start: Instant, end: Instant): List<TimelineEntry> =
        overlaps(db.entries().getAll().map { it.toDomain() }, start, end)

    suspend fun place(nodeId: String, start: Instant, durationMin: Int? = null): TimelineEntry? {
        val node = db.nodes().getAll().firstOrNull { it.id == nodeId && it.deletedAt == null }?.toDomain() ?: return null
        val e = newPlacement(node, start, clock(), durationMin)
        db.entries().upsert(listOf(e.toEntity()))
        return e
    }

    suspend fun moveEntry(entryId: String, newStart: Instant) {
        val e = db.entries().getAll().firstOrNull { it.id == entryId }?.toDomain() ?: return
        val len = java.time.Duration.between(e.startAt, e.endAt)
        db.entries().upsert(listOf(e.copy(startAt = newStart, endAt = newStart.plus(len), modified = true, updatedAt = clock()).toEntity()))
    }

    suspend fun setEntryStatus(entryId: String, status: EntryStatus) {
        val e = db.entries().getAll().firstOrNull { it.id == entryId }?.toDomain() ?: return
        db.entries().upsert(listOf(e.copy(status = status, updatedAt = clock()).toEntity()))
    }

    /** "Just this time" edit of a notification on one entry. */
    suspend fun setEntryNotify(entryId: String, notify: Int?) {
        val e = db.entries().getAll().firstOrNull { it.id == entryId }?.toDomain() ?: return
        db.entries().upsert(listOf(e.copy(notify = notify, modified = true, updatedAt = clock()).toEntity()))
    }

    suspend fun deleteEntry(entryId: String) = db.entries().softDelete(listOf(entryId), clock().toEpochMilli())

    // ---- routines and generation
    /** Run on app open and from the daily background job. Returns how many entries were created. */
    suspend fun ensureGenerated(): Int = db.withTransaction {
        val nodes = db.nodes().getAll().map { it.toDomain() }.filter { it.deletedAt == null }
        val routines = db.routines().getAll().map { it.toDomain() }
        val new = generate(routines, db.entries().getAll().map { it.toDomain() }, settings(), clock(), nodes)
        db.entries().upsert(new.map { it.toEntity() })
        new.size
    }

    suspend fun addRoutine(nodeId: String, days: Set<DayOfWeek>, start: LocalTime, end: LocalTime, startsOn: LocalDate? = null, endsOn: LocalDate? = null): Routine {
        val now = clock()
        val today = now.atZone(settings().zone).toLocalDate()
        val r = Routine(UUID.randomUUID().toString(), nodeId, days, start, end, startsOn ?: today, endsOn, now)
        db.routines().upsert(listOf(r.toEntity()))
        ensureGenerated()
        return r
    }

    /** "From now on": saves the routine and rewrites its future unmodified entries. */
    suspend fun editRoutineFromNowOn(updated: Routine) = db.withTransaction {
        val now = clock()
        val nodes = db.nodes().getAll().map { it.toDomain() }
        val change = applyRoutineChange(updated.id, updated, db.entries().getAll().map { it.toDomain() }, settings(), now, nodes = nodes)
        db.routines().upsert(listOf(updated.copy(updatedAt = now).toEntity()))
        apply(change, now)
    }

    suspend fun deleteRoutine(routineId: String, includeModified: Boolean) = db.withTransaction {
        val now = clock()
        val change = applyRoutineChange(routineId, null, db.entries().getAll().map { it.toDomain() }, settings(), now, includeModified)
        db.routines().getAll().firstOrNull { it.id == routineId }?.let {
            db.routines().upsert(listOf(it.copy(deletedAt = now.toEpochMilli(), updatedAt = now.toEpochMilli())))
        }
        apply(change, now)
    }

    private suspend fun apply(change: RoutineChange, now: Instant) {
        db.entries().upsert(change.toUpsert.map { it.toEntity() })
        db.entries().softDelete(change.toSoftDelete, now.toEpochMilli())
    }
}
