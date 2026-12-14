package pm.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Times are epoch millis, dates are epoch days, clock times are minutes since midnight,
// weekdays are a bitmask (bit 0 = Monday ... bit 6 = Sunday). No type converters needed.
// created_at from the spec is left out of the MVP schema; sync only needs updated_at / deleted_at.

@Entity(tableName = "node", indices = [Index("parent_id")])
data class NodeEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "parent_id") val parentId: String?,
    val title: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Double,
    @ColumnInfo(name = "estimate_min") val estimateMin: Int?,
    val priority: Int?,
    val deadline: Long?,
    @ColumnInfo(name = "done_at") val doneAt: Long?,
    val notify: Int?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(tableName = "node_dependency", primaryKeys = ["node_id", "depends_on_id"])
data class DependencyEntity(
    @ColumnInfo(name = "node_id") val nodeId: String,
    @ColumnInfo(name = "depends_on_id") val dependsOnId: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(tableName = "routine", indices = [Index("node_id")])
data class RoutineEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "node_id") val nodeId: String,
    @ColumnInfo(name = "days_mask") val daysMask: Int,
    @ColumnInfo(name = "start_min") val startMin: Int,
    @ColumnInfo(name = "end_min") val endMin: Int,
    @ColumnInfo(name = "starts_on") val startsOn: Long,
    @ColumnInfo(name = "ends_on") val endsOn: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(tableName = "timeline_entry", indices = [Index("start_at"), Index("routine_id"), Index("node_id")])
data class EntryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "node_id") val nodeId: String,
    @ColumnInfo(name = "start_at") val startAt: Long,
    @ColumnInfo(name = "end_at") val endAt: Long,
    val notify: Int?,
    @ColumnInfo(name = "routine_id") val routineId: String?,
    val modified: Boolean,
    val status: String,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
)

@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "zone_id") val zoneId: String,
    @ColumnInfo(name = "week_start") val weekStart: Int,          // java.time.DayOfWeek value, 6 = Saturday
    @ColumnInfo(name = "horizon_weeks") val horizonWeeks: Int,
    @ColumnInfo(name = "top_up_below_weeks") val topUpBelowWeeks: Int,
    val calendar: String,                                          // "gregorian" or "jalali"; display only
)
