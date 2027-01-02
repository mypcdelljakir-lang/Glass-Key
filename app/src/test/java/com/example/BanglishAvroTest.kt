package com.example

import com.example.keyboard.BanglishEngine
import org.junit.Assert.assertTrue
import org.junit.Test

class BanglishAvroTest {

    @Test
    fun avroZeroShiftContextRules() {
        val cases = listOf(
            "torko" to "তর্ক",
            "kormo" to "কর্ম",
            "porbot" to "পর্বত",
            "borsha" to "বর্ষা",
            "dorpon" to "দর্পণ",
            "nirbachon" to "নির্বাচন",
            "maya" to "মায়া",
            "meye" to "মেয়ে",
            "doya" to "দয়া",
            "kheye" to "খেয়ে",
            "niye" to "নিয়ে",
            "diye" to "দিয়ে",
            "giye" to "গিয়ে",
            "bangali" to "বাঙালি",
            "rongin" to "রঙিন",
            "bhanga" to "ভাঙা",
            "bangla" to "বাংলা",
            "joy" to "জয়",
            "hoy" to "হয়",
            "noy" to "নয়",
            "bhoy" to "ভয়",
            "somoy" to "সময়",
            "nirman" to "নির্মাণ",
            "karon" to "কারণ",
            "borno" to "বর্ণ",
            "korno" to "কর্ণ",
            "hawa" to "হাওয়া",
            "howa" to "হওয়া",
            "dewa" to "দেওয়া",
            "newa" to "নেওয়া",
            "jawa" to "যাওয়া",
            "khowa" to "খোয়া",
            "bow" to "বৌ",
            "koro" to "করো"
        )

        val failures = mutableListOf<String>()
        for ((input, expected) in cases) {
            val outputs = BanglishEngine.transliterate(input)
            if (!outputs.contains(expected)) {
                failures.add("$input -> expected $expected, got $outputs")
            }
        }
        assertTrue("Failures:\n${failures.joinToString("\n")}", failures.isEmpty())
    }
}
