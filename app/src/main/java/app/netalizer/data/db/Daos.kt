package app.netalizer.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface RecentHostDao {
    @Query("SELECT * FROM recent_hosts ORDER BY lastUsed DESC LIMIT :limit")
    fun recent(limit: Int): Flow<List<RecentHostEntity>>

    @Query("SELECT * FROM recent_hosts WHERE host = :host")
    suspend fun find(host: String): RecentHostEntity?

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RecentHostEntity)

    @Query("DELETE FROM recent_hosts WHERE host = :host")
    suspend fun delete(host: String)

    @Query("DELETE FROM recent_hosts")
    suspend fun clear()

    @Transaction
    suspend fun touch(host: String, now: Long) {
        val existing = find(host)
        upsert(RecentHostEntity(host, now, (existing?.useCount ?: 0) + 1))
    }
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY timestamp DESC")
    fun all(): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE id = :id")
    suspend fun get(id: Long): HistoryEntity?

    @Insert
    suspend fun insert(entity: HistoryEntity): Long

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM history")
    suspend fun clear()

    /** Keep the table bounded. */
    @Query("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY timestamp DESC LIMIT :keep)")
    suspend fun trim(keep: Int)
}

@Dao
interface SpeedTestDao {
    @Query("SELECT * FROM speed_tests ORDER BY timestamp DESC")
    fun all(): Flow<List<SpeedTestEntity>>

    @Insert
    suspend fun insert(entity: SpeedTestEntity): Long

    @Query("DELETE FROM speed_tests WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM speed_tests")
    suspend fun clear()
}
