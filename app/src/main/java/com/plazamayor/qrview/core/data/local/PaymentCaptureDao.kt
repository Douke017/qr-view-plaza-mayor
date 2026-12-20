package com.plazamayor.qrview.core.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PaymentCaptureDao {

    @Query("SELECT * FROM payment_captures ORDER BY capturedAtMillis DESC")
    fun observeAll(): Flow<List<PaymentCaptureEntity>>

    @Query("SELECT COUNT(*) FROM payment_captures WHERE syncStatus != 'SYNCED'")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: PaymentCaptureEntity): Long

    @Query("SELECT * FROM payment_captures WHERE syncStatus IN ('PENDING', 'FAILED') ORDER BY capturedAtMillis ASC")
    suspend fun getUnsynced(): List<PaymentCaptureEntity>

    @Query(
        """
        UPDATE payment_captures
        SET syncStatus = :status, syncAttempts = :attempts, lastSyncError = :lastError
        WHERE id = :id
        """
    )
    suspend fun updateSyncState(
        id: Long,
        status: String,
        attempts: Int,
        lastError: String?
    )

    @Query(
        """
        DELETE FROM payment_captures
        WHERE parseStatus != 'PARSED'
           OR amount IS NULL
           OR sourcePackage NOT IN (:allowedPackages)
        """
    )
    suspend fun deleteIrrelevant(allowedPackages: List<String>)

    @Query("DELETE FROM payment_captures WHERE parseStatus != 'PARSED' OR amount IS NULL")
    suspend fun deleteUnparsed()

    @Query("DELETE FROM payment_captures")
    suspend fun clearAll()
}
