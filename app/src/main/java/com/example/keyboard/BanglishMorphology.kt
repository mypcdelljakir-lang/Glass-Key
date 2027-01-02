package com.example.keyboard

/**
 * Bengali morphological suffix analyzer & inflector.
 *
 * Allows users to type naturally inflected words that are not explicitly listed in the
 * base dictionary (e.g. "bondhuder" -> "বন্ধুদের", "desher" -> "দেশের",
 * "officeer" -> "অফিসের", "kajgulo" -> "কাজগুলো", "bangladesher" -> "বাংলাদেশের",
 * "cheleta" -> "ছেলেটা", "dhakai" -> "ঢাকায়", "shikkhar" -> "শিক্ষার").
 */
object BanglishMorphology {
    private data class SuffixRule(
        val romanSuffix: String,
        val bnAfterVowel: String,
        val bnAfterConsonant: String,
        val bnAfterAa: String = bnAfterVowel,
        val minStemLen: Int = 2
    )

    // Ordered longest-first so compound suffixes (e.g. "gulote", "guloke", "tae") match before shorter ones
    private val SUFFIX_RULES: List<SuffixRule> = listOf(
        // Plural & compound case suffixes
        SuffixRule("gulote", "গুলোতে", "গুলোতে", minStemLen = 2),
        SuffixRule("guloke", "গুলোকে", "গুলোকে", minStemLen = 2),
        SuffixRule("gulor", "গুলোর", "গুলোর", minStemLen = 2),
        SuffixRule("gulo", "গুলো", "গুলো", minStemLen = 2),
        SuffixRule("gulate", "গুলাতে", "গুলাতে", minStemLen = 2),
        SuffixRule("gulake", "গুলাকে", "গুলাকে", minStemLen = 2),
        SuffixRule("gular", "গুলার", "গুলার", minStemLen = 2),
        SuffixRule("gula", "গুলা", "গুলা", minStemLen = 2),
        SuffixRule("dera", "দের", "দের", minStemLen = 3),
        SuffixRule("derke", "দেরকে", "দেরকে", minStemLen = 2),
        SuffixRule("der", "দের", "দের", minStemLen = 2),
        SuffixRule("tate", "টাতে", "টাতে", minStemLen = 2),
        SuffixRule("take", "টাকে", "টাকে", minStemLen = 2),
        SuffixRule("tao", "টাও", "টাও", minStemLen = 2),
        SuffixRule("tai", "টাই", "টাই", minStemLen = 2),
        SuffixRule("tar", "টার", "টার", minStemLen = 2),
        SuffixRule("tite", "টিতে", "টিতে", minStemLen = 2),
        SuffixRule("tike", "টিকে", "টিকে", minStemLen = 2),
        SuffixRule("tio", "টিও", "টিও", minStemLen = 2),
        SuffixRule("tir", "টির", "টির", minStemLen = 2),
        SuffixRule("tii", "টিই", "টিই", minStemLen = 2),
        SuffixRule("khan", "খান", "খান", minStemLen = 3),
        SuffixRule("khana", "খানা", "খানা", minStemLen = 3),
        SuffixRule("khani", "খানি", "খানি", minStemLen = 3),
        SuffixRule("ta", "টা", "টা", minStemLen = 2),
        SuffixRule("ti", "টি", "টি", minStemLen = 3),
        // Case & emphatic particles
        SuffixRule("teo", "তেও", "তেও", minStemLen = 2),
        SuffixRule("tei", "তেই", "তেই", minStemLen = 2),
        SuffixRule("keo", "কেও", "কেও", minStemLen = 2),
        SuffixRule("kei", "কেই", "কেই", minStemLen = 2),
        SuffixRule("ero", "েরও", "েরও", bnAfterAa = "রও", minStemLen = 3),
        SuffixRule("ra", "রা", "রা", minStemLen = 3),
        SuffixRule("ke", "কে", "কে", minStemLen = 3),
        SuffixRule("te", "তে", "তে", minStemLen = 3),
        SuffixRule("er", "র", "ের", bnAfterAa = "র", minStemLen = 2),
        SuffixRule("ar", "ার", "ার", bnAfterAa = "র", minStemLen = 3),
        SuffixRule("oy", "য়", "য়", bnAfterAa = "য়", minStemLen = 2),
        SuffixRule("ai", "াই", "াই", bnAfterAa = "ই", minStemLen = 3),
        SuffixRule("ei", "েই", "েই", bnAfterAa = "ই", minStemLen = 3),
        SuffixRule("io", "িও", "িও", bnAfterAa = "ও", minStemLen = 3),
        SuffixRule("eo", "েও", "েও", bnAfterAa = "ও", minStemLen = 3),
        SuffixRule("na", "না", "না", minStemLen = 3),
        SuffixRule("ni", "নি", "নি", minStemLen = 3),
        // Common Bengali suffixes for loanwords & nouns (e.g. "bazarwala", "deshbashi", "banglaprem")
        SuffixRule("wala", "ওয়ালা", "ওয়ালা", minStemLen = 3),
        SuffixRule("oala", "ওয়ালা", "ওয়ালা", minStemLen = 3),
        SuffixRule("hin", "হীন", "হীন", minStemLen = 3),
        SuffixRule("moy", "ময়", "ময়", minStemLen = 3),
        SuffixRule("purno", "পূর্ণ", "পূর্ণ", minStemLen = 3),
        // Single-letter final locative/emphatic markers (stricter minStemLen to avoid false splits)
        SuffixRule("e", "য়", "ে", bnAfterAa = "য়", minStemLen = 3),
        SuffixRule("y", "য়", "য়", bnAfterAa = "য়", minStemLen = 3),
        SuffixRule("r", "র", "ের", bnAfterAa = "র", minStemLen = 3),
        SuffixRule("o", "ও", "ও", minStemLen = 3)
    )

