package com.plazamayor.qrview.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PaymentCaptureEntity::class],
    version = 1,
    exportSchema = false
)
abstract class QrViewDatabase : RoomDatabase() {
    abstract fun paymentCaptureDao(): PaymentCaptureDao

    companion object {
        private const val DATABASE_NAME = "qr_view_plaza_mayor.db"

        fun create(context: Context): QrViewDatabase = Room.databaseBuilder(
            context.applicationContext,
            QrViewDatabase::class.java,
            DATABASE_NAME
        ).build()
    }
}
