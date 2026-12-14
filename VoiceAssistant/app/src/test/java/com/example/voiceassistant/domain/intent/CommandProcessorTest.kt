package com.example.voiceassistant.domain.intent

import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandIntent
import com.example.voiceassistant.domain.model.SystemAppTarget
import com.example.voiceassistant.domain.model.WebSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandProcessorTest {

    private val processor = CommandProcessor()

    @Test
    fun `parses English and Hindi call commands accurately`() {
        val callName = processor.parseIntent("Call Rahul")
        assertTrue(callName is CommandIntent.CallContact)
        assertEquals("Rahul", (callName as CommandIntent.CallContact).contactQuery)
        assertEquals(null, callName.directNumber)

        val callNumber = processor.parseIntent("Call 9876543210")
        assertTrue(callNumber is CommandIntent.CallContact)
        assertEquals("9876543210", (callNumber as CommandIntent.CallContact).directNumber)

        val hindiCall = processor.parseIntent("राहुल को कॉल करो")
        assertTrue(hindiCall is CommandIntent.CallContact)
        assertEquals("राहुल", (hindiCall as CommandIntent.CallContact).contactQuery)
    }

    @Test
    fun `parses system app launches in English and Hindi`() {
        val yt = processor.parseIntent("Open YouTube")
        assertTrue(yt is CommandIntent.OpenApp)
        assertEquals(SystemAppTarget.YOUTUBE, (yt as CommandIntent.OpenApp).target)

        val whatsapp = processor.parseIntent("Open WhatsApp")
        assertTrue(whatsapp is CommandIntent.OpenApp)
        assertEquals(SystemAppTarget.WHATSAPP, (whatsapp as CommandIntent.OpenApp).target)

        val maps = processor.parseIntent("Open Google Maps")
        assertTrue(maps is CommandIntent.OpenApp)
        assertEquals(SystemAppTarget.GOOGLE_MAPS, (maps as CommandIntent.OpenApp).target)

        assertEquals(CommandIntent.OpenCamera, processor.parseIntent("Open camera"))
        assertEquals(CommandIntent.OpenSettings, processor.parseIntent("Open settings"))
        assertEquals(CommandIntent.OpenCamera, processor.parseIntent("कैमरा खोलो"))
    }

    @Test
    fun `parses web searches and URLs`() {
        val google = processor.parseIntent("Search Google for Jetpack Compose")
        assertTrue(google is CommandIntent.WebSearch)
        assertEquals(WebSearchEngine.GOOGLE, (google as CommandIntent.WebSearch).engine)
        assertEquals("Jetpack Compose", google.query)

        val youtube = processor.parseIntent("Search YouTube for lo fi beats")
        assertTrue(youtube is CommandIntent.WebSearch)
        assertEquals(WebSearchEngine.YOUTUBE, (youtube as CommandIntent.WebSearch).engine)

        val url = processor.parseIntent("Open website wikipedia.org")
        assertTrue(url is CommandIntent.OpenUrl)
        assertEquals("https://wikipedia.org", (url as CommandIntent.OpenUrl).url)
    }

    @Test
    fun `parses network status queries and falls back to online AI for general questions`() {
        assertEquals(
            CommandIntent.CheckNetworkStatus,
            processor.parseIntent("Tell me whether internet is connected")
        )
        assertEquals(
            CommandIntent.CheckNetworkStatus,
            processor.parseIntent("इंटरनेट चल रहा है क्या")
        )

        val ai = processor.parseIntent("What is the capital of India")
        assertTrue(ai is CommandIntent.AskAI)
        assertEquals("What is the capital of India", (ai as CommandIntent.AskAI).prompt)
    }

    @Test
    fun `detects Hindi script automatically`() {
        val cmd = processor.process("कैमरा खोलो", AssistantLanguage.ENGLISH)
        assertEquals(AssistantLanguage.HINDI, cmd.language)
    }
}