    private val BENGALI_KAR_CHARS = setOf('া', 'ি', 'ী', 'ু', 'ূ', 'ৃ', 'ে', 'ৈ', 'ো', 'ৌ')
    private val BENGALI_INDEP_VOWELS = setOf('অ', 'আ', 'ই', 'ঈ', 'উ', 'ঊ', 'ঋ', 'এ', 'ঐ', 'ও', 'ঔ')

    /**
     * Tries to split [word] into a known stem (resolved via [stemLookup]) plus a Bengali suffix.
     * Returns up to 3 well-formed inflected Bengali candidates.
     */
    fun inflect(word: String, stemLookup: (String) -> List<String>): List<String> {
        val len = word.length
        if (len < 4) return emptyList()
        val results = LinkedHashSet<String>()

        for (rule in SUFFIX_RULES) {
            if (len <= rule.romanSuffix.length) continue
            if (!word.endsWith(rule.romanSuffix)) continue
            val stem = word.substring(0, len - rule.romanSuffix.length)
            if (stem.length < rule.minStemLen) continue

            val stemCandidates = stemLookup(stem)
            if (stemCandidates.isEmpty()) continue

            for (bnStem in stemCandidates.take(2)) {
                if (bnStem.isEmpty() || bnStem.contains(' ')) continue
                val joined = attachSuffix(bnStem, rule)
                if (joined.isNotBlank()) results.add(joined)
                if (results.size >= 3) return results.toList()
            }
        }
        return results.toList()
    }

    private fun attachSuffix(bnStem: String, rule: SuffixRule): String {
        val last = bnStem.last()
        val endsWithAntosthoY = bnStem.endsWith("য়")
        val suffix = when {
            last == 'া' -> rule.bnAfterAa
            last in BENGALI_KAR_CHARS || last in BENGALI_INDEP_VOWELS || endsWithAntosthoY -> rule.bnAfterVowel
            last == 'ং' -> {
                // Anusvara becomes ঙ before vowel-initial kar suffixes like ের / ে
                if (rule.bnAfterConsonant.startsWith('ে')) {
                    return bnStem.dropLast(1) + "ঙ" + rule.bnAfterConsonant
                }
                rule.bnAfterVowel
            }
            last == '্' -> {
                // Strip dangling hasanta before attaching vowel/consonant suffix
                return bnStem.dropLast(1) + rule.bnAfterConsonant
            }
            last == 'ৎ' -> {
                if (rule.bnAfterConsonant.startsWith('ে')) {
                    return bnStem.dropLast(1) + "ত" + rule.bnAfterConsonant
                }
                rule.bnAfterConsonant
            }
            else -> rule.bnAfterConsonant
        }
        return bnStem + suffix
    }
}
