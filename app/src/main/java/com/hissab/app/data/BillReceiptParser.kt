package com.hissab.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.hissab.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

sealed class ParsedBillResult {
    data class FoodSuccess(
        val title: String,
        val items: List<FoodItem>,
        val gstAmount: Double,
        val serviceCharge: Double,
        val discountAmount: Double
    ) : ParsedBillResult()

    data class FuelSuccess(
        val title: String,
        val totalAmount: Double
    ) : ParsedBillResult()

    data class Error(val message: String) : ParsedBillResult()
}

data class TempScanTarget(
    val file: File,
    val uri: Uri
)

object BillReceiptParser {

    // Tried in order; the second is used if the first is unavailable or over its limit.
    // Update these if Google changes its lineup: https://ai.google.dev/gemini-api/docs/models
    private val GEMINI_MODELS = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite")
    private val RETRYABLE_CODES = setOf(404, 429, 500, 503)

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun createTempScanTarget(context: Context): TempScanTarget {
        val dir = File(context.cacheDir, "temp_scans").apply { mkdirs() }
        val file = File(dir, "scan_${UUID.randomUUID()}.jpg")
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return TempScanTarget(file = file, uri = uri)
    }

    /**
     * Deletes any orphaned temp scan files so zero bill photos remain on the device.
     */
    fun cleanupTempScans(context: Context) {
        try {
            val dir = File(context.cacheDir, "temp_scans")
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        } catch (_: Exception) {
            // Safe cleanup
        }
    }

