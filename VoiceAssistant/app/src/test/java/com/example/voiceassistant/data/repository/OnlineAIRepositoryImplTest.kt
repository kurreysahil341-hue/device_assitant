package com.example.voiceassistant.data.repository

import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.SecurityAssessment
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.OnlineAIResult
import com.example.voiceassistant.domain.repository.SecureStorageRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlinx.serialization.json.Json
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class OnlineAIRepositoryImplTest {

    private lateinit var okHttpClient: OkHttpClient
    private lateinit var secureStorage: SecureStorageRepository
    private lateinit var securityChecker: DeviceSecurityChecker
    private lateinit var repository: OnlineAIRepositoryImpl

    @Before
    fun setup() {
        okHttpClient = mockk()
        secureStorage = mockk {
            every { getAiBackendUrl() } returns ""
            every { getAiAuthToken() } returns "secret-token-123"
        }
        securityChecker = mockk {
            every { assess() } returns SecurityAssessment(isTamperSuspected = false)
        }
        repository = OnlineAIRepositoryImpl(
            okHttpClient = okHttpClient,
            json = Json { ignoreUnknownKeys = true },
            secureStorageRepository = secureStorage,
            deviceSecurityChecker = securityChecker
        )
    }

    @Test
    fun `rejects cleartext http backend URLs without making network call`() = runTest {
        val result = repository.askAssistant(
            query = "Hello",
            language = AssistantLanguage.ENGLISH,
            backendUrl = "http://insecure.example.com/ai"
        )

        assertTrue(result is OnlineAIResult.Failure)
        verify(exactly = 0) { okHttpClient.newCall(any()) }
    }

    @Test
    fun `blocks AI call when tamper is suspected`() = runTest {
        every { securityChecker.assess() } returns SecurityAssessment(isTamperSuspected = true)

        val result = repository.askAssistant(
            query = "Hello",
            language = AssistantLanguage.ENGLISH,
            backendUrl = "https://secure.example.com/ai"
        )

        assertTrue(result is OnlineAIResult.Failure)
        verify(exactly = 0) { okHttpClient.newCall(any()) }
    }

    @Test
    fun `sends HTTPS POST with Bearer token from encrypted storage`() = runTest {
        val requestSlot = slot<Request>()
        val mockCall = mockk<Call>()
        every { okHttpClient.newCall(capture(requestSlot)) } returns mockCall
        every { mockCall.execute() } answers {
            Response.Builder()
                .request(requestSlot.captured)
                .protocol(Protocol.HTTP_2)
                .code(200)
                .message("OK")
                .body("""{"reply":"Hello from secure AI"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }

        val result = repository.askAssistant(
            query = "Hi",
            language = AssistantLanguage.ENGLISH,
            backendUrl = "https://secure.example.com/ai"
        )

        assertTrue(result is OnlineAIResult.Success)
        assertEquals("Hello from secure AI", (result as OnlineAIResult.Success).reply)
        assertEquals("Bearer secret-token-123", requestSlot.captured.header("Authorization"))
        assertEquals("https", requestSlot.captured.url.scheme)
    }

    @Test
    fun `handles UnknownHostException gracefully without crashing offline tests`() = runTest {
        val mockCall = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns mockCall
        every { mockCall.execute() } throws UnknownHostException("Unable to resolve host")

        val result = repository.askAssistant(
            query = "Hello",
            language = AssistantLanguage.ENGLISH,
            backendUrl = "https://secure.example.com/ai"
        )

        assertTrue(result is OnlineAIResult.Failure)
    }

    @Test
    fun `handles SocketTimeoutException gracefully`() = runTest {
        val mockCall = mockk<Call>()
        every { okHttpClient.newCall(any()) } returns mockCall
        every { mockCall.execute() } throws SocketTimeoutException("timeout")

        val result = repository.askAssistant(
            query = "Hello",
            language = AssistantLanguage.HINDI,
            backendUrl = "https://secure.example.com/ai"
        )

        assertTrue(result is OnlineAIResult.Failure)
    }
}
