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

    @Test
    fun `detects Hey Naina off, on, and nahi nahi interrupt commands`() {
        assertTrue(CommandProcessor.isNainaOffCommand("Hey Naina band ho ja"))
        assertTrue(CommandProcessor.isNainaOffCommand("हे नैना बंद हो जा"))
        assertTrue(CommandProcessor.isNainaOnCommand("Hey Naina on ho ja"))
        assertTrue(CommandProcessor.isNainaOnCommand("हे नैना चालू हो जा"))

        val interrupt = CommandProcessor.parseInterruptCommand("नहीं नहीं")
        assertTrue(interrupt.first)
        assertEquals("", interrupt.second)

        val interruptWithFollowUp = CommandProcessor.parseInterruptCommand("nahi nahi open camera")
        assertTrue(interruptWithFollowUp.first)
        assertEquals("open camera", interruptWithFollowUp.second)
    }

    @Test
    fun `parses incoming call pickup and reject intents and voice decisions`() {
        assertEquals(CommandIntent.AnswerCall, processor.parseIntent("pick up the call"))
        assertEquals(CommandIntent.AnswerCall, processor.parseIntent("call uthao"))
        assertEquals(CommandIntent.AnswerCall, processor.parseIntent("कॉल उठाओ"))
        assertEquals(CommandIntent.RejectCall, processor.parseIntent("reject call"))
        assertEquals(CommandIntent.RejectCall, processor.parseIntent("call kaat do"))

        assertEquals(true, CommandProcessor.parseIncomingCallDecision("pickup"))
        assertEquals(true, CommandProcessor.parseIncomingCallDecision("उठाओ"))
        assertEquals(true, CommandProcessor.parseIncomingCallDecision("haan"))
        assertEquals(false, CommandProcessor.parseIncomingCallDecision("reject"))
        assertEquals(false, CommandProcessor.parseIncomingCallDecision("काटो"))
        assertEquals(null, CommandProcessor.parseIncomingCallDecision("open camera"))
    }

    @Test
    fun `parses expanded Hinglish app, call, and offline time-date queries`() {
        val yt = processor.parseIntent("youtube chalu karo")
        assertTrue(yt is CommandIntent.OpenApp)
        assertEquals(SystemAppTarget.YOUTUBE, (yt as CommandIntent.OpenApp).target)

        assertEquals(CommandIntent.OpenCamera, processor.parseIntent("camera khol do"))

        val call1 = processor.parseIntent("rahul ko call kar")
        assertTrue(call1 is CommandIntent.CallContact)
        assertEquals("rahul", (call1 as CommandIntent.CallContact).contactQuery)

        val call2 = processor.parseIntent("call lagao rahul ko")
        assertTrue(call2 is CommandIntent.CallContact)
        assertEquals("rahul", (call2 as CommandIntent.CallContact).contactQuery)

        assertEquals(CommandIntent.GetTimeDate, processor.parseIntent("time kya hua"))
        assertEquals(CommandIntent.GetTimeDate, processor.parseIntent("आज की तारीख क्या है"))
    }
}
