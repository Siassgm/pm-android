package pm.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao interface NodeDao {
    @Query("SELECT * FROM node") fun observeAll(): Flow<List<NodeEntity>>
    @Query("SELECT * FROM node") suspend fun getAll(): List<NodeEntity>
    @Upsert suspend fun upsert(items: List<NodeEntity>)
}

@Dao interface DependencyDao {
    @Query("SELECT * FROM node_dependency") suspend fun getAll(): List<DependencyEntity>
    @Upsert suspend fun upsert(items: List<DependencyEntity>)
}

@Dao interface RoutineDao {
    @Query("SELECT * FROM routine") fun observeAll(): Flow<List<RoutineEntity>>
    @Query("SELECT * FROM routine") suspend fun getAll(): List<RoutineEntity>
    @Upsert suspend fun upsert(items: List<RoutineEntity>)
}

@Dao interface EntryDao {
    /** Everything, deleted rows included: the generator needs tombstones. */
    @Query("SELECT * FROM timeline_entry") suspend fun getAll(): List<EntryEntity>
    @Query("SELECT * FROM timeline_entry WHERE deleted_at IS NULL AND start_at < :to AND end_at > :from ORDER BY start_at")
    fun observeWindow(from: Long, to: Long): Flow<List<EntryEntity>>
    @Upsert suspend fun upsert(items: List<EntryEntity>)
    @Query("UPDATE timeline_entry SET deleted_at = :at, updated_at = :at WHERE id IN (:ids)")
    suspend fun softDelete(ids: List<String>, at: Long)
}

@Dao interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 1") suspend fun get(): SettingsEntity?
    @Upsert suspend fun upsert(item: SettingsEntity)
}

@Database(
    entities = [NodeEntity::class, DependencyEntity::class, RoutineEntity::class, EntryEntity::class, SettingsEntity::class],
    version = 1, exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun nodes(): NodeDao
    abstract fun deps(): DependencyDao
    abstract fun routines(): RoutineDao
    abstract fun entries(): EntryDao
    abstract fun settings(): SettingsDao

    companion object {
        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "pm.db").build()
    }
}
