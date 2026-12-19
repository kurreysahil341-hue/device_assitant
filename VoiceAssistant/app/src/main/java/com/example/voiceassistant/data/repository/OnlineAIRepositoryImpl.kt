package com.example.voiceassistant.data.repository

import com.example.voiceassistant.BuildConfig
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.OnlineAIRepository
import com.example.voiceassistant.domain.repository.OnlineAIResult
import com.example.voiceassistant.domain.repository.SecureStorageRepository
import com.example.voiceassistant.utils.BilingualTextProvider.pick
import com.example.voiceassistant.utils.InputSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class AiProxyRequest(
    val query: String,
    val language: String
)

@Serializable
private data class AiProxyResponse(
    val reply: String? = null,
    val response: String? = null,
    val answer: String? = null,
    val error: String? = null
)

@Singleton
class OnlineAIRepositoryImpl @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val secureStorageRepository: SecureStorageRepository,
    private val deviceSecurityChecker: DeviceSecurityChecker
) : OnlineAIRepository {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun askAssistant(
        query: String,
        language: AssistantLanguage,
        backendUrl: String
    ): OnlineAIResult = withContext(Dispatchers.IO) {
        val security = deviceSecurityChecker.assess()
        if (security.isTamperSuspected) {
            return@withContext OnlineAIResult.Failure(
                pick(
                    language,
                    "Online AI requests are blocked because app integrity checks failed. Offline device commands remain available.",
                    "ऐप सुरक्षा जांच विफल होने के कारण ऑनलाइन AI अनुरोध रोक दिए गए हैं। ऑफ़लाइन कमांड अभी भी उपलब्ध हैं।"
                )
            )
        }

        val rawUrl = backendUrl.trim()
            .ifBlank { secureStorageRepository.getAiBackendUrl() }
            .ifBlank { BuildConfig.DEFAULT_AI_BACKEND_URL.trim() }

        val targetUrl = InputSanitizer.validateHttpsUrl(rawUrl)
            ?: return@withContext OnlineAIResult.Failure(
                pick(
                    language,
                    "A valid HTTPS AI backend URL is not configured. Add an https:// endpoint in Settings. All offline commands still work.",
                    "मान्य HTTPS AI बैकएंड URL सेट नहीं है। सेटिंग्स में https:// एंडपॉइंट जोड़ें। सभी ऑफ़लाइन कमांड काम करते रहेंगे।"
                )
            )

        val sanitizedQuery = InputSanitizer.sanitizeCommandText(query)
        if (sanitizedQuery.isBlank()) {
            return@withContext OnlineAIResult.Failure(
                pick(language, "Empty query cannot be processed.", "खाली प्रश्न प्रोसेस नहीं किया जा सकता।")
            )
        }

        val payload = json.encodeToString(
            AiProxyRequest.serializer(),
            AiProxyRequest(query = sanitizedQuery, language = language.speechLocaleTag)
        )

        val requestBuilder = Request.Builder()
            .url(targetUrl)
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .header("Cache-Control", "no-store")

        val authToken = secureStorageRepository.getAiAuthToken()
        if (authToken.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer $authToken")
        }

        return@withContext try {
            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use OnlineAIResult.Failure(
                        pick(
                            language,
                            "The AI server returned an error (HTTP ${response.code}). Please try again later.",
                            "AI सर्वर से त्रुटि मिली (HTTP ${response.code})। कृपया बाद में पुनः प्रयास करें।"
                        )
                    )
                }

                val body = response.body ?: return@use OnlineAIResult.Failure(
                    pick(
                        language,
                        "Received an empty response from the AI service.",
                        "AI सेवा से खाली उत्तर मिला।"
                    )
                )
                val subtype = body.contentType()?.subtype?.lowercase()
                if (subtype != null && !subtype.contains("json")) {
                    return@use OnlineAIResult.Failure(
                        pick(
                            language,
                            "The AI server returned an unexpected response format.",
                            "AI सर्वर से अमान्य प्रारूप में उत्तर मिला।"
                        )
                    )
                }

                val source = body.source()
                if (source.request(MAX_RESPONSE_BYTES + 1L)) {
                    return@use OnlineAIResult.Failure(
                        pick(
                            language,
                            "The AI server response exceeded the safe size limit.",
                            "AI सर्वर का उत्तर सुरक्षित आकार सीमा से अधिक है।"
                        )
                    )
                }
                val rawBody = source.buffer.readUtf8()

                val parsed = runCatching {
                    json.decodeFromString(AiProxyResponse.serializer(), rawBody)
                }.getOrNull()

                val replyText = parsed?.reply?.takeIf { it.isNotBlank() }
                    ?: parsed?.response?.takeIf { it.isNotBlank() }
                    ?: parsed?.answer?.takeIf { it.isNotBlank() }

                if (replyText != null) {
                    OnlineAIResult.Success(InputSanitizer.sanitizeCommandText(replyText))
                } else if (!parsed?.error.isNullOrBlank()) {
                    OnlineAIResult.Failure(InputSanitizer.sanitizeCommandText(parsed!!.error!!))
                } else {
                    OnlineAIResult.Failure(
                        pick(
                            language,
                            "Received an empty response from the AI service.",
                            "AI सेवा से खाली उत्तर मिला।"
                        )
                    )
                }
            }
        } catch (_: SocketTimeoutException) {
            OnlineAIResult.Failure(
                pick(
                    language,
                    "The AI request timed out. Please check your connection and try again.",
                    "AI अनुरोध का समय समाप्त हो गया। कृपया इंटरनेट जांचें और फिर प्रयास करें।"
                )
            )
        } catch (_: IOException) {
            OnlineAIResult.Failure(
                pick(
                    language,
                    "Unable to reach the AI server over HTTPS. Check your connection or backend configuration.",
                    "HTTPS के माध्यम से AI सर्वर से संपर्क नहीं हो सका। इंटरनेट या बैकएंड सेटिंग्स जांचें।"
                )
            )
        } catch (_: Exception) {
            OnlineAIResult.Failure(
                pick(
                    language,
                    "Something went wrong while talking to the AI service.",
                    "AI सेवा से बात करते समय कुछ गड़बड़ हो गई।"
                )
            )
        }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 65_536L
    }
}
