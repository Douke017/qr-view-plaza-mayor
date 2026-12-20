package com.plazamayor.qrview.core.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.plazamayor.qrview.QrViewApplication
import java.util.concurrent.TimeUnit

interface OutboxSyncScheduler {
    fun enqueueImmediateSync()
}

class WorkManagerOutboxSyncScheduler(
    private val context: Context
) : OutboxSyncScheduler {

    override fun enqueueImmediateSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<PaymentOutboxSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                15L,
                TimeUnit.SECONDS
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    private companion object {
        const val UNIQUE_WORK_NAME = "qr_view_outbox_sync"
    }
}

class PaymentOutboxSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as QrViewApplication).container
        val hasRetryableFailure = container.paymentOutboxCoordinator.flushPending(
            enqueueWorkOnFailure = false
        )
        return if (hasRetryableFailure) Result.retry() else Result.success()
    }
}
