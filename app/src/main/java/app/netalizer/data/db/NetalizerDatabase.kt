package app.netalizer.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [RecentHostEntity::class, HistoryEntity::class, SpeedTestEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class NetalizerDatabase : RoomDatabase() {
    abstract fun recentHosts(): RecentHostDao
    abstract fun history(): HistoryDao
    abstract fun speedTests(): SpeedTestDao
}
