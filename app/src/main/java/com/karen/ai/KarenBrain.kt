package com.karen.ai

import java.util.Locale

object KarenBrain {
    fun reply(input: String): String {
        val text = input.lowercase(Locale.ROOT)
        return when {
            listOf("வணக்கம்", "hello", "hi", "வணக்க").any(text::contains) ->
                "வணக்கம்! நான் KAREN. என்ன உதவி வேண்டும்?"
            listOf("உன் பெயர்", "your name", "who are you").any(text::contains) ->
                "நான் KAREN AI assistant."
            listOf("நேரம்", "time").any(text::contains) ->
                "இந்த basic offline build-ல் live time service இன்னும் இணைக்கப்படவில்லை."
            listOf("நன்றி", "thank").any(text::contains) ->
                "சந்தோஷம்! இன்னும் என்ன செய்யலாம்?"
            else ->
                "உன் செய்தியைப் பெற்றேன். இப்போது நான் basic offline mode-ல் இருக்கிறேன்; முழு AI brain server இணைப்பு அடுத்த கட்டத்தில் சேர்க்கப்படும்."
        }
    }
}
