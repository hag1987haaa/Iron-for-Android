package hag1987haaa.pebble.iron.data.remote

import hag1987haaa.pebble.iron.domain.model.RunActivity
import hag1987haaa.pebble.iron.util.FitExporter
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@Serializable
data class IntervalsAthleteInfo(
    val id: String,
    val name: String? = null,
)

data class IntervalsUploadResult(
    val activityId: String?,
    val externalId: String,
    val alreadyExisted: Boolean,
)

sealed class IntervalsResult<out T> {
    data class Success<T>(val data: T) : IntervalsResult<T>()
    data class Failure(
        val statusCode: Int? = null,
        val message: String,
        val isRetryable: Boolean = false,
    ) : IntervalsResult<Nothing>()
}

object IntervalsSyncStatus {
    const val PENDING = "PENDING"
    const val SYNCED = "SYNCED"
    const val FAILED = "FAILED"
}

/**
 * Direct device-to-Intervals.icu HTTPS client (BYOK, no developer backend).
 * Never installs HTTP logging plugins so Authorization headers cannot leak to logs.
 */
class IntervalsIcuClient(
    private val httpClient: HttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Serializable
    private data class ActivityUpdatePayload(
        val name: String? = null,
        val description: String? = null,
    )

    suspend fun testConnection(apiKey: String): IntervalsResult<IntervalsAthleteInfo> {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return IntervalsResult.Failure(message = "API key is empty", isRetryable = false)
        }
        return try {
            val response = httpClient.get("$baseUrl/api/v1/athlete/0") {
                header(HttpHeaders.Authorization, buildBasicAuthHeader(trimmedKey))
                header(HttpHeaders.Accept, "application/json")
            }
            val body = response.bodyAsText()
            if (response.status.isSuccess()) {
                val obj = json.parseToJsonElement(body) as? JsonObject
                val id = obj?.get("id")?.jsonPrimitive?.contentOrNull ?: "0"
                val name = obj?.get("name")?.jsonPrimitive?.contentOrNull
                IntervalsResult.Success(IntervalsAthleteInfo(id = id, name = name))
            } else {
                val code = response.status.value
                IntervalsResult.Failure(
                    statusCode = code,
                    message = formatHttpError(code),
                    isRetryable = code >= 500 || code == 429,
                )
            }
        } catch (e: Exception) {
            IntervalsResult.Failure(
                message = e.message?.take(120) ?: "Network error",
                isRetryable = true,
            )
        }
    }

    suspend fun uploadActivity(
        apiKey: String,
        run: RunActivity,
        descriptionOverride: String? = run.notes,
    ): IntervalsResult<IntervalsUploadResult> {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return IntervalsResult.Failure(message = "API key is not configured", isRetryable = false)
        }
        val externalId = resolveExternalId(run)
        val fitBytes = try {
            FitExporter.export(run)
        } catch (e: Exception) {
            return IntervalsResult.Failure(
                message = "FIT export failed: ${e.message?.take(80) ?: "unknown"}",
                isRetryable = false,
            )
        }

        return try {
            val response = httpClient.post("$baseUrl/api/v1/athlete/0/activities") {
                header(HttpHeaders.Authorization, buildBasicAuthHeader(trimmedKey))
                header(HttpHeaders.Accept, "application/json")
                run.name?.trim()?.takeIf { it.isNotEmpty() }?.let { parameter("name", it) }
                descriptionOverride?.trim()?.takeIf { it.isNotEmpty() }?.let { parameter("description", it) }
                parameter("external_id", externalId)
                setBody(
                    MultiPartFormDataContent(
                        formData {
                            append(
                                key = "file",
                                value = fitBytes,
                                headers = Headers.build {
                                    append(HttpHeaders.ContentType, "application/octet-stream")
                                    append(HttpHeaders.ContentDisposition, "filename=\"$externalId.fit\"")
                                },
                            )
                        }
                    )
                )
            }
            val body = response.bodyAsText()
            if (response.status.isSuccess()) {
                val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
                val activityId = obj?.get("id")?.jsonPrimitive?.contentOrNull
                    ?: obj?.get("icu_activity_id")?.jsonPrimitive?.contentOrNull
                IntervalsResult.Success(
                    IntervalsUploadResult(
                        activityId = activityId,
                        externalId = externalId,
                        alreadyExisted = response.status.value == 200,
                    )
                )
            } else {
                val code = response.status.value
                IntervalsResult.Failure(
                    statusCode = code,
                    message = formatHttpError(code),
                    isRetryable = code >= 500 || code == 429,
                )
            }
        } catch (e: Exception) {
            IntervalsResult.Failure(
                message = e.message?.take(120) ?: "Network error",
                isRetryable = true,
            )
        }
    }

    suspend fun updateActivityMetadata(
        apiKey: String,
        activityId: String,
        name: String?,
        description: String?,
    ): IntervalsResult<Unit> {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return IntervalsResult.Failure(message = "API key is not configured", isRetryable = false)
        }
        val trimmedActivityId = activityId.trim()
        if (trimmedActivityId.isEmpty()) {
            return IntervalsResult.Failure(message = "Missing Intervals.icu activity ID", isRetryable = false)
        }
        return try {
            val payload = ActivityUpdatePayload(
                name = name?.trim()?.takeIf { it.isNotEmpty() },
                description = description?.trim() ?: "",
            )
            val response = httpClient.put("$baseUrl/api/v1/activity/$trimmedActivityId") {
                header(HttpHeaders.Authorization, buildBasicAuthHeader(trimmedKey))
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(payload))
            }
            if (response.status.isSuccess()) {
                IntervalsResult.Success(Unit)
            } else {
                val code = response.status.value
                IntervalsResult.Failure(
                    statusCode = code,
                    message = formatHttpError(code),
                    isRetryable = code >= 500 || code == 429,
                )
            }
        } catch (e: Exception) {
            IntervalsResult.Failure(
                message = e.message?.take(120) ?: "Network error",
                isRetryable = true,
            )
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://intervals.icu"

        /**
         * Deterministic external_id independent of local SQLite auto-increment IDs,
         * preventing duplicate uploads even after uninstall + backup restore.
         */
        fun resolveExternalId(run: RunActivity): String =
            run.intervalsExternalId?.takeIf { it.isNotBlank() }
                ?: "iron_${run.startTime.epochSeconds}"

        @OptIn(ExperimentalEncodingApi::class)
        fun buildBasicAuthHeader(apiKey: String): String {
            val raw = "API_KEY:$apiKey".encodeToByteArray()
            return "Basic ${Base64.encode(raw)}"
        }

        private fun formatHttpError(statusCode: Int): String = when (statusCode) {
            401, 403 -> "Authentication failed (HTTP $statusCode). Check your API key."
            404 -> "Resource not found (HTTP 404)."
            429 -> "Rate limited by Intervals.icu (HTTP 429). Will retry later."
            in 500..599 -> "Intervals.icu server error (HTTP $statusCode)."
            else -> "Upload failed (HTTP $statusCode)."
        }
    }
}
