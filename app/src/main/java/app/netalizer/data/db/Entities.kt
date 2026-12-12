package app.netalizer.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Hosts the user has targeted, offered as suggestions in every host field. */
@Entity(tableName = "recent_hosts")
data class RecentHostEntity(
    @PrimaryKey val host: String,
    val lastUsed: Long,
    val useCount: Int,
)

/** A finished tool run: a one-line summary plus the full text report (same as "copy"). */
@Entity(tableName = "history", indices = [Index("timestamp")])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tool: String,
    val target: String,
    val summary: String,
    val details: String,
    val timestamp: Long,
)

@Entity(tableName = "speed_tests", indices = [Index("timestamp")])
data class SpeedTestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val pingMs: Double,
    val jitterMs: Double,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val server: String?,
    val networkType: String?,
)
