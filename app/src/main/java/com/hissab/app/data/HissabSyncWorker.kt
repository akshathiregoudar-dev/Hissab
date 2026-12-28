package com.hissab.app.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.hissab.app.BuildConfig
import java.io.File
import java.util.concurrent.TimeUnit

class BillParseWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val db = HissabDatabase.getInstance(applicationContext)
        val dao = db.expenseDao()
        val pending = dao.getExpensesByStatus(BillSyncStatus.PENDING_WIFI_PARSE)
        if (pending.isEmpty()) {
            return Result.success()
        }

        if (BuildConfig.GEMINI_API_KEY.isBlank()) {
            return Result.failure(
                workDataOf(KEY_ERROR to "GEMINI_API_KEY is not configured; cannot parse queued bills.")
            )
        }

        var hadTransientError = false
        for (expense in pending) {
            val photoPath = expense.localPhotoPath
            if (photoPath.isNullOrBlank()) {
                dao.upsert(expense.copy(status = BillSyncStatus.FAILED))
                continue
            }

            val validatedFile = validatePhotoFile(applicationContext, photoPath)
            if (validatedFile == null) {
                dao.upsert(expense.copy(status = BillSyncStatus.FAILED))
                continue
            }

            dao.upsert(expense.copy(status = BillSyncStatus.SYNCING))
            try {
                // Gemini API call placeholder: once live receipt OCR endpoint is connected,
                // encode validatedFile.readBytes() (bounded to MAX_PHOTO_BYTES), parse JSON,
                // reconcile totalAmount with items + CGST + SGST + serviceCharge - discount,
                // and update status to PARSED / SYNCED in Room and Firestore.
                dao.upsert(expense.copy(status = BillSyncStatus.FAILED))
                hadTransientError = true
            } catch (_: Exception) {
                dao.upsert(expense.copy(status = BillSyncStatus.FAILED))
                hadTransientError = true
            }
        }

        return if (hadTransientError) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private fun validatePhotoFile(context: Context, path: String): File? {
        return runCatching {
            val candidate = File(path).canonicalFile
            val filesRoot = context.filesDir.canonicalFile.path
            val cacheRoot = context.cacheDir.canonicalFile.path
            val insideAppDir = candidate.path.startsWith(filesRoot + File.separator) ||
                candidate.path.startsWith(cacheRoot + File.separator)
            if (!insideAppDir || !candidate.isFile || candidate.length() <= 0L || candidate.length() > MAX_PHOTO_BYTES) {
                null
            } else {
                candidate
            }
        }.getOrNull()
    }

    companion object {
        const val WORK_NAME = "hissab_wifi_parse"
        const val KEY_ERROR = "error_message"
        private const val MAX_PHOTO_BYTES = 8L * 1024L * 1024L

        fun enqueueWhenOnWifi(context: Context, requireUnmetered: Boolean = true) {
            val networkType = if (requireUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(networkType)
                .build()

            val request = OneTimeWorkRequestBuilder<BillParseWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        fun enqueueImmediateRetry(context: Context) {
            enqueueWhenOnWifi(context, requireUnmetered = false)
        }
    }
}
