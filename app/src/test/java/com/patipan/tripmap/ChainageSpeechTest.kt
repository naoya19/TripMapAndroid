package com.patipan.tripmap

import com.patipan.tripmap.voice.chainageSpeech
import org.junit.Assert.assertEquals
import org.junit.Test

class ChainageSpeechTest {
    @Test fun thaiNumbersOnly() {
        assertEquals("ศูนย์ หนึ่งร้อย", chainageSpeech(100, true))
        assertEquals("ศูนย์ สองร้อย", chainageSpeech(200, true))
        assertEquals("สอง", chainageSpeech(2000, true))
        assertEquals("ศูนย์", chainageSpeech(0, true))
        assertEquals("หนึ่ง ห้าร้อยยี่สิบเอ็ด", chainageSpeech(1521, true))
    }
}
