package com.hissab.app.data

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class BillParseWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // 1. Load expenses from Room where status == PENDING_WIFI_PARSE
        // 2. Encode localPhotoPath to Base64 and call Gemini API using BuildConfig.GEMINI_API_KEY
        // 3. Save extracted line items, CGST, SGST, service charge & discount
        // 4. Push updated expense to Firebase Firestore so everyone gets notified
        return Result.success()
    }

    companion object {
        fun enqueueWhenOnWifi(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build()

            val request = OneTimeWorkRequestBuilder<BillParseWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork("hissab_wifi_parse", ExistingWorkPolicy.KEEP, request)
        }
    }
}
