package app.netalizer.di

import android.content.Context
import androidx.room.Room
import app.netalizer.BuildConfig
import app.netalizer.data.db.HistoryDao
import app.netalizer.data.db.NetalizerDatabase
import app.netalizer.data.db.RecentHostDao
import app.netalizer.data.db.SpeedTestDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier @Retention(AnnotationRetention.BINARY) annotation class IoDispatcher
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO

    /** For work that must outlive a screen (e.g. saving a result after the user leaves). */
    @Provides @Singleton @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides @Singleton
    fun provideDatabase(@ApplicationContext context: Context): NetalizerDatabase =
        Room.databaseBuilder(context, NetalizerDatabase::class.java, "netalizer.db").build()

    @Provides fun provideRecentHostDao(db: NetalizerDatabase): RecentHostDao = db.recentHosts()
    @Provides fun provideHistoryDao(db: NetalizerDatabase): HistoryDao = db.history()
    @Provides fun provideSpeedTestDao(db: NetalizerDatabase): SpeedTestDao = db.speedTests()

    /** One shared client. No cache, no cookies: requests only happen when a tool runs. */
    @Provides @Singleton
    fun provideOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", "Netalizer/${BuildConfig.VERSION_NAME} (Android)")
                    .build(),
            )
        }
        .build()
}