    suspend fun parseAndDiscard(
        tempFile: File,
        category: ExpenseCategory
    ): ParsedBillResult = withContext(Dispatchers.IO) {
        try {
            if (category == ExpenseCategory.STAY) {
                return@withContext ParsedBillResult.Error("Stay bills use manual entry only.")
            }

            val apiKey = BuildConfig.GEMINI_API_KEY.trim()
            if (apiKey.isEmpty()) {
                return@withContext ParsedBillResult.Error(
                    "GEMINI_API_KEY is missing in GitHub Secrets. Photo was deleted (not saved). Add items manually below."
                )
            }

            if (!tempFile.exists() || tempFile.length() == 0L) {
                return@withContext ParsedBillResult.Error("No photo captured. Please try again.")
            }

            val base64Jpeg = encodeDownscaledJpegBase64(tempFile)
                ?: return@withContext ParsedBillResult.Error("Could not read captured image. Please try again.")

            // Immediately remove the photo from disk before even hitting the network
            tempFile.delete()

            val prompt = if (category == ExpenseCategory.FOOD) {
                """
                You are reading an Indian restaurant or cafe bill.
                Return ONLY valid JSON (no markdown fences) with this exact structure:
                {
                  "title": "Restaurant name or Meal",
                  "items": [
                    {"name": "Dish name", "price": 120.0}
                  ],
                  "gstAmount": 0.0,
                  "serviceCharge": 0.0,
                  "discountAmount": 0.0
                }
                Rules:
                - Combine CGST + SGST into gstAmount.
                - Use line-item total price for each ordered row (e.g. 2x Masala Dosa = ₹160 -> price: 160.0, name: "2x Masala Dosa").
                - Put 0.0 if gstAmount, serviceCharge, or discountAmount is absent.
                - Never include Subtotal, Grand Total, or Round Off inside "items".
                """.trimIndent()
            } else {
                """
                You are reading an Indian fuel / petrol / diesel receipt.
                Return ONLY valid JSON (no markdown fences) with this exact structure:
                {
                  "title": "Petrol pump name or Fuel Refill",
                  "totalAmount": 0.0
                }
                Rules:
                - Extract the final payable INR amount into totalAmount.
                """.trimIndent()
            }

            val requestJson = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", prompt) })
                            put(JSONObject().apply {
                                put("inline_data", JSONObject().apply {
                                    put("mime_type", "image/jpeg")
                                    put("data", base64Jpeg)
                                })
                            })
                        })
                    })
                })
                put("generationConfig", JSONObject().apply {
                    put("responseMimeType", "application/json")
                })
            }

            val payload = requestJson.toString().toRequestBody("application/json".toMediaType())
            fun requestFor(model: String) = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .addHeader("x-goog-api-key", apiKey)
                .post(payload)
                .build()

            var response = client.newCall(requestFor(GEMINI_MODELS.first())).execute()
            for (model in GEMINI_MODELS.drop(1)) {
                if (response.code !in RETRYABLE_CODES) break
                response.close()
                response = client.newCall(requestFor(model)).execute()
            }

            response.use {
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val reason = runCatching {
                        JSONObject(body).getJSONObject("error").getString("message").take(160)
                    }.getOrDefault("Check internet/API key")
                    return@withContext ParsedBillResult.Error(
                        "Scan failed (HTTP ${response.code}: $reason). Photo was discarded (not saved). Enter manually."
                    )
                }

                val root = JSONObject(body)
                val candidates = root.optJSONArray("candidates")
                val parts = candidates
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: JSONArray()
                // Join every answer part; the first one is not always the whole reply
                val rawText = (0 until parts.length())
                    .mapNotNull { parts.optJSONObject(it) }
                    .filterNot { it.optBoolean("thought") }
                    .joinToString("") { it.optString("text") }
                    .trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()

                if (rawText.isEmpty()) {
                    return@withContext ParsedBillResult.Error("AI could not read this bill. Photo discarded — please enter manually.")
                }

                val parsed = JSONObject(rawText)
                if (category == ExpenseCategory.FOOD) {
                    val title = parsed.optString("title", "Food Bill").ifBlank { "Food Bill" }
                    val itemsArr = parsed.optJSONArray("items") ?: JSONArray()
                    val items = mutableListOf<FoodItem>()
                    for (i in 0 until itemsArr.length()) {
                        val obj = itemsArr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").trim()
                        val price = obj.optDouble("price", 0.0)
                        if (name.isNotEmpty() && price > 0.0) {
                            items.add(
                                FoodItem(
                                    name = name,
                                    price = price,
                                    isLocked = true
                                )
                            )
                        }
                    }
                    if (items.isEmpty()) {
                        return@withContext ParsedBillResult.Error("No food items detected on receipt. Photo discarded — try a clearer photo or type manually.")
                    }
                    ParsedBillResult.FoodSuccess(
                        title = title,
                        items = items,
                        gstAmount = parsed.optDouble("gstAmount", 0.0).coerceAtLeast(0.0),
                        serviceCharge = parsed.optDouble("serviceCharge", 0.0).coerceAtLeast(0.0),
                        discountAmount = parsed.optDouble("discountAmount", 0.0).coerceAtLeast(0.0)
                    )
                } else {
                    val title = parsed.optString("title", "Fuel Refill").ifBlank { "Fuel Refill" }
                    val total = parsed.optDouble("totalAmount", 0.0).coerceAtLeast(0.0)
                    if (total <= 0.0) {
                        return@withContext ParsedBillResult.Error("Could not read fuel total. Photo discarded — please type amount manually.")
                    }
                    ParsedBillResult.FuelSuccess(title = title, totalAmount = total)
                }
            }
        } catch (_: java.io.IOException) {
            ParsedBillResult.Error("No internet connection. Scan-only photo was deleted (not saved) — enter manually for now.")
        } catch (e: Exception) {
            ParsedBillResult.Error("Could not scan receipt (${e.localizedMessage ?: "error"}). Photo discarded — enter manually.")
        } finally {
            // Double guarantee that the temp file is never retained
            try {
                if (tempFile.exists()) tempFile.delete()
            } catch (_: Exception) { }
        }
    }

    private fun encodeDownscaledJpegBase64(file: File): String? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            var sampleSize = 1
            while (maxDim / sampleSize > 1600) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val rawBitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null

            val rotated = rotateByExif(file, rawBitmap)
            val finalBitmap = scaleDown(rotated, 1280)

            val out = ByteArrayOutputStream()
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            val bytes = out.toByteArray()

            if (finalBitmap != rotated) finalBitmap.recycle()
            if (rotated != rawBitmap) rotated.recycle()
            rawBitmap.recycle()

            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private fun rotateByExif(file: File, bitmap: Bitmap): Bitmap {
        return try {
            val exif = ExifInterface(file.absolutePath)
            val angle = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (angle == 0f) return bitmap
            val matrix = Matrix().apply { postRotate(angle) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Exception) {
            bitmap
        }
    }

    private fun scaleDown(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / largest.toFloat()
        val w = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
