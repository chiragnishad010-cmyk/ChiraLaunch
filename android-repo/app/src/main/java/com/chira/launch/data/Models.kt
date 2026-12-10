package com.chira.launch.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "instances")
data class InstanceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val minecraftVersion: String,
    val modLoader: String = "vanilla",
    val loaderVersion: String = "",
    val ramMb: Int = 2048,
    val jvmArgs: String = "-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions",
    val resolutionWidth: Int = 1280,
    val resolutionHeight: Int = 720,
    val controlProfileId: String = "default",
    val javaVersionOverride: Int? = null,
    val rendererOverride: String? = null,
    val iconColorHex: String = "#10B981",
    val lastPlayedEpochMs: Long = 0L,
    val playtimeMinutes: Long = 0L,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val uuid: String,
    val username: String,
    val accountType: String, // "microsoft" or "offline"
    val hasGameOwnership: Boolean = false,
    val isActive: Boolean = false,
    val lastUpdatedEpochMs: Long = System.currentTimeMillis()
)

data class LauncherSettings(
    val darkTheme: Boolean = true,
    val defaultRamMb: Int = 2048,
    val downloadThreads: Int = 12,
    val renderer: String = "mobileglues",
    val azureClientIdOverride: String = "",
    val curseForgeApiKeyOverride: String = "",
    val autoHideControlsOnHardwareInput: Boolean = true,
    val selectedInstanceId: String = "",
    val githubRepo: String = "chiragnishad010-cmyk/ChiraLaunch",
    val githubBranch: String = "main"
)

@Dao
interface InstanceDao {
    @Query("SELECT * FROM instances ORDER BY lastPlayedEpochMs DESC, createdAtEpochMs DESC")
    fun observeAll(): Flow<List<InstanceEntity>>

    @Query("SELECT * FROM instances WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): InstanceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: InstanceEntity)

    @Delete
    suspend fun delete(entity: InstanceEntity)
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY isActive DESC, lastUpdatedEpochMs DESC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AccountEntity)

    @Query("UPDATE accounts SET isActive = 0")
    suspend fun clearActive()

    @Query("UPDATE accounts SET isActive = 1 WHERE uuid = :uuid")
    suspend fun markActive(uuid: String)

    @Query("DELETE FROM accounts WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)
}

@Database(
    entities = [InstanceEntity::class, AccountEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ChiraDatabase : RoomDatabase() {
    abstract fun instanceDao(): InstanceDao
    abstract fun accountDao(): AccountDao
}
