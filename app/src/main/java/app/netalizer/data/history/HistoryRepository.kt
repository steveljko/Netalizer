package app.netalizer.data.history

import app.netalizer.data.db.HistoryDao
import app.netalizer.data.db.HistoryEntity
import app.netalizer.data.db.RecentHostDao
import app.netalizer.data.db.SpeedTestDao
import app.netalizer.data.db.SpeedTestEntity
import app.netalizer.ui.navigation.Tool
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HistoryRepository @Inject constructor(
    private val recentHosts: RecentHostDao,
    private val history: HistoryDao,
    private val speedTests: SpeedTestDao,
) {
    fun recentHosts(limit: Int = 8): Flow<List<String>> = recentHosts.recent(limit).map { list -> list.map { it.host } }

    suspend fun rememberHost(host: String) = recentHosts.touch(host, System.currentTimeMillis())
    suspend fun forgetHost(host: String) = recentHosts.delete(host)

    val entries: Flow<List<HistoryEntity>> = history.all()

    suspend fun record(tool: Tool, target: String, summary: String, details: String) {
        history.insert(
            HistoryEntity(
                tool = tool.name,
                target = target,
                summary = summary,
                details = details,
                timestamp = System.currentTimeMillis(),
            ),
        )
        history.trim(MAX_HISTORY)
    }

    suspend fun delete(id: Long) = history.delete(id)

    suspend fun clearAll() {
        history.clear()
        recentHosts.clear()
    }

    val speedTestResults: Flow<List<SpeedTestEntity>> = speedTests.all()
    suspend fun saveSpeedTest(entity: SpeedTestEntity) = speedTests.insert(entity)
    suspend fun deleteSpeedTest(id: Long) = speedTests.delete(id)
    suspend fun clearSpeedTests() = speedTests.clear()

    private companion object {
        const val MAX_HISTORY = 200
    }
}
