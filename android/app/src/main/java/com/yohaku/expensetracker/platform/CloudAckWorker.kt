package com.yohaku.expensetracker.platform

import android.content.Context
import androidx.work.*
import com.yohaku.expensetracker.YohakuApplication
import java.util.concurrent.TimeUnit

class CloudAckWorker(context:Context,parameters:WorkerParameters):CoroutineWorker(context,parameters) {
    override suspend fun doWork():Result {
        if(!inputData.currentCloudWork(applicationContext))return Result.success()
        return if((applicationContext as YohakuApplication).cloud.sendPendingAcks{isStopped})Result.retry() else Result.success()
    }
    companion object {
        fun enqueue(context:Context,retryNow:Boolean=false) {
            // Automatic scheduling follows the current pass. A manual retry skips its backoff.
            // Every pass reads the entire durable outbox, including other tasks' pending receipts.
            val policy=if(retryNow)ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE
            val epoch=context.travelEpoch()
            WorkManager.getInstance(context).enqueueUniqueWork("cloud-acks-$epoch",policy,
                OneTimeWorkRequestBuilder<CloudAckWorker>().setInputData(workDataOf("ledgerEpoch" to epoch))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.SECONDS).build())
        }
    }
}
