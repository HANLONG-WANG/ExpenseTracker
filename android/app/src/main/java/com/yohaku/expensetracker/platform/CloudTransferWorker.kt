package com.yohaku.expensetracker.platform

import android.content.Context
import androidx.work.*
import com.yohaku.expensetracker.YohakuApplication
import com.yohaku.expensetracker.data.cloud.cloudRetryable
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

// Untagged jobs predate restore generations. Startup requeues live transfers with the current epoch.
internal fun Data.currentCloudWork(context:Context)=getString("ledgerEpoch")==context.travelEpoch()

class CloudTransferWorker(context:Context,parameters:WorkerParameters):CoroutineWorker(context,parameters) {
    override suspend fun doWork():Result {
        if(!inputData.currentCloudWork(applicationContext))return Result.success()
        val localId=inputData.getString("localId") ?: return Result.failure()
        return try {
            (applicationContext as YohakuApplication).cloud.transferPending(localId)
            Result.success()
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { if(cloudRetryable(e))Result.retry() else Result.failure() }
    }
    companion object {
        fun enqueue(context:Context,localId:String) {
            val epoch=context.travelEpoch()
            WorkManager.getInstance(context).enqueueUniqueWork("cloud-task-$epoch-$localId",ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<CloudTransferWorker>().setInputData(workDataOf("localId" to localId,"ledgerEpoch" to epoch))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,10,TimeUnit.SECONDS).build())
        }
    }
}
