package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AegisDao {

    @Query("SELECT * FROM vpn_servers WHERE isCustom = 0 ORDER BY countryName ASC, city ASC")
    fun observeManagedServers(): Flow<List<VpnServerEntity>>

    @Query("SELECT * FROM vpn_servers WHERE isCustom = 1 ORDER BY updatedAtMs DESC")
    fun observeCustomServers(): Flow<List<VpnServerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServer(server: VpnServerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServers(servers: List<VpnServerEntity>)

    @Query("UPDATE vpn_servers SET operational = :operational, updatedAtMs = :updatedAtMs WHERE id = :serverId")
    suspend fun updateServerOperational(serverId: String, operational: Boolean, updatedAtMs: Long)

    @Query("DELETE FROM vpn_servers WHERE id = :serverId")
    suspend fun deleteServerById(serverId: String)

    @Query("DELETE FROM vpn_servers WHERE isCustom = 0")
    suspend fun clearManagedServers()

    @Query("SELECT * FROM diagnostic_logs ORDER BY createdAtMs DESC LIMIT 50")
    fun observeDiagnosticLogs(): Flow<List<DiagnosticLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDiagnosticLog(log: DiagnosticLogEntity)

    @Query("DELETE FROM diagnostic_logs")
    suspend fun clearDiagnosticLogs()
}
