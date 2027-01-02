package com.example.keyboard

import android.content.Context
import org.json.JSONObject
import kotlin.math.abs

/**
 * BanglishEngine v2 — 100% offline, Kotlin-native multi-tier Bangla phonetic engine
 * inspired by modern cross-platform phonetic IME architecture (Trie + Morphology + Fuzzy + DP):
 *
 * 1. User Fast Messages (`,,` trigger) & Custom Personal Shortcuts
 * 2. Learned personal Roman -> Bangla preference (always #1)
 * 3. Curated multi-spelling alias dictionary (700+ core Bangla + chat + loanword entries)
 * 4. Phonetic skeleton O(1) index (catches unseen sh/s/ss, v/bh, f/ph, c/ch/chh, z/j, ii/ee, uu/oo variants)
 * 5. Morphological suffix analyzer (e.g. "bondhuder" -> "বন্ধুদের", "officeer" -> "অফিসের", "kajgulo" -> "কাজগুলো")
 * 6. Damerau-Levenshtein fuzzy typo recovery (edit distance <= 1 for length >= 4)
 * 7. DP joined-word splitter (e.g. "bujteparcina" -> "বুঝতে পারছিনা", "amikorte" -> "আমি করতে")
 * 8. PhoneticRuleTrie multi-hypothesis transliterator (top 4 ranked natural Bengali candidates
 *    including reph, folas, conjuncts, geminates, inherent vowel rules, and loanword endings)
 * 9. RankedPrefixTrie O(L+K) instant frequency-ranked prefix completions
 * 10. Raw English spelling always preserved in suggestions for effortless mixed Bangla+English typing
 */
object BanglishEngine {
    private const val PREFS_NAME = "glasskey_banglish_prefs"
    private const val KEY_LEARNED_MAPPINGS = "learned_roman_to_bn_json"
    private const val KEY_LEARNED_WORDS = "learned_bn_freq_json"
    private const val KEY_CUSTOM_SHORTCUTS = "custom_shortcuts_json"
    private const val MAX_LEARNED_ENTRIES = 800

    /** 6 Bengali spelling marks revealed when long-pressing Enter in Banglish mode. */
    val BENGALI_SPECIAL_MARKS = listOf("ঁ", "ং", "ঃ", "ৎ", "্", "।")

    /** Built-in Bengali Fast Messages triggered by typing `,,` in Banglish mode. */
    val DEFAULT_FAST_MESSAGES = listOf(
        "আসসালামু আলাইকুম",
        "আলহামদুলিল্লাহ ভালো আছি, আপনি কেমন আছেন?",
        "আমি এখন ব্যস্ত আছি, পরে কল করছি।",
        "ঠিক আছে, আমি দেখছি।",
        "ইনশাআল্লাহ দেখা হবে।",
        "ধন্যবাদ ভাই!",
        "একটু পরে মেসেজ দিচ্ছি।",
        "আমার বাসার লোকেশন পাঠাচ্ছি।",
        "ওয়ালাইকুম আসসালাম"
    )

    private val learnedMappings = linkedMapOf<String, String>()
    private val learnedWordFreq = linkedMapOf<String, Int>()
    private val customShortcuts = linkedMapOf<String, String>()
    private var cacheLoaded = false

    private val DEFAULT_STARTERS = listOf(
        "আমি", "তুমি", "কেমন", "ভালো", "হ্যাঁ", "না", "আসসালামু", "ধন্যবাদ",
        "এখন", "আজকে", "কোথায়", "কী", "কি", "আমার", "তোমার", "আমরা",
        "সবাই", "একটু", "খুব", "ভাই", "আপু", "ওকে", "ইনশাআল্লাহ", "মাশাআল্লাহ",
        "শুভ", "দোয়া", "আল্লাহ", "সালাম", "হবে", "করবো"
    )

    private val NEXT_WORD_MAP: Map<String, List<String>> = mapOf(
        "আমি" to listOf("ভালো", "এখন", "যাবো", "পারবো", "জানি", "বুঝতে", "একটু", "তোমাকে", "বাড়ি", "বাসায়"),
        "তুমি" to listOf("কেমন", "কোথায়", "কি", "কী", "এখন", "কবে", "কখন", "ভালো", "কি করছো"),
        "আপনি" to listOf("কেমন", "কোথায়", "এখন", "কবে", "ভালো", "কি", "একটু"),
        "কেমন" to listOf("আছো", "আছেন", "লাগছে", "হলো", "আছিস", "চলছে"),
        "ভালো" to listOf("আছি", "লাগছে", "থাকো", "থাকবেন", "হয়েছে", "বাসি", "না", "খবর"),
        "আসসালামু" to listOf("আলাইকুম"),
        "ওয়ালাইকুম" to listOf("আসসালাম"),
        "আলহামদুলিল্লাহ" to listOf("ভালো", "আমি", "সব", "অনেক"),
        "শুভ" to listOf("সকাল", "রাত্রি", "দুপুর", "সন্ধ্যা", "বিকেল", "জন্মদিন", "নববর্ষ"),
        "ঈদ" to listOf("মোবারক"),
        "কি" to listOf("করো", "করছো", "অবস্থা", "খবর", "হয়েছে", "বলছো", "লাগবে"),
        "কী" to listOf("করো", "করছো", "অবস্থা", "খবর", "হয়েছে", "বলো"),
        "আমার" to listOf("নাম", "মনে", "বাসা", "ফোন", "কাজ", "সাথে", "কাছে", "ভালো", "টাকা"),
        "তোমার" to listOf("নাম", "বাসা", "কাজ", "সাথে", "কাছে", "খবর", "কি"),
        "আমাদের" to listOf("দেশ", "বাসা", "কাজ", "সাথে", "স্কুল", "কলেজ", "পরিবার"),
        "এখন" to listOf("কি", "কোথায়", "যাবো", "বাসায়", "আছি", "ফ্রি", "কাজ"),
        "আজকে" to listOf("কি", "অনেক", "ভালো", "বাসায়", "যাবো", "দেখা", "খুব"),
        "অনেক" to listOf("ভালো", "ধন্যবাদ", "সুন্দর", "কষ্ট", "মজা", "বড়", "দিন", "টাকা"),
        "খুব" to listOf("ভালো", "সুন্দর", "মজা", "খুশি", "কষ্ট", "তাড়াতাড়ি", "প্রয়োজন"),
        "না" to listOf("ভাই", "আমি", "এখন", "হয়নি", "পারবো", "জানি"),
        "হ্যাঁ" to listOf("ভাই", "আমি", "ঠিক", "অবশ্যই", "আছি", "হয়েছে"),
        "ঠিক" to listOf("আছে", "বলেছো", "হয়েছে", "সময়"),
        "মনে" to listOf("হয়", "হচ্ছে", "আছে", "পড়ছে", "করি", "থাকে"),
        "দেখা" to listOf("হবে", "যাবে", "করি", "দরকার"),
        "কথা" to listOf("হবে", "বলি", "আছে", "বলো", "বলছি", "মনে"),
        "বুঝতে" to listOf("পারছি", "পারছিনা", "পারলাম", "পেরেছি", "পারবো"),
        "ইনশাআল্লাহ" to listOf("হবে", "ভালো", "দেখা", "আমি", "সব"),
        "ধন্যবাদ" to listOf("ভাই", "আপু", "অনেক", "আপনাকে", "তোমাকে"),
        "কোথায়" to listOf("আছো", "আছেন", "যাবে", "যাও", "গিয়েছিলে"),
        "কবে" to listOf("যাবে", "আসবে", "দেখা", "হবে", "পাবো"),
        "একটু" to listOf("অপেক্ষা", "পরে", "দাঁড়াও", "সাহায্য", "দেখো", "কথা")
    )

    private val CURATED_ENTRIES: List<Pair<List<String>, List<String>>> = listOf(
        // === High-frequency pronouns & core grammar ===
        listOf("আমি") to listOf("ami", "aamii", "amii"),
        listOf("তুমি") to listOf("tumi", "tmi", "tumii"),
        listOf("তোমরা") to listOf("tomra", "tmra"),
        listOf("আমরা") to listOf("amra"),
        listOf("আমার") to listOf("amar", "amr"),
        listOf("তোমার") to listOf("tomar", "tmr", "tomr"),
        listOf("আমাদের") to listOf("amader", "amdr"),
        listOf("তোমাদের") to listOf("tomader", "tmdr"),
        listOf("আপনি") to listOf("apni", "apnii"),
        listOf("আপনার") to listOf("apnar", "apnr"),
        listOf("আপনারা") to listOf("apnara"),
        listOf("আপনাদের") to listOf("apnader"),
        listOf("তুই") to listOf("tui", "tuii"),
        listOf("তোর") to listOf("tor"),
        listOf("তোরা") to listOf("tora"),
        listOf("তোকে") to listOf("toke"),
        listOf("আমাকে") to listOf("amake", "amke", "amk"),
        listOf("তোমাকে") to listOf("tomake", "tmke", "tmk"),
        listOf("আপনাকে") to listOf("apnake", "apnk"),
        listOf("ও") to listOf("o"),
        listOf("ওরা") to listOf("ora"),
        listOf("ওর") to listOf("or"),
        listOf("ওদের") to listOf("oder"),
        listOf("ওকে") to listOf("ok", "okay", "oke"),
        listOf("সে") to listOf("se", "she"),
        listOf("তার", "তাঁর") to listOf("tar"),
        listOf("তাঁর") to listOf("tnar", "taar"),
        listOf("তারা", "তাঁরা") to listOf("tara"),
        listOf("তাদের", "তাঁদের") to listOf("tader"),
        listOf("তাঁদের") to listOf("tnader"),
        listOf("তাকে", "তাঁকে") to listOf("take"),
        listOf("ইনি") to listOf("ini"),
        listOf("উনি") to listOf("uni"),
        listOf("উনার") to listOf("unar"),
        listOf("উনাকে") to listOf("unake"),
        listOf("এটা", "এইটা") to listOf("eta", "aita"),
        listOf("ওটা", "ঐটা") to listOf("ota", "oita"),
        listOf("সেটা") to listOf("seta", "sheta"),
        listOf("যেটা") to listOf("jeta", "zeta"),
        listOf("এগুলো") to listOf("egulo", "egula"),
        listOf("ওগুলো") to listOf("ogulo", "ogula"),
        listOf("সেগুলো") to listOf("segulo", "segula", "shegulo"),
        listOf("যেগুলো") to listOf("jegulo", "jegula"),
        listOf("এই") to listOf("ei", "ey", "ai"),
        listOf("ঐ") to listOf("oi"),
        listOf("কি", "কী") to listOf("ki"),
        listOf("কী") to listOf("kii", "kee"),
        listOf("কে") to listOf("ke"),
        listOf("কার") to listOf("kar"),
        listOf("কাকে") to listOf("kake"),
        listOf("কেন") to listOf("keno", "kno", "ken"),
        listOf("কিভাবে") to listOf("kivabe", "kibhabe", "kivbe"),
        listOf("কত") to listOf("koto", "kto"),
        listOf("কোন", "কোণ") to listOf("kon"),
        listOf("কোথায়") to listOf("kothay", "kothai", "kothae", "kothy"),
        listOf("কখন") to listOf("kokhon", "kkhn", "kokhn"),
        listOf("কবে") to listOf("kobe", "kbe"),
        listOf("কেমন") to listOf("kemon", "kmon", "kamon", "kmn"),
        listOf("আর", "এবং") to listOf("ar", "aar"),
        listOf("এবং") to listOf("ebong"),
        listOf("বা") to listOf("ba"),
        listOf("অথবা") to listOf("othoba"),
        listOf("কিন্তু") to listOf("kintu", "kntu"),
        listOf("তবে") to listOf("tobe"),
        listOf("যদি") to listOf("jodi", "zodi"),
        listOf("যদিও") to listOf("jodio", "zodio"),
        listOf("তবুও") to listOf("tobuo"),
        listOf("তাহলে") to listOf("tahole", "taile", "thle"),
        listOf("কারণ") to listOf("karon", "karn", "krn"),
        listOf("জন্য") to listOf("jonno", "jnno", "jonyo", "jono"),
        listOf("সাথে") to listOf("sathe", "shathe", "sthe"),
        listOf("দিয়ে") to listOf("diye", "diya"),
        listOf("নিয়ে") to listOf("niye", "niya"),
        listOf("থেকে") to listOf("theke", "thke", "theka"),
        listOf("পর্যন্ত") to listOf("porjonto", "prjnto", "porzonto"),
        listOf("কাছে") to listOf("kache", "kase", "kachhe"),
        listOf("মধ্যে") to listOf("moddhe", "modhe", "mdhe"),
        listOf("মাঝে") to listOf("majhe", "maje"),
        listOf("উপরে") to listOf("upore", "upre", "opore"),
        listOf("নিচে") to listOf("niche", "nise", "nichhe"),
        listOf("সামনে") to listOf("samne", "shamne"),
        listOf("পিছনে") to listOf("pichone", "pisone", "pechone"),
        listOf("পাশে") to listOf("pashe", "pase"),
        listOf("ভেতরে") to listOf("vetore", "bhetore", "vitore", "bhitore"),
        listOf("বাইরে") to listOf("baire", "bahire"),
        listOf("আগে") to listOf("age", "aage"),
        listOf("পরে", "পড়ে") to listOf("pore"),
        listOf("পড়ে") to listOf("porhe", "porye"),
        listOf("তাই") to listOf("tai"),
        listOf("না") to listOf("na", "naa"),
        listOf("নাই", "নেই") to listOf("nai", "nei"),
        listOf("হ্যাঁ", "হাঁ") to listOf("hyan", "haa", "ha", "hya"),
        listOf("জি", "জ্বী") to listOf("ji", "jii", "jee", "g"),
        listOf("হুম", "হুঁ") to listOf("hm", "hmm", "hmmm", "hum"),
        listOf("আচ্ছা") to listOf("accha", "acca", "assa", "acha", "achha", "achcha"),
        listOf("অবশ্যই") to listOf("oboshshoi", "obossoi", "obosshoi", "oboshoi"),
        listOf("নিশ্চয়ই") to listOf("nishchoi", "nischoy"),
        listOf("মোটামুটি") to listOf("motamuti", "mtamuti"),
        listOf("আসলে") to listOf("asole", "ashole"),
        listOf("হয়তো") to listOf("hoyto", "hoito"),
        listOf("এমন") to listOf("emon", "amon"),
        listOf("তেমন") to listOf("temon"),
        listOf("যেমন") to listOf("jemon", "zemon"),
        listOf("যত") to listOf("joto", "zoto"),
        listOf("তত") to listOf("toto"),
        listOf("এখনো") to listOf("ekhono", "akhono", "ekhno"),
        listOf("তখনো") to listOf("tokhono"),
        listOf("কখনো") to listOf("kokhono", "kkhno"),
        listOf("সবসময়") to listOf("shobsomoy", "sobsomoy", "shbsmy"),
        listOf("প্রায়") to listOf("pray", "prai"),
        listOf("শুধু") to listOf("shudhu", "sudhu"),
        listOf("অন্য") to listOf("onno", "onyo"),
        listOf("নিজে") to listOf("nije"),
        listOf("নিজের") to listOf("nijer"),
        listOf("নিজেদের") to listOf("nijeder"),
        listOf("একে") to listOf("eke"),
        listOf("অন্যান্য") to listOf("onnanno", "onyanyo"),

        // === Ambiguous pairs from Banglu guide ===
        listOf("টাকা", "তাকা") to listOf("taka", "tk"),
        listOf("তিন", "টিন") to listOf("tin"),
        listOf("টিন") to listOf("tiin"),
        listOf("দিন", "ডিন") to listOf("din"),
        listOf("ডান", "দান") to listOf("dan"),
        listOf("চাই", "ছাই") to listOf("chai", "cai"),
        listOf("ছাই") to listOf("chhai"),
        listOf("ছয়") to listOf("c", "choy", "chhoy", "soy"),
        listOf("বাম") to listOf("bam"),
        listOf("কান") to listOf("kan"),
        listOf("কাল", "কালো") to listOf("kal", "kaal"),
        listOf("কালো") to listOf("kalo"),
        listOf("সাদা") to listOf("sada", "shada"),
        listOf("লাল") to listOf("lal"),
        listOf("নীল") to listOf("nil", "neel"),
        listOf("সবুজ") to listOf("sobuj", "shobuj"),
        listOf("হলুদ") to listOf("holud"),

        // === `চ্ছ` variants ===
        listOf("পাচ্ছি") to listOf("pacci", "pacchi", "passi", "pachchi"),
        listOf("ইচ্ছা") to listOf("iccha", "icca", "issa", "ichchha", "icha"),
        listOf("হচ্ছে") to listOf("hocche", "hocce", "hochche", "hosse", "hoche"),
        listOf("খাচ্ছি") to listOf("khacchi", "khacci", "khassi", "khachchi"),
        listOf("দিচ্ছি") to listOf("dicchi", "dicci", "dissi", "dichchi"),
        listOf("নিচ্ছি") to listOf("nicchi", "nicci", "nissi", "nichchi"),
        listOf("চাচ্ছি") to listOf("chacchi", "chacci", "chassi", "cacci"),
        listOf("ঘুমাচ্ছি") to listOf("ghumacchi", "ghumacci", "ghumassi"),
        listOf("যাচ্ছি") to listOf("jacchi", "jacci", "jassi", "jachchi"),
        listOf("আসছি") to listOf("ashchi", "aschi", "asci", "ashsi", "assi"),
        listOf("পাচ্ছো") to listOf("paccho", "pacco", "passo"),
        listOf("যাচ্ছো") to listOf("jaccho", "jacco", "jasso"),
        listOf("খাচ্ছো") to listOf("khaccho", "khacco", "khasso"),
        listOf("হচ্ছো") to listOf("hoccho", "hocco", "hosso"),
        listOf("উচ্চ") to listOf("uccho", "ucco", "ucho"),
        listOf("স্বচ্ছ") to listOf("swoccho", "soccho", "socco"),
        listOf("বিচ্ছেদ") to listOf("bicched", "bicced"),
        listOf("তুচ্ছ") to listOf("tuccho", "tucco"),
        listOf("স্বাস্থ্যবান") to listOf("swasthoban", "shasthoban"),

        // === `ছি` / `ছো` / `ছে` variants ===
        listOf("করছি") to listOf("korchi", "korsi", "korci", "korchhi", "krci", "krsi"),
        listOf("বলছি") to listOf("bolchi", "bolsi", "bolci", "bolchhi"),
        listOf("দেখছি") to listOf("dekhchi", "dekhsi", "dekhci", "dekhchhi"),
        listOf("ভাবছি") to listOf("bhabchi", "vabchi", "vabsi", "vabci", "bhabsi"),
        listOf("শুনছি") to listOf("shunchi", "sunsi", "shunsi", "shunci", "sunci", "sunchi"),
        listOf("লিখছি") to listOf("likhchi", "likhsi", "likhci", "likhchhi"),
        listOf("পড়ছি") to listOf("porchi", "porsi", "porci", "porchhi"),
        listOf("খেলছি") to listOf("khelchi", "khelsi", "khelci", "khelchhi"),
        listOf("বুঝছি") to listOf("bujhchi", "bujhsi", "bujsi", "bujci", "bujchhi"),
        listOf("পারছি") to listOf("parchi", "parsi", "parci", "parchhi"),
        listOf("বসছি") to listOf("boschi", "bossi", "bosci"),
        listOf("চলছি") to listOf("cholchi", "cholsi", "cholci"),
        listOf("করছো") to listOf("korcho", "korso", "korco", "korchho"),
        listOf("বলছো") to listOf("bolcho", "bolso", "bolco", "bolchho"),
        listOf("দেখছো") to listOf("dekhcho", "dekhso", "dekhco"),
        listOf("ভাবছো") to listOf("bhabcho", "vabcho", "vabso", "vabco"),
        listOf("শুনছো") to listOf("shuncho", "sunso", "shunso", "shunco"),
        listOf("লিখছো") to listOf("likhcho", "likhso", "likhco"),
        listOf("করছে") to listOf("korche", "korse", "korce"),
        listOf("বলছে") to listOf("bolche", "bolse", "bolce"),
        listOf("দেখছে") to listOf("dekhche", "dekhse", "dekhce"),
        listOf("চলছে") to listOf("cholche", "cholse", "colse"),
        listOf("লাগছে") to listOf("lagche", "lagse", "lagce"),
        listOf("আছো") to listOf("acho", "aso", "aco", "achho"),
        listOf("আছি") to listOf("achi", "asi", "aci", "achhi"),
        listOf("আছেন") to listOf("achen", "asen", "acen", "achhen"),
        listOf("আছে") to listOf("ache", "ase", "ace", "achhe"),
        listOf("ছিলো", "ছিল") to listOf("chilo", "cilo", "silo", "chhilo", "chil"),
        listOf("ছিলাম") to listOf("chilam", "cilam", "silam", "chhilam"),
        listOf("ছিলে") to listOf("chile", "cile", "sile", "chhile"),
        listOf("ছিলেন") to listOf("chilen", "silen", "cilen"),
        listOf("কিছু") to listOf("kichu", "kisu", "kichhu", "kicu"),
        listOf("হয়েছে") to listOf("hoyeche", "hoyechhe", "hoyce", "hoeche", "hoise", "hyse", "hoice"),
        listOf("হয়নি") to listOf("hoyni", "hoini", "hyni"),
        listOf("করেছে") to listOf("koreche", "korechhe", "korse", "korce", "kreche"),
        listOf("বলেছে") to listOf("boleche", "bolse", "bolce"),
        listOf("দেখেছে") to listOf("dekheche", "dekhse", "dekhce"),
        listOf("গিয়েছে") to listOf("giyeche", "gese", "geche", "gece"),
        listOf("এসেছে") to listOf("eseche", "asheche", "ashse", "asse"),
        listOf("দিয়েছে") to listOf("diyeche", "dise", "dice"),
        listOf("নিয়েছে") to listOf("niyeche", "nise", "nice"),
        listOf("পাঠিয়েছে") to listOf("pathiyeche", "pathaise"),
        listOf("পাঠাবো") to listOf("pathabo"),
        listOf("পাঠাও") to listOf("pathao"),
        listOf("পাঠান") to listOf("pathan"),
        listOf("পাঠাতে") to listOf("pathate"),
        listOf("পৌঁছেছি") to listOf("pouchechi", "pouchhsi", "pouchsi"),
        listOf("পৌঁছাবো") to listOf("pouchabo"),
        listOf("পেয়েছি") to listOf("peyeche", "peyechi", "paisi", "paise"),
        listOf("পাবো") to listOf("pabo"),
        listOf("পাবে") to listOf("pabe"),
        listOf("পাইনি") to listOf("paini"),

        // === শ / স / ষ variants & Banglu examples ===
        listOf("স্বাধীনতা") to listOf("sbadhinota", "sadhinota", "swadhinota", "shadhinota"),
        listOf("স্বাস্থ্য") to listOf("shastho", "sbastho", "swastho", "sastho", "shasthyo"),
        listOf("সংক্ষিপ্ত") to listOf("songkhipto", "sonkhipto", "shongkhipto"),
        listOf("রাষ্ট্র") to listOf("rashtro", "rastro", "rastr"),
        listOf("প্রতিষ্ঠান") to listOf("protishthan", "protisthan", "protistan"),
        listOf("ঔষধ", "ওষুধ") to listOf("oushodh", "oshudh", "ousod", "osud"),
        listOf("সমস্যা") to listOf("somossa", "somosya", "shomossa", "somossha", "smssa"),
        listOf("বিশ্ব") to listOf("bisso", "bishsho", "bishwo", "bissho"),
        listOf("বিশ্ববিদ্যালয়") to listOf("bishwabiddaloy", "bissobiddaloy", "bishobiddaloy"),
        listOf("বিশ্বাস") to listOf("bishwas", "bissas", "bishash", "biswas"),
        listOf("ভালোবাসা") to listOf("bhalobasha", "valobasha", "bhalobasa", "valobasa"),
        listOf("ভালোবাসি") to listOf("bhalobashi", "valobashi", "bhalobasi", "valobasi", "balobasi"),
        listOf("স্বাগতম") to listOf("swagotom", "shagotom", "sagotom", "swagoto"),
        listOf("সত্যি") to listOf("sotti", "shotti", "sottyi", "shottyi", "soty"),
        listOf("শুভ") to listOf("shubho", "subho", "shuvo", "suvo"),
        listOf("শ্রদ্ধা") to listOf("sroddha", "shroddha", "srodha"),
        listOf("সকাল") to listOf("sokal", "shokal"),
        listOf("সুন্দর") to listOf("sundor", "shundor", "sndr"),
        listOf("সময়") to listOf("somoy", "shomoy", "smy", "somoi"),
        listOf("সব") to listOf("sob", "shob", "sb"),
        listOf("সবাই") to listOf("sobai", "shobai"),
        listOf("সবকিছু") to listOf("sobkichu", "shobkichu", "sobkisu"),
        listOf("সাত") to listOf("sat", "shat"),
        listOf("শান্তি") to listOf("shanti", "santi"),
        listOf("শক্তি") to listOf("shokti", "sokti"),
        listOf("দেশ") to listOf("desh", "des"),
        listOf("শেষ") to listOf("shesh", "sesh", "ses"),
        listOf("মানুষ") to listOf("manush", "manus"),
        listOf("ভাষা") to listOf("bhasha", "vasha", "vasa", "bhasa"),
        listOf("বিষয়") to listOf("bishoy", "bisoy", "vishoy"),
        listOf("কষ্ট") to listOf("kosto", "koshto"),
        listOf("বৃষ্টি") to listOf("brishti", "bristi"),
        listOf("চেষ্টা") to listOf("cheshta", "chesta", "cesta"),
        listOf("দৃষ্টি") to listOf("drishti", "dristi"),
        listOf("সৃষ্টি") to listOf("srishti", "sristi"),
        listOf("নষ্ট") to listOf("nosto", "noshto"),
        listOf("স্পষ্ট") to listOf("sposto", "sposhto"),
        listOf("সুস্থ") to listOf("sustho", "shustho"),
        listOf("অসুস্থ") to listOf("oshustho", "osustho"),
        listOf("অবস্থা") to listOf("obostha", "obosta", "obsta"),
        listOf("ব্যবস্থা") to listOf("bebostha", "byabostha", "bebosta"),
        listOf("সাহায্য") to listOf("sahajjo", "shahajjo", "sahajyo"),
        listOf("সন্দেহ") to listOf("sondeho", "shondeho"),
        listOf("সফল") to listOf("sofol", "shofol", "sophol"),
        listOf("সমাধান") to listOf("somadhan", "shomadhan"),
        listOf("সম্পর্ক") to listOf("somporko", "shomporko"),
        listOf("সম্পূর্ণ") to listOf("sompurno", "shompurno"),
        listOf("সন্তান") to listOf("sontan", "shontan"),
        listOf("সম্মান") to listOf("somman", "shomman"),
        listOf("শহর") to listOf("shohor", "sohor"),
        listOf("শীত") to listOf("shit", "sit"),
        listOf("গরম") to listOf("gorom", "grom"),
        listOf("শব্দ") to listOf("shobd", "shobdo", "sobdo"),
        listOf("শিক্ষা") to listOf("shikkha", "sikkha", "shikha"),
        listOf("শিক্ষক") to listOf("shikkhok", "sikkhok"),
        listOf("শিশু") to listOf("shishu", "sisu"),
        listOf("সংখ্যা") to listOf("shongkha", "songkha", "sonkha"),
        listOf("সরকার") to listOf("sorkar", "shorkar"),
        listOf("সার্ভার") to listOf("sarvar", "server"),
        listOf("বর্তমান") to listOf("bortoman", "brtoman"),
        listOf("পরবর্তী") to listOf("poroborti", "porborti"),
        listOf("সিদ্ধান্ত") to listOf("siddhanto", "shiddhanto"),
        listOf("সুযোগ") to listOf("sujog", "shujog"),
        listOf("সুবিধা") to listOf("subidha", "shubidha"),
        listOf("অসুবিধা") to listOf("osubidha", "oshubidha"),
        listOf("সঠিক") to listOf("sothik", "shothik"),
        listOf("সাধারণ") to listOf("sadharon", "shadharon"),
        listOf("স্বাভাবিক") to listOf("swabhabik", "savabik", "shabhabik"),

        // === Complex conjuncts ===
        listOf("ক্ষমা") to listOf("khoma", "kkhoma", "kshoma"),
        listOf("বিজ্ঞান") to listOf("biggan", "bigyan", "bijnan"),
        listOf("জ্ঞান") to listOf("gyan", "jnan", "ggan"),
        listOf("জিজ্ঞাসা") to listOf("jiggasha", "jiggasa", "jigyasha"),
        listOf("লক্ষ্মী") to listOf("lokkhi", "lakkhi"),
        listOf("লক্ষ্য") to listOf("lokkho", "lokkhyo"),
        listOf("পরীক্ষা") to listOf("porikkha", "porikha", "parikkha"),
        listOf("অপেক্ষা") to listOf("opekkha", "opekha"),
        listOf("রক্ষা") to listOf("rokkha", "rokha"),
        listOf("নক্ষত্র") to listOf("nokkhotro", "nokshotro"),
        listOf("কৃষ্ণ") to listOf("krishno", "krisno"),
        listOf("কৃষি") to listOf("krishi", "krrishi", "krisi"),
        listOf("তৃপ্তি") to listOf("tripti", "trripti"),
        listOf("অঙ্ক") to listOf("ongko", "onko"),
        listOf("যুদ্ধ") to listOf("juddho", "judho", "zuddho"),
        listOf("বুদ্ধি") to listOf("buddhi", "budhi"),
        listOf("শুদ্ধ") to listOf("shuddho", "suddho"),
        listOf("অন্ধ") to listOf("ondho", "ondh"),
        listOf("বন্ধু") to listOf("bondhu", "bndhu"),
        listOf("বন্ধ") to listOf("bondho", "bndho"),
        listOf("গল্প") to listOf("golp", "golpo"),
        listOf("অল্প") to listOf("olp", "olpo"),
        listOf("অঞ্চল") to listOf("onchol", "oncol"),
        listOf("পঞ্চাশ") to listOf("ponchash", "ponchas"),
        listOf("প্রত্যেক") to listOf("protyek", "prottek"),
        listOf("ধ্যান") to listOf("dhyan", "dhan"),
        listOf("ধর্ম") to listOf("dhormo", "dhrmo"),
        listOf("কর্ম") to listOf("kormo", "krmo"),
        listOf("সূর্য") to listOf("surjo", "shurjo", "suryo"),
        listOf("অর্থ") to listOf("ortho", "orth"),
        listOf("শর্ত") to listOf("shorto", "sorto"),
        listOf("স্ত্রী") to listOf("stri", "strii"),
        listOf("ছাত্র") to listOf("chatro", "chhatro"),
        listOf("মিত্র") to listOf("mitro"),
        listOf("পাত্র") to listOf("patro"),
        listOf("মাত্র") to listOf("matro"),
        listOf("পত্র") to listOf("potro"),
        listOf("মন্ত্র") to listOf("montro"),
        listOf("যন্ত্র") to listOf("jontro"),
        listOf("চন্দ্র") to listOf("chondro"),
        listOf("রক্ত") to listOf("rokto"),
        listOf("ভক্ত") to listOf("bhokto", "vokto"),
        listOf("ব্যক্ত") to listOf("byekto", "bekto"),
        listOf("ব্যক্তি") to listOf("bekti", "byekti"),
        listOf("ব্যস্ত") to listOf("besto", "byasto", "basto"),
        listOf("ব্যবসা") to listOf("bebsa", "byabsha", "bebsha"),
        listOf("ব্যবহার") to listOf("bebohar", "byabohar"),
        listOf("যুক্ত") to listOf("jukto"),
        listOf("মুক্ত") to listOf("mukto"),
        listOf("প্রশ্ন") to listOf("proshno", "prosno"),
        listOf("উত্তর") to listOf("uttor", "uttara"),
        listOf("বিষ্ণু") to listOf("bishnu", "bisnu"),
        listOf("উষ্ণ") to listOf("ushno", "usno"),
        listOf("প্রমাণ") to listOf("proman", "praman"),
        listOf("প্রাণ") to listOf("pran"),
        listOf("স্বপ্ন") to listOf("shopno", "sopno", "swopno"),
        listOf("রাত্রি") to listOf("ratri", "raatri"),
        listOf("ভদ্র") to listOf("bhodro", "vodro"),
        listOf("চক্র") to listOf("chokro", "cokro"),
        listOf("ক্রম") to listOf("krom"),
        listOf("গ্রাম") to listOf("gram"),
        listOf("ট্রেন") to listOf("tren", "train"),
        listOf("ট্রাক") to listOf("trak", "truck"),
        listOf("ড্রাইভার") to listOf("draivar", "driver"),
        listOf("ক্লাস") to listOf("klas", "class"),
        listOf("প্ল্যান") to listOf("plan"),
        listOf("ব্লগ") to listOf("blog"),
        listOf("ফ্ল্যাট") to listOf("flat"),
        listOf("গুরুত্বপূর্ণ") to listOf("guruttopurno", "gurutopurno"),
        listOf("অভিনন্দন") to listOf("obhinondon", "ovinondon"),
        listOf("পরিবার") to listOf("poribar"),
        listOf("পরিচয়") to listOf("porichoy", "poricoi"),
        listOf("পছন্দ") to listOf("pochondo", "posondo", "pocondo"),
        listOf("অদ্ভুত") to listOf("odbhut", "odvut"),
        listOf("উন্নতি") to listOf("unnoti"),
        listOf("নিয়ম") to listOf("niyom", "niom"),

        // === Chandrabindu, Khanda-Ta, Visarga ===
        listOf("চাঁদ") to listOf("chad", "chand", "chaad"),
        listOf("হাঁস") to listOf("has", "hans", "haas"),
        listOf("কাঁচা") to listOf("kacha", "kancha"),
        listOf("দাঁত") to listOf("dant", "dat", "daat"),
        listOf("পাঁচ") to listOf("panch", "pach", "paach"),
        listOf("কাঁথা") to listOf("kantha", "katha"),
        listOf("ফাঁদ") to listOf("phand", "fand", "fad"),
        listOf("সাঁতার") to listOf("santar", "shatar", "satar"),
        listOf("হাঁটা") to listOf("hata", "hanta", "haata"),
        listOf("দাঁড়ি") to listOf("dnari", "dari"),
        listOf("বাঁকা") to listOf("banka", "baka"),
        listOf("খাঁচা") to listOf("khancha", "khacha"),
        listOf("রাঁধা") to listOf("randha", "radha"),
        listOf("ফাঁক") to listOf("fank", "phank", "fak"),
        listOf("গাঁ") to listOf("gaa", "gan"),
        listOf("পেঁচা") to listOf("pencha", "pecha"),
        listOf("কাঁপা") to listOf("kampa", "kapa"),
        listOf("কাঁদা") to listOf("kanda", "kada"),
        listOf("বাঁশ") to listOf("bansh", "bans", "bash"),
        listOf("হাঁচি") to listOf("hanchi", "hachi"),
        listOf("খোঁজ") to listOf("khoj", "khonj"),
        listOf("বিদ্যুৎ") to listOf("biddut", "bidyut", "bidut"),
        listOf("উৎসব") to listOf("utsob", "utsab", "utshob"),
        listOf("উৎসাহ") to listOf("utshaho", "utsaho"),
        listOf("হঠাৎ") to listOf("hothat", "hotat"),
        listOf("ভবিষ্যৎ") to listOf("bhobishyot", "vobissot", "vobishot", "bhobissot"),
        listOf("সৎ") to listOf("sot", "shot"),
        listOf("দুঃখ") to listOf("dukkho", "dukkha", "dukho", "dukhkho"),
        listOf("দুঃখিত") to listOf("dukkhito", "dukhito"),
        listOf("নিঃশ্বাস") to listOf("nishshas", "nisshas"),

        // === Long vowels, Bangladesh districts & daily nouns ===
        listOf("নদী") to listOf("nodi", "nodii", "nodee"),
        listOf("ঈদ") to listOf("eid", "id", "iid"),
        listOf("ঊর্ধ্ব") to listOf("urdho", "uurdhwo"),
        listOf("দূর") to listOf("dur", "duur"),
        listOf("দূরে") to listOf("dure", "duure"),
        listOf("নৌকা") to listOf("nouka", "nowka"),
        listOf("ঠান্ডা") to listOf("thanda", "thnda"),
        listOf("দরজা") to listOf("dorja", "drja"),
        listOf("ডিম") to listOf("dim", "deem"),
        listOf("ডাক্তার") to listOf("daktar", "doctor"),
        listOf("ঢাকা") to listOf("dhaka"),
        listOf("চট্টগ্রাম") to listOf("chattogram", "chittagong", "ctg"),
        listOf("সিলেট") to listOf("sylhet", "silet"),
        listOf("রাজশাহী") to listOf("rajshahi"),
        listOf("খুলনা") to listOf("khulna"),
        listOf("বরিশাল") to listOf("barishal", "barisal"),
        listOf("রংপুর") to listOf("rangpur", "rongpur"),
        listOf("ময়মনসিংহ") to listOf("mymensingh"),
        listOf("কুমিল্লা") to listOf("comilla", "kumilla"),
        listOf("গাজীপুর") to listOf("gazipur", "gajipur"),
        listOf("নারায়ণগঞ্জ") to listOf("narayanganj"),
        listOf("বগুড়া") to listOf("bogura", "bogra"),
        listOf("রাস্তা") to listOf("rasta", "raasta"),
        listOf("বাড়ি") to listOf("bari", "barii", "baari"),
        listOf("গাড়ি") to listOf("gari", "garii", "gaari"),
        listOf("জল") to listOf("jol", "jal"),
        listOf("পানি") to listOf("pani"),
        listOf("চা") to listOf("cha", "caa"),
        listOf("কফি") to listOf("kofi", "coffee"),
        listOf("দুধ") to listOf("dudh"),
        listOf("ডাল") to listOf("dal"),
        listOf("রুটি") to listOf("ruti"),
        listOf("বিরিয়ানি") to listOf("biriyani", "biryani"),
        listOf("মিষ্টি") to listOf("mishti", "misti"),
        listOf("নাস্তা") to listOf("nasta"),

        // === Everyday verbs & chat words ===
        listOf("ভালো") to listOf("vlo", "valo", "bhalo", "bhl"),
        listOf("খারাপ") to listOf("kharap", "khrap"),
        listOf("এখন") to listOf("ekhn", "akhon", "ekhon", "akhn"),
        listOf("তখন") to listOf("tokhon", "tkhn", "takhon"),
        listOf("আজকে") to listOf("ajke", "aajke", "azke", "ajk"),
        listOf("আজ") to listOf("aj", "aaj", "az"),
        listOf("কালকে") to listOf("kalke", "kalk", "kaalke"),
        listOf("পরশু") to listOf("porshu", "porsu"),
        listOf("গতকাল") to listOf("gotokal"),
        listOf("আগামীকাল") to listOf("agamikal"),
        listOf("রাত") to listOf("rat", "raat"),
        listOf("দুপুর") to listOf("dupur"),
        listOf("বিকেল") to listOf("bikel", "bikal"),
        listOf("সন্ধ্যা") to listOf("sondha", "shondha", "sondhya"),
        listOf("কাজ") to listOf("kaj", "kaaj", "kaz"),
        listOf("কথা") to listOf("kotha", "ktha"),
        listOf("করি") to listOf("kori", "kri"),
        listOf("করো") to listOf("koro", "kro"),
        listOf("করুন") to listOf("korun", "krun"),
        listOf("করবো") to listOf("korbo", "krbo"),
        listOf("করেছি") to listOf("korechi", "korsi", "koresi"),
        listOf("করতে") to listOf("korte", "krte"),
        listOf("করা") to listOf("kora"),
        listOf("করে") to listOf("kore", "kre"),
        listOf("হবে") to listOf("hobe", "hbe", "hoba"),
        listOf("হয়") to listOf("hoy", "hoi", "hy"),
        listOf("হলো") to listOf("holo", "hlo"),
        listOf("হতে") to listOf("hote", "hte"),
        listOf("হয়ে") to listOf("hoye", "hoe", "hye"),
        listOf("হচ্ছি") to listOf("hocchi", "hossi"),
        listOf("যাবো") to listOf("jabo", "zabo"),
        listOf("যাব") to listOf("jaabo"),
        listOf("যায়") to listOf("jay", "jai", "zay"),
        listOf("যাও") to listOf("jao", "zao"),
        listOf("যান") to listOf("jan", "zan"),
        listOf("যেতে") to listOf("jete", "zete"),
        listOf("যাবে") to listOf("jabe", "zabe"),
        listOf("বলো") to listOf("bolo", "blo"),
        listOf("বলুন") to listOf("bolun", "blun"),
        listOf("বলি") to listOf("boli"),
        listOf("বলবো") to listOf("bolbo", "blbo"),
        listOf("বলে") to listOf("bole"),
        listOf("বলার") to listOf("bolar"),
        listOf("বলতে") to listOf("bolte"),
        listOf("দেখি") to listOf("dekhi", "dkhi"),
        listOf("দেখো") to listOf("dekho", "dkho"),
        listOf("দেখুন") to listOf("dekhun"),
        listOf("দেখবো") to listOf("dekhbo"),
        listOf("দেখতে") to listOf("dekhte"),
        listOf("দেখা") to listOf("dekha"),
        listOf("দেখে") to listOf("dekhe"),
        listOf("শোনো") to listOf("shono", "sono"),
        listOf("শুনি") to listOf("shuni", "suni"),
        listOf("শুনুন") to listOf("shunun", "sunun"),
        listOf("শুনতে") to listOf("shunte", "sunte"),
        listOf("শুনবো") to listOf("shunbo", "sunbo"),
        listOf("জানি") to listOf("jani", "zani"),
        listOf("জানো") to listOf("jano", "zano"),
        listOf("জানিনা") to listOf("janina", "znina"),
        listOf("জানতে") to listOf("jante", "zante"),
        listOf("জানাও") to listOf("janao"),
        listOf("জানাবো") to listOf("janabo"),
        listOf("বুঝি") to listOf("bujhi", "buji"),
        listOf("বুঝেছি") to listOf("bujhechi", "bujhsi", "bujsi", "bujeci"),
        listOf("বুঝতে") to listOf("bujhte", "bujte"),
        listOf("বুঝতে পারছি") to listOf("bujteparchi", "bujhteparchi", "bujteparsi"),
        listOf("বুঝতে পারছিনা") to listOf("bujteparcina", "bujhteparcina", "bujteparsina", "bujhteparchena", "bujteparchina"),
        listOf("পারি") to listOf("pari"),
        listOf("পারো") to listOf("paro"),
        listOf("পারবো") to listOf("parbo", "prbo"),
        listOf("পারবোনা") to listOf("parbona", "prbona"),
        listOf("পারিনা") to listOf("parina", "prina"),
        listOf("পারতে") to listOf("parte"),
        listOf("পেরেছি") to listOf("perechi", "persi", "pereci"),
        listOf("পারলাম") to listOf("parlam"),
        listOf("চাও") to listOf("chao", "cao"),
        listOf("চান") to listOf("chan", "can"),
        listOf("চাইছি") to listOf("chaichi", "chaisi"),
        listOf("খাই") to listOf("khai"),
        listOf("খাও") to listOf("khao"),
        listOf("খেয়েছি") to listOf("kheyechi", "khaisi", "kheyesi"),
        listOf("খেতে") to listOf("khete"),
        listOf("খাবার") to listOf("khabar", "khbr"),
        listOf("ভাত") to listOf("bhat", "vat"),
        listOf("মাছ") to listOf("mach", "machh", "mas"),
        listOf("মাংস") to listOf("mangsho", "mangso"),
        listOf("ঘুম") to listOf("ghum"),
        listOf("ঘুমাবো") to listOf("ghumabo"),
        listOf("ঘুমাতে") to listOf("ghumate"),
        listOf("ঘুমাও") to listOf("ghumao"),
        listOf("আসো") to listOf("asho", "aso"),
        listOf("আসুন") to listOf("ashun", "asun"),
        listOf("আসবো") to listOf("ashbo", "asbo"),
        listOf("আসতে") to listOf("ashte", "aste"),
        listOf("আসবে") to listOf("ashbe", "asbe"),
        listOf("দাও") to listOf("dao"),
        listOf("দিন") to listOf("din"),
        listOf("দিবো", "দেবো") to listOf("dibo", "debo"),
        listOf("দিতে") to listOf("dite"),
        listOf("নাও") to listOf("nao"),
        listOf("নিন") to listOf("nin"),
        listOf("নিবো", "নেবো") to listOf("nibo", "nebo"),
        listOf("নিতে") to listOf("nite"),
        listOf("লিখি") to listOf("likhi"),
        listOf("লিখো") to listOf("likho"),
        listOf("লিখতে") to listOf("likhte"),
        listOf("লিখেছি") to listOf("likhechi", "likhsi"),
        listOf("পড়ি") to listOf("pori"),
        listOf("পড়ো") to listOf("poro"),
        listOf("পড়তে") to listOf("porte"),
        listOf("পড়াশোনা") to listOf("porashona", "porasona"),
        listOf("খেলি") to listOf("kheli"),
        listOf("খেলো") to listOf("khelo"),
        listOf("খেলতে") to listOf("khelte"),
        listOf("থাকি") to listOf("thaki"),
        listOf("থাকো") to listOf("thako"),
        listOf("থাকবেন") to listOf("thakben"),
        listOf("থাকবে") to listOf("thakbe"),
        listOf("থাকতে") to listOf("thakte"),
        listOf("চলো") to listOf("cholo", "colo", "chlo"),
        listOf("চলে") to listOf("chole", "cole"),
        listOf("চলবে") to listOf("cholbe", "colbe"),
        listOf("লাগে") to listOf("lage"),
        listOf("লাগবে") to listOf("lagbe"),
        listOf("দরকার") to listOf("dorkar", "drkr"),
        listOf("প্রয়োজন") to listOf("proyojon", "projon"),
        listOf("অপেক্ষা") to listOf("opekkha", "opekha"),
        listOf("দাঁড়াও") to listOf("darao", "dnarao"),
        listOf("বসো") to listOf("boso", "bosho"),
        listOf("ওঠো") to listOf("otho", "utho"),
        listOf("ঘুরে") to listOf("ghure"),
        listOf("কিনবো") to listOf("kinbo"),
        listOf("কিনেছি") to listOf("kinechi", "kinsi"),
        listOf("বেচবো") to listOf("bechbo"),
        listOf("শিখছি") to listOf("shikhchi", "sikhsi"),
        listOf("শিখতে") to listOf("shikhte", "sikhte"),
        listOf("বানাবো") to listOf("banabo"),
        listOf("বানাচ্ছি") to listOf("banacchi", "banassi"),
        listOf("রাখো") to listOf("rakho"),
        listOf("রাখবো") to listOf("rakhbo"),
        listOf("খোলো") to listOf("kholo"),
        listOf("ভুলে") to listOf("bhule", "vule"),
        listOf("মিলবে") to listOf("milbe"),
        listOf("অনেক") to listOf("onek", "onk"),
        listOf("খুব") to listOf("khub", "khb"),
        listOf("একটু") to listOf("ektu", "aktu"),
        listOf("বেশি") to listOf("beshi", "besi"),
        listOf("কম") to listOf("kom"),
        listOf("বড়") to listOf("boro", "bro"),
        listOf("ছোট") to listOf("choto", "coto", "chhoto"),
        listOf("নতুন") to listOf("notun", "ntun"),
        listOf("পুরাতন", "পুরনো") to listOf("puraton", "purono", "purano"),
        listOf("সহজ") to listOf("sohoj", "shohoj"),
        listOf("কঠিন") to listOf("kothin", "kotin"),
        listOf("দ্রুত") to listOf("druto"),
        listOf("তাড়াতাড়ি") to listOf("taratari", "tartari"),
        listOf("ধীরে") to listOf("dhire"),
        listOf("ঠিক") to listOf("thik", "thk"),
        listOf("ভুল") to listOf("bhul", "vul"),
        listOf("আসল") to listOf("asol", "ashol"),
        listOf("নকল") to listOf("nokol"),
        listOf("মন") to listOf("mon"),
        listOf("মনে") to listOf("mone"),
        listOf("মজা") to listOf("moja", "mza"),
        listOf("খুশি") to listOf("khushi", "khusi"),
        listOf("রাগ") to listOf("rag"),
        listOf("ভয়") to listOf("bhoy", "voy"),
        listOf("আশা") to listOf("asha", "asa"),
        listOf("স্মৃতি") to listOf("sriti", "smriti"),
        listOf("জীবন") to listOf("jibon", "zibon"),
        listOf("মৃত্যু") to listOf("mrittu", "mrityu"),
        listOf("পৃথিবী") to listOf("prithibi"),
        listOf("আকাশ") to listOf("akash", "akas"),
        listOf("মাটি") to listOf("mati"),
        listOf("আগুন") to listOf("agun"),
        listOf("বাতাস") to listOf("batas", "batash"),
        listOf("ফুল") to listOf("ful", "phul"),
        listOf("ফল") to listOf("fol", "phol"),
        listOf("গাছ") to listOf("gach", "gachh", "gas"),
        listOf("পাখি") to listOf("pakhi"),
        listOf("বই") to listOf("boi"),
        listOf("খাতা") to listOf("khata"),
        listOf("কলম") to listOf("kolom"),
        listOf("নাম") to listOf("nam", "naam"),
        listOf("কবিতা") to listOf("kobita"),
        listOf("গান") to listOf("gan", "gaan"),
        listOf("ছবি") to listOf("chobi", "cobi", "chhobi"),
        listOf("খবর") to listOf("khobor", "khbr"),
        listOf("চিঠি") to listOf("chithi", "cithi"),
        listOf("রং", "রঙ") to listOf("rong"),
        listOf("আলো") to listOf("alo", "aalo"),
        listOf("অন্ধকার") to listOf("ondhokar"),
        listOf("বাসা") to listOf("basa", "basha"),
        listOf("ঘর") to listOf("ghor", "ghr"),
        listOf("স্কুল") to listOf("skul", "school"),
        listOf("কলেজ") to listOf("kolej", "college"),
        listOf("দোকান") to listOf("dokan"),
        listOf("বাজার") to listOf("bajar", "bazar"),
        listOf("হাসপাতাল") to listOf("haspatal", "hospital"),
        listOf("মসজিদ") to listOf("mosjid"),
        listOf("মন্দির") to listOf("mondir"),
        listOf("মাঠ") to listOf("math"),
        listOf("খেলা") to listOf("khela"),
        listOf("ক্রিকেট") to listOf("cricket", "kriket"),
        listOf("ফুটবল") to listOf("football", "futbol"),

        // === Family, greetings & religious ===
        listOf("ভাই") to listOf("bhai", "vai", "bhi", "vi"),
        listOf("ভাইয়া") to listOf("bhaiya", "vaiya", "vaia"),
        listOf("আপু") to listOf("apu"),
        listOf("বোন") to listOf("bon"),
        listOf("মা") to listOf("ma", "maa"),
        listOf("আম্মু") to listOf("ammu", "amu"),
        listOf("বাবা") to listOf("baba"),
        listOf("আব্বু") to listOf("abbu", "abu"),
        listOf("দাদা") to listOf("dada"),
        listOf("দাদি") to listOf("dadi"),
        listOf("নানা") to listOf("nana"),
        listOf("নানি") to listOf("nani"),
        listOf("চাচা") to listOf("chacha", "caca"),
        listOf("মামা") to listOf("mama"),
        listOf("খালা") to listOf("khala"),
        listOf("ফুফু") to listOf("fufu", "phuphu"),
        listOf("ছেলে") to listOf("chele", "cele", "chhele"),
        listOf("মেয়ে") to listOf("meye"),
        listOf("স্বামী") to listOf("swami", "sami"),
        listOf("বউ") to listOf("bou", "bow"),
        listOf("দোস্ত") to listOf("dost", "dosto"),
        listOf("ধন্যবাদ") to listOf("dhonnobad", "dhnyobad", "dhonyobad", "dnnbad"),
        listOf("দুঃখিত") to listOf("sorry", "dukhito"),
        listOf("নমস্কার") to listOf("nomoshkar", "nomoskar"),
        listOf("সালাম") to listOf("salam", "salaam"),
        listOf("আসসালামু") to listOf("assalamu", "assalamualaikum", "aslm"),
        listOf("আলাইকুম") to listOf("alaikum", "alaykum"),
        listOf("ওয়ালাইকুম") to listOf("walaikum", "oalaikum"),
        listOf("আসসালাম") to listOf("assalam"),
        listOf("আল্লাহ") to listOf("allah", "alh"),
        listOf("ইনশাআল্লাহ") to listOf("inshallah", "insaallah", "inshaallah", "insallah"),
        listOf("মাশাআল্লাহ") to listOf("mashallah", "mashaallah", "masallah"),
        listOf("আলহামদুলিল্লাহ") to listOf("alhamdulillah", "alhamdullilah"),
        listOf("সুবহানাল্লাহ") to listOf("subhanallah"),
        listOf("জাযাকাল্লাহ") to listOf("jazakallah"),
        listOf("আমিন") to listOf("amin", "ameen"),
        listOf("দোয়া") to listOf("doa", "dua"),
        listOf("নামাজ") to listOf("namaj", "namaz"),
        listOf("রোজা") to listOf("roja", "roza"),
        listOf("মোবারক") to listOf("mobarok", "mubarak"),
        listOf("বাংলা") to listOf("bangla", "bngla"),
        listOf("বাংলাদেশ") to listOf("bangladesh", "bd"),
        listOf("ইংরেজি") to listOf("ingreji", "english"),
        listOf("জাকির") to listOf("jakir", "zakir"),

        // === Days & Numbers ===
        listOf("শনিবার") to listOf("shonibar", "sonibar"),
        listOf("রবিবার") to listOf("robibar"),
        listOf("সোমবার") to listOf("sombar", "shombar"),
        listOf("মঙ্গলবার") to listOf("mongolbar"),
        listOf("বুধবার") to listOf("budhbar", "budbar"),
        listOf("বৃহস্পতিবার") to listOf("brihospotibar"),
        listOf("শুক্রবার") to listOf("shukrobar", "sukrobar"),
        listOf("এক") to listOf("ek", "ak"),
        listOf("দুই") to listOf("dui"),
        listOf("চার") to listOf("char", "car"),
        listOf("ছয়") to listOf("choy", "coy"),
        listOf("আট") to listOf("at", "aat"),
        listOf("নয়") to listOf("noy", "noi"),
        listOf("দশ") to listOf("dosh", "dos"),
        listOf("বিশ") to listOf("bish"),
        listOf("তিরিশ") to listOf("tirish"),
        listOf("শত") to listOf("shoto"),
        listOf("হাজার") to listOf("hajar", "hazar"),
        listOf("লক্ষ") to listOf("lokkho", "lakh"),
        listOf("কোটি") to listOf("koti"),

        // === Common English loanwords (raw English spelling also kept in suggestions) ===
        listOf("মিটিং") to listOf("meeting", "miting"),
        listOf("অ্যাসাইনমেন্ট") to listOf("assignment", "asainment"),
        listOf("সাবমিট") to listOf("submit", "sabmit"),
        listOf("অফিস") to listOf("office", "ofis"),
        listOf("ফোন") to listOf("phone", "fon"),
        listOf("মেসেজ") to listOf("message", "msg", "mesej"),
        listOf("কল") to listOf("call", "kol"),
        listOf("ভিডিও") to listOf("video", "vidio"),
        listOf("ফটো") to listOf("photo", "foto"),
        listOf("অনলাইন") to listOf("online", "onlain"),
        listOf("অফলাইন") to listOf("offline", "oflain"),
        listOf("আপডেট") to listOf("update", "apdet"),
        listOf("ডাউনলোড") to listOf("download", "daunlod"),
        listOf("আপলোড") to listOf("upload", "aplod"),
        listOf("ইন্টারনেট") to listOf("internet", "intarnet"),
        listOf("মোবাইল") to listOf("mobile", "mobail"),
        listOf("ল্যাপটপ") to listOf("laptop"),
        listOf("কম্পিউটার") to listOf("computer", "kompiutar"),
        listOf("কিবোর্ড") to listOf("keyboard", "kibord"),
        listOf("অ্যাপ") to listOf("app", "ap"),
        listOf("গ্রুপ") to listOf("group", "grup"),
        listOf("চ্যাট") to listOf("chat"),
        listOf("লিংক") to listOf("link"),
        listOf("পাসওয়ার্ড") to listOf("password"),
        listOf("অ্যাকাউন্ট") to listOf("account"),
        listOf("প্রোফাইল") to listOf("profile"),
        listOf("টাইম") to listOf("time"),
        listOf("ফ্রি") to listOf("free"),
        listOf("বিজি") to listOf("busy", "biji"),
        listOf("রেডি") to listOf("ready", "redi"),
        listOf("চেক") to listOf("check", "chek"),
        listOf("সেন্ড") to listOf("send"),
        listOf("ফাইল") to listOf("file", "fail"),
        listOf("টেস্ট") to listOf("test"),
        listOf("এক্সাম") to listOf("exam"),
        listOf("রিজাল্ট") to listOf("result"),
        listOf("প্রজেক্ট") to listOf("project"),
        listOf("প্রবলেম") to listOf("problem"),
        listOf("হেল্প") to listOf("help"),
        listOf("থ্যাঙ্কস") to listOf("thanks"),
        listOf("প্লিজ") to listOf("please", "plz"),
        listOf("ওয়েলকাম") to listOf("welcome"),
        listOf("হ্যালো") to listOf("hello", "hi", "helo"),
        listOf("বাই") to listOf("bye"),
        listOf("গুড") to listOf("good"),
        listOf("নাইস") to listOf("nice"),
        listOf("বেস্ট") to listOf("best"),
        listOf("নেট") to listOf("net"),
        listOf("চার্জ") to listOf("charge", "charj"),
        listOf("ডাটা") to listOf("data"),
        listOf("লোকেশন") to listOf("location"),
        listOf("ব্যাংক") to listOf("bank"),
        listOf("বিকাশ") to listOf("bkash", "bikash"),
        listOf("নগদ") to listOf("nagad", "nogod"),
        listOf("রকেট") to listOf("rocket"),
        listOf("বাস") to listOf("bus"),
        listOf("অটো") to listOf("auto"),
        listOf("রিকশা") to listOf("rickshaw", "riksha"),
        listOf("টিকিট") to listOf("ticket", "tikit"),
        listOf("হোটেল") to listOf("hotel"),
        listOf("ডক্টর") to listOf("dr"),
        listOf("ইউটিউব") to listOf("youtube"),
        listOf("ফেসবুক") to listOf("facebook", "fb"),
        listOf("হোয়াটসঅ্যাপ") to listOf("whatsapp"),
        listOf("গুগল") to listOf("google"),

        // === Common joined chat phrases ===
        listOf("কেমন আছো") to listOf("kemonacho", "kmnacho", "kemonaso"),
        listOf("কেমন আছেন") to listOf("kemonachen", "kmnachen"),
        listOf("ভালো আছি") to listOf("valoachi", "bhaloachi", "vloachi", "valoasi"),
        listOf("ভালো থেকো") to listOf("valotheko", "bhalotheko"),
        listOf("কি করো") to listOf("kikoro", "kkoro"),
        listOf("কি করছো") to listOf("kikorcho", "kikorso"),
        listOf("কি খবর") to listOf("kikhobor", "kikhbr"),
        listOf("ভালো লাগছে") to listOf("valolagche", "valolagse", "bhalolagche"),
        listOf("ভালো লাগেনি") to listOf("valolageni", "bhalolageni"),
        listOf("মনে হয়") to listOf("monehoy", "monehoi"),
        listOf("মনে আছে") to listOf("moneache", "monease"),
        listOf("দেখা হবে") to listOf("dekhahobe", "dekhahbe"),
        listOf("কথা হবে") to listOf("kothahobe", "kothahbe"),
        listOf("ঠিক আছে") to listOf("thikache", "thikase", "thkase")
    )

    private val exactMap = HashMap<String, MutableList<String>>(2048)
    private val skeletonMap = HashMap<String, MutableList<String>>(2048)
    private val keysByLength = HashMap<Int, MutableList<String>>()
    private val prefixTrie = RankedPrefixTrie(maxPerNode = 10)
    private val keyRank = HashMap<String, Int>(2048)

    // Trie-based phonetic rules for O(L) longest-match parsing
    private data class RuleToken(
        val primary: String,
        val alt: String = primary,
        val isConsonant: Boolean = true,
        val isKarOrVowel: Boolean = false,
        val joinWithHasanta: Boolean = false
    )

    private val ruleTrie = PhoneticRuleTrie<RuleToken>().apply {
        // Special marks
        insert("^", RuleToken("ঁ", isConsonant = false, isKarOrVowel = true))
        insert(":", RuleToken("ঃ", isConsonant = false, isKarOrVowel = true))
        insert("`", RuleToken("্", isConsonant = false, isKarOrVowel = true))

        // 4-char conjuncts
        insert("ngkh", RuleToken("ঙ্খ", joinWithHasanta = false))
        insert("nggh", RuleToken("ঙ্ঘ", joinWithHasanta = false))
        insert("chch", RuleToken("চ্ছ", joinWithHasanta = false))

        // 3-char clusters & loanword endings
        insert("rri", RuleToken("ৃ", isConsonant = false, isKarOrVowel = true))
        insert("kkh", RuleToken("ক্ষ"))
        insert("ksh", RuleToken("ক্ষ"))
        insert("ngk", RuleToken("ঙ্ক"))
        insert("ngg", RuleToken("ঙ্গ"))
        insert("ngo", RuleToken("ঙ্গ", isConsonant = false))
        insert("ngm", RuleToken("ঙ্ম"))
        insert("str", RuleToken("স্ত্র"))
        insert("ddh", RuleToken("দ্ধ"))
        insert("dbh", RuleToken("দ্ভ"))
        insert("dgh", RuleToken("দ্ঘ"))
        insert("mbh", RuleToken("ম্ভ"))
        insert("nth", RuleToken("ন্থ"))
        insert("tth", RuleToken("ত্থ"))
        insert("ntr", RuleToken("ন্ত্র"))
        insert("ndr", RuleToken("ন্দ্র"))
        insert("ndh", RuleToken("ন্ধ"))
        insert("khy", RuleToken("খ্য"))
        insert("dhy", RuleToken("ধ্য"))
        insert("dhr", RuleToken("ধ্র"))
        insert("bhr", RuleToken("ভ্র"))
        insert("ghr", RuleToken("ঘ্র"))
        insert("ttr", RuleToken("ট্র"))
        insert("sht", RuleToken("ষ্ট", "স্ত"))
        insert("shn", RuleToken("ষ্ণ"))
        insert("shr", RuleToken("শ্র", "স্র"))
        insert("chh", RuleToken("ছ", joinWithHasanta = true))

        // 2-char consonants & conjuncts
        insert("kh", RuleToken("খ", joinWithHasanta = true))
        insert("gh", RuleToken("ঘ", joinWithHasanta = true))
        insert("ch", RuleToken("চ", joinWithHasanta = true))
        insert("jh", RuleToken("ঝ", joinWithHasanta = true))
        insert("th", RuleToken("থ", "ঠ", joinWithHasanta = true))
        insert("dh", RuleToken("ধ", "ঢ", joinWithHasanta = true))
        insert("ph", RuleToken("ফ", joinWithHasanta = true))
        insert("bh", RuleToken("ভ", joinWithHasanta = true))
        insert("sh", RuleToken("শ", "ষ", joinWithHasanta = true))
        insert("rh", RuleToken("ঢ়"))
        insert("rr", RuleToken("র্"))
        insert("ng", RuleToken("ং", "ঙ", isConsonant = false))
        insert("gy", RuleToken("জ্ঞ"))
        insert("jn", RuleToken("জ্ঞ"))
        insert("nc", RuleToken("ঞ্চ"))
        insert("nj", RuleToken("ঞ্জ"))
        insert("kt", RuleToken("ক্ত"))
        insert("nt", RuleToken("ন্ত"))
        insert("nd", RuleToken("ন্দ"))
        insert("pt", RuleToken("প্ত"))
        insert("mb", RuleToken("ম্ব"))
        insert("mp", RuleToken("ম্প"))
        insert("st", RuleToken("স্ত", "ষ্ট"))
        insert("kl", RuleToken("ক্ল"))
        insert("gl", RuleToken("গ্ল"))
        insert("pl", RuleToken("প্ল"))
        insert("bl", RuleToken("ব্ল"))
        insert("fl", RuleToken("ফ্ল"))
        insert("kr", RuleToken("ক্র"))
        insert("gr", RuleToken("গ্র"))
        insert("pr", RuleToken("প্র"))
        insert("br", RuleToken("ব্র"))
        insert("tr", RuleToken("ত্র"))
        insert("dr", RuleToken("দ্র"))
        insert("fr", RuleToken("ফ্র"))
        insert("sr", RuleToken("শ্র", "স্র"))
        insert("sw", RuleToken("স্ব"))
        insert("sb", RuleToken("স্ব"))
        insert("dw", RuleToken("দ্ব"))
        insert("tw", RuleToken("ত্ব"))
        insert("sm", RuleToken("স্ম"))
        insert("tm", RuleToken("ত্ম"))
        insert("kk", RuleToken("ক্ক"))
        insert("cc", RuleToken("চ্চ"))
        insert("jj", RuleToken("জ্জ"))
        insert("tt", RuleToken("ত্ত"))
        insert("dd", RuleToken("দ্দ"))
        insert("nn", RuleToken("ন্ন"))
        insert("mm", RuleToken("ম্ম"))
        insert("ll", RuleToken("ল্ল"))
        insert("pp", RuleToken("প্প"))
        insert("bb", RuleToken("ব্ব"))
        insert("ss", RuleToken("চ্ছ", "স্স"))

        // 1-char consonants
        insert("k", RuleToken("ক"))
        insert("q", RuleToken("ক"))
        insert("g", RuleToken("গ"))
        insert("c", RuleToken("ছ", "চ"))
        insert("j", RuleToken("জ", "য"))
        insert("z", RuleToken("য"))
        insert("t", RuleToken("ত", "ট"))
        insert("d", RuleToken("দ", "ড"))
        insert("n", RuleToken("ন", "ণ"))
        insert("p", RuleToken("প"))
        insert("f", RuleToken("ফ"))
        insert("b", RuleToken("ব"))
        insert("v", RuleToken("ভ"))
        insert("m", RuleToken("ম"))
        insert("y", RuleToken("য", "য়"))
        insert("r", RuleToken("র", "ড়"))
        insert("l", RuleToken("ল"))
        insert("s", RuleToken("স", "শ"))
        insert("h", RuleToken("হ"))
        insert("w", RuleToken("ও", "্ব"))
        insert("x", RuleToken("ক্স"))
    }

    init {
        CURATED_ENTRIES.forEachIndexed { entryIndex, (banglaList, aliases) ->
            aliases.forEachIndexed { aliasIdx, rawAlias ->
                val alias = rawAlias.lowercase()
                val bucket = exactMap.getOrPut(alias) { mutableListOf() }
                for (bn in banglaList) {
                    if (!bucket.contains(bn)) bucket.add(bn)
                }
                val rank = entryIndex * 10 + aliasIdx
                val existingRank = keyRank[alias]
                if (existingRank == null || rank < existingRank) {
                    keyRank[alias] = rank
                }
                if (existingRank == null) {
                    keysByLength.getOrPut(alias.length) { mutableListOf() }.add(alias)
                    prefixTrie.insert(alias, rank)
                }

                val skel = phoneticSkeleton(alias)
                if (skel.length >= 2) {
                    val sBucket = skeletonMap.getOrPut(skel) { mutableListOf() }
                    for (bn in banglaList) {
                        if (!sBucket.contains(bn)) sBucket.add(bn)
                    }
                }
            }
        }
    }

    /** Returns user Fast Messages + built-in Bengali quick snippets (triggered by `,,`). */
    fun getFastMessages(context: Context): List<String> {
        ensureLoaded(context)
        val out = LinkedHashSet<String>()
        customShortcuts.values.forEach { out.add(it) }
        DEFAULT_FAST_MESSAGES.forEach { out.add(it) }
        return out.toList()
    }

    /**
     * Main suggestion entry point for GlassKeyboardView in Banglish mode.
     */
    fun getSuggestions(
        context: Context,
        prefix: String,
        limit: Int = 18,
        previousWord: String = ""
    ): List<String> {
        ensureLoaded(context)
        val raw = prefix.trim()
        if (raw.isEmpty()) {
            val prev = previousWord.trim()
            val results = LinkedHashSet<String>()
            NEXT_WORD_MAP[prev]?.forEach { results.add(it) }
            learnedWordFreq.entries
                .sortedByDescending { it.value }
                .take(8)
                .forEach { results.add(it.key) }
            DEFAULT_STARTERS.forEach { results.add(it) }
            return results.take(limit)
        }

        // Fast Message trigger
        if (raw == ",,") {
            return getFastMessages(context).take(limit)
        }

        // If already Bengali script, offer learned completions
        if (raw.any { it in '\u0980'..'\u09FF' }) {
            val results = LinkedHashSet<String>()
            results.add(raw)
            learnedWordFreq.keys.filter { it.startsWith(raw) && it != raw }.forEach { results.add(it) }
            return results.take(limit)
        }

        val lower = raw.lowercase()
        val ordered = LinkedHashSet<String>()

        // 1. Custom shortcut match
        customShortcuts[lower]?.let { ordered.add(it) }

        // 2. Personally learned Roman -> Bangla mapping always wins #1
        learnedMappings[lower]?.let { ordered.add(it) }

        // 3. Exact curated dictionary match
        exactMap[lower]?.let { ordered.addAll(it) }

        // 4. Phonetic skeleton match (catches unseen spelling variants)
        val skel = phoneticSkeleton(lower)
        if (skel.length >= 2) {
            skeletonMap[skel]?.let { candidates ->
                for (bn in candidates) {
                    if (ordered.size >= limit - 2) break
                    ordered.add(bn)
                }
            }
        }

        // 5. Morphological inflection match (e.g. "bondhuder" -> "বন্ধুদের", "desher" -> "দেশের")
        if (lower.length >= 4 && exactMap[lower] == null) {
            val inflected = BanglishMorphology.inflect(lower) { stem ->
                exactMap[stem] ?: skeletonMap[phoneticSkeleton(stem)].orEmpty()
            }
            for (bn in inflected) {
                ordered.add(bn)
                if (ordered.size >= limit - 2) break
            }
        }

        // 6. Fuzzy typo correction (edit distance <= 1 for length >= 4 when exact/skeleton missed)
        if (lower.length >= 4 && exactMap[lower] == null && ordered.size < 3) {
            for (bn in findFuzzyMatches(lower, maxMatches = 4)) {
                ordered.add(bn)
            }
        }

        // 7. DP joined multi-word segmentation (supports inflected chunks too!)
        if (lower.length >= 6 && exactMap[lower] == null) {
            segmentJoinedPhrase(lower)?.let { ordered.add(it) }
        }

        // 8a. Native Rust Avro Phonetic engine (rupantor, MPL-2.0) when libglasskey_rupantor.so is bundled
        RupantorNative.convert(lower)?.let { ordered.add(it) }

        // 8b. Trie-based multi-hypothesis phonetic transliteration (always available fallback for ANY unseen word)
        for (bn in transliterate(lower)) {
            if (bn.isNotBlank()) ordered.add(bn)
        }

        // 9. O(L + K) RankedPrefixTrie completions
        if (lower.length >= 2 && ordered.size < limit - 2) {
            for (k in prefixTrie.getTopKeys(lower, excludeExact = lower, limit = 8)) {
                exactMap[k]?.firstOrNull()?.let { ordered.add(it) }
                if (ordered.size >= limit - 2) break
            }
        }

        // 10. Always preserve raw English spelling for seamless mixed Bangla+English typing
        val finalList = ordered.take((limit - 1).coerceAtLeast(1)).toMutableList()
        if (!finalList.contains(raw)) {
            finalList.add(raw)
        }
        return finalList.take(limit)
    }

    fun learnSelection(context: Context, romanInput: String, chosenBangla: String) {
        val bn = chosenBangla.trim()
        if (bn.isEmpty()) return
        ensureLoaded(context)

        val roman = romanInput.trim().lowercase()
        val isBangla = bn.any { it in '\u0980'..'\u09FF' }
        if (roman.isNotEmpty() && isBangla && roman.all { it in 'a'..'z' || it == '\'' }) {
            learnedMappings.remove(roman)
            learnedMappings[roman] = bn
            while (learnedMappings.size > MAX_LEARNED_ENTRIES) {
                val eldest = learnedMappings.entries.firstOrNull()?.key ?: break
                learnedMappings.remove(eldest)
            }
        }
        if (isBangla && bn.length >= 2 && !bn.contains(' ')) {
            val prev = learnedWordFreq[bn] ?: 0
            learnedWordFreq.remove(bn)
            learnedWordFreq[bn] = prev + 1
            while (learnedWordFreq.size > MAX_LEARNED_ENTRIES) {
                val eldest = learnedWordFreq.entries.firstOrNull()?.key ?: break
                learnedWordFreq.remove(eldest)
            }
        }
        persist(context)
    }

    fun saveCustomShortcut(context: Context, shortcut: String, expansion: String) {
        ensureLoaded(context)
        val k = shortcut.trim().lowercase()
        val v = expansion.trim()
        if (k.isNotEmpty() && v.isNotEmpty()) {
            customShortcuts[k] = v
            persist(context)
        }
    }

    private fun ensureLoaded(context: Context) {
        if (cacheLoaded) return
        cacheLoaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        loadJsonStringMap(prefs.getString(KEY_LEARNED_MAPPINGS, null), learnedMappings)
        loadJsonStringMap(prefs.getString(KEY_CUSTOM_SHORTCUTS, null), customShortcuts)
        prefs.getString(KEY_LEARNED_WORDS, null)?.let { jsonStr ->
            try {
                val obj = JSONObject(jsonStr)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optInt(k, 0)
                    if (k.isNotBlank() && v > 0) learnedWordFreq[k] = v
                }
            } catch (_: Exception) {
                // Ignore corrupted prefs
            }
        }
    }

    private fun loadJsonStringMap(jsonStr: String?, target: MutableMap<String, String>) {
        if (jsonStr.isNullOrBlank()) return
        try {
            val obj = JSONObject(jsonStr)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, "")
                if (k.isNotBlank() && v.isNotBlank()) target[k] = v
            }
        } catch (_: Exception) {
            // Ignore corrupted prefs
        }
    }

    private fun persist(context: Context) {
        val mapJson = JSONObject()
        for ((k, v) in learnedMappings) mapJson.put(k, v)
        val freqJson = JSONObject()
        for ((k, v) in learnedWordFreq) freqJson.put(k, v)
        val shortcutJson = JSONObject()
        for ((k, v) in customShortcuts) shortcutJson.put(k, v)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LEARNED_MAPPINGS, mapJson.toString())
            .putString(KEY_LEARNED_WORDS, freqJson.toString())
            .putString(KEY_CUSTOM_SHORTCUTS, shortcutJson.toString())
            .apply()
    }

    private fun phoneticSkeleton(input: String): String {
        if (input.isEmpty()) return ""
        val s = input.lowercase()
            .replace("chh", "c")
            .replace("ch", "c")
            .replace("sh", "s")
            .replace("bh", "v")
            .replace("ph", "f")
            .replace("th", "t")
            .replace("dh", "d")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("jh", "j")
            .replace("rh", "r")
            .replace("aa", "a")
            .replace("ee", "i")
            .replace("ii", "i")
            .replace("oo", "u")
            .replace("uu", "u")
            .replace("z", "j")
            .replace("w", "o")
            .replace("q", "k")
            .replace("x", "ks")

        val sb = StringBuilder(s.length)
        var prev = '\u0000'
        for (ch in s) {
            if (ch != prev) {
                sb.append(ch)
                prev = ch
            }
        }
        return sb.toString()
    }

    /** Fast Damerau-Levenshtein distance <= 1 lookup across adjacent length buckets only. */
    private fun findFuzzyMatches(lower: String, maxMatches: Int): List<String> {
        val len = lower.length
        val firstChar = lower[0]
        val hits = ArrayList<Pair<String, Int>>()
        for (candLen in (len - 1)..(len + 1)) {
            val bucket = keysByLength[candLen] ?: continue
            for (cand in bucket) {
                if (cand[0] != firstChar) continue
                if (isEditDistanceOne(lower, cand)) {
                    exactMap[cand]?.firstOrNull()?.let { bn ->
                        hits.add(bn to (keyRank[cand] ?: Int.MAX_VALUE))
                    }
                }
            }
        }
        hits.sortBy { it.second }
        val unique = LinkedHashSet<String>()
        for ((bn, _) in hits) {
            unique.add(bn)
            if (unique.size >= maxMatches) break
        }
        return unique.toList()
    }

    private fun isEditDistanceOne(a: String, b: String): Boolean {
        val la = a.length
        val lb = b.length
        if (abs(la - lb) > 1 || a == b) return false
        var i = 0
        var j = 0
        var diffs = 0
        while (i < la && j < lb) {
            if (a[i] == b[j]) {
                i++
                j++
            } else {
                diffs++
                if (diffs > 1) return false
                // Adjacent transposition (e.g. "amra" vs "amar")
                if (la == lb && i + 1 < la && a[i] == b[i + 1] && a[i + 1] == b[i]) {
                    i += 2
                    j += 2
                } else if (la == lb) {
                    i++
                    j++
                } else if (la > lb) {
                    i++
                } else {
                    j++
                }
            }
        }
        if (i < la || j < lb) diffs++
        return diffs == 1
    }

    /** DP joined-word segmenter supporting both exact dictionary chunks and inflected stems. */
    private fun segmentJoinedPhrase(word: String): String? {
        val n = word.length
        if (n < 6 || n > 32) return null
        val bestScore = IntArray(n + 1) { Int.MAX_VALUE }
        val prevIdx = IntArray(n + 1) { -1 }
        val tokenBn = arrayOfNulls<String>(n + 1)
        bestScore[0] = 0

        for (i in 0 until n) {
            if (bestScore[i] == Int.MAX_VALUE) continue
            val maxEnd = (i + 15).coerceAtMost(n)
            for (j in i + 2..maxEnd) {
                if (i == 0 && j == n) continue
                val piece = word.substring(i, j)
                val bn = exactMap[piece]?.firstOrNull()
                    ?: (if (piece.length >= 4) {
                        BanglishMorphology.inflect(piece) { stem -> exactMap[stem].orEmpty() }.firstOrNull()
                    } else null)
                    ?: continue
                val bonus = if (exactMap.containsKey(piece)) 0 else 12
                val cost = bestScore[i] + 100 + bonus - (j - i) * 3
                if (cost < bestScore[j]) {
                    bestScore[j] = cost
                    prevIdx[j] = i
                    tokenBn[j] = bn
                }
            }
        }
        if (bestScore[n] == Int.MAX_VALUE) return null
        val parts = mutableListOf<String>()
        var cur = n
        while (cur > 0) {
            val bn = tokenBn[cur] ?: return null
            parts.add(bn)
            cur = prevIdx[cur]
        }
        if (parts.size < 2) return null
        parts.reverse()
        return parts.joinToString(" ")
    }

    /**
     * Multi-hypothesis Trie-based phonetic transliterator returning natural Bengali forms
     * covering Avro-style context rules (reph `র্`, intervocalic `য়`, `ঙ`, `ওয়`, `oy`),
     * Natva-Bidhi (`ণত্ব বিধান`), primary/alternate consonants, and loanword endings.
     */
    fun transliterate(raw: String): List<String> {
        val s = raw.lowercase().trim()
        if (s.isEmpty()) return emptyList()
        val results = LinkedHashSet<String>()
        val primary = transliterateVariant(s, useAltConsonants = false, explicitMiddleO = false, allowReph = true)
        results.add(primary)
        // Natva-Bidhi (ণত্ব বিধান): e.g. দর্পন -> দর্পণ, নির্মান -> নির্মাণ, কারন -> কারণ
        applyNatvaBidhi(primary)?.let { results.add(it) }
        results.add(transliterateVariant(s, useAltConsonants = true, explicitMiddleO = false, allowReph = true))
        results.add(transliterateVariant(s, useAltConsonants = false, explicitMiddleO = true, allowReph = true))
        results.add(transliterateVariant(s, useAltConsonants = false, explicitMiddleO = false, allowReph = false))
        results.add(transliterateVariant(s, useAltConsonants = true, explicitMiddleO = true, allowReph = false))
        return results.filter { it.isNotBlank() }
    }

    /**
     * Applies basic Bengali Natva-Bidhi: after `র্` (reph), `র`, `ঋ`/`ৃ`, or `ষ`
     * (with only vowels/kars/velars/labials/হ/য় in between), replace `ন` with `ণ`.
     */
    private fun applyNatvaBidhi(bn: String): String? {
        if (!bn.contains('ন')) return null
        val triggerSet = setOf('ঋ', 'ৃ', 'র', 'ষ')
        val passThrough = setOf(
            'া', 'ি', 'ী', 'ু', 'ূ', 'ৃ', 'ে', 'ৈ', 'ো', 'ৌ', '্', '\u09BC',
            'ক', 'খ', 'গ', 'ঘ', 'ঙ', 'প', 'ফ', 'ব', 'ভ', 'ম', 'হ', 'য', 'অ', 'আ', 'ই', 'ঈ', 'উ', 'ঊ', 'এ', 'ঐ', 'ও', 'ঔ'
        )
        val chars = bn.toCharArray()
        var triggered = false
        var changed = false
        for (idx in chars.indices) {
            val c = chars[idx]
            if (c in triggerSet) {
                triggered = true
                continue
            }
            if (triggered) {
                if (c == 'ন') {
                    val next = chars.getOrNull(idx + 1)
                    // Avoid turning conjuncts like ন্ত/ন্দ/ন্হ into ণ unless followed by word-end or vowel/কার/য়
                    val isSafe = next == null || next in setOf('া', 'ি', 'ী', 'ু', 'ূ', 'ে', 'ৈ', 'ো', 'ৌ', 'য', 'ক', 'গ', 'প', 'ব', 'ম')
                    if (isSafe) {
                        chars[idx] = 'ণ'
                        changed = true
                    }
                    triggered = false
                } else if (c !in passThrough) {
                    triggered = false
                }
            }
        }
        return if (changed) String(chars) else null
    }

    private fun transliterateVariant(
        s: String,
        useAltConsonants: Boolean,
        explicitMiddleO: Boolean,
        allowReph: Boolean
    ): String {
        val out = StringBuilder(s.length * 2)
        val n = s.length
        var i = 0
        var prevWasConsonant = false
        var prevWasCluster = false
        var pendingReph = false
        var prevWasPlainR = false

        fun isVowelChar(ch: Char) = ch == 'a' || ch == 'e' || ch == 'i' || ch == 'o' || ch == 'u'
        fun isRephFollower(ch: Char) = ch in 'a'..'z' && !isVowelChar(ch) && ch != 'h' && ch != 'r' && ch != 'y' && ch != 'w'

        while (i < n) {
            val ch = s[i]

            // Common English loanword suffixes at word end (e.g. "-tion", "-ment", "-ing")
            if (prevWasConsonant && n - i == 4 && s.endsWith("tion")) {
                out.append("শন")
                break
            }
            if (n - i == 4 && s.endsWith("ment")) {
                out.append("মেন্ট")
                break
            }
            if (i > 0 && n - i == 3 && s.endsWith("ing")) {
                out.append("িং")
                break
            }

            // 2-char vowels & `ri` -> `ৃ` after consonant
            if (i + 2 <= n) {
                val two = s.substring(i, i + 2)
                val nextAfterTwoIsVowel = i + 2 < n && isVowelChar(s[i + 2])
                val v2 = when (two) {
                    "aa" -> if (prevWasConsonant) "া" else "আ"
                    "ii", "ee" -> if (prevWasConsonant) "ী" else "ঈ"
                    "uu", "oo" -> if (prevWasConsonant) "ূ" else "ঊ"
                    "oi" -> if (prevWasConsonant) "ৈ" else "ঐ"
                    "ou" -> if (prevWasConsonant) "ৌ" else "ঔ"
                    // Only treat "ow" as diphthong when NOT followed by a vowel ("bow" -> বৌ, "howa" -> হওয়া)
                    "ow" -> if (!nextAfterTwoIsVowel) (if (prevWasConsonant) "ৌ" else "ঔ") else null
                    else -> null
                }
                if (v2 != null) {
                    out.append(v2)
                    prevWasConsonant = false
                    prevWasCluster = false
                    pendingReph = false
                    prevWasPlainR = false
                    i += 2
                    continue
                }
                if (two == "ri" && prevWasConsonant) {
                    out.append('ৃ')
                    prevWasConsonant = false
                    prevWasCluster = false
                    pendingReph = false
                    prevWasPlainR = false
                    i += 2
                    continue
                }
            }

            // Single vowel
            if (isVowelChar(ch)) {
                val nextCh = if (i + 1 < n) s[i + 1] else '\u0000'
                when (ch) {
                    'a' -> {
                        if (prevWasConsonant) {
                            out.append('া')
                        } else if (i == 0 && !useAltConsonants && nextCh != '\u0000' && !isVowelChar(nextCh)) {
                            out.append('আ')
                        } else {
                            out.append('অ')
                        }
                    }
                    'i' -> out.append(if (prevWasConsonant) 'ি' else 'ই')
                    'u' -> out.append(if (prevWasConsonant) 'ু' else 'উ')
                    'e' -> out.append(if (prevWasConsonant) 'ে' else 'এ')
                    'o' -> {
                        if (prevWasConsonant) {
                            // Suppress explicit o-kar before 'y' ("joy" -> জয়, "hoy" -> হয়, "noy" -> নয়)
                            // and after consonant clusters/reph on inherent variant ("torko" -> তর্ক, "kormo" -> কর্ম)
                            val suppressFinalClusterO = i == n - 1 && prevWasCluster && !explicitMiddleO
                            if (nextCh != 'y' && !suppressFinalClusterO && (i == n - 1 || explicitMiddleO)) {
                                out.append('ো')
                            }
                        } else {
                            out.append(if (useAltConsonants) 'অ' else 'ও')
                        }
                    }
                }
                prevWasConsonant = false
                prevWasCluster = false
                pendingReph = false
                prevWasPlainR = false
                i++
                continue
            }

            // Avro Rule: post-vowel 'r' before consonant -> reph `র্` ("torko" -> তর্ক, "borsha" -> বর্ষা)
            if (allowReph && ch == 'r' && i > 0 && !prevWasConsonant && !pendingReph && i + 1 < n && isRephFollower(s[i + 1])) {
                out.append("র্")
                prevWasConsonant = false
                prevWasCluster = false
                pendingReph = true
                prevWasPlainR = false
                i++
                continue
            }

            // Post-consonant 'y' -> য-ফলা (্য)
            if (ch == 'y' && prevWasConsonant) {
                out.append("্য")
                prevWasConsonant = true
                prevWasCluster = true
                pendingReph = false
                prevWasPlainR = false
                i++
                continue
            }

            // Avro Rule: intervocalic / post-vowel 'y' -> `য়` ("maya" -> মায়া, "meye" -> মেয়ে, "doya" -> দয়া)
            if (ch == 'y' && i > 0 && !prevWasConsonant && !pendingReph) {
                out.append("য়")
                prevWasConsonant = true
                prevWasCluster = false
                prevWasPlainR = false
                i++
                continue
            }

            // Avro Rule: post-vowel 'w' before vowel -> `ওয়` ("hawa" -> হাওয়া, "dewa" -> দেওয়া, "howa" -> হওয়া)
            // When explicit 'ো' was already emitted ("khowa"), emit just `য়` -> খোয়া
            if (ch == 'w' && i > 0 && !prevWasConsonant && !pendingReph) {
                val nextIsVowel = i + 1 < n && isVowelChar(s[i + 1])
                if (nextIsVowel) {
                    if (out.isNotEmpty() && out[out.length - 1] == 'ো') {
                        out.append("য়")
                    } else {
                        out.append("ওয়")
                    }
                    prevWasConsonant = true
                    prevWasCluster = false
                    prevWasPlainR = false
                    i++
                    continue
                }
            }

            // O(L) Trie longest-match consonant / conjunct / mark rule
            val match = ruleTrie.findLongest(s, i, maxLen = 4)
            if (match != null) {
                val (token, consumed) = match
                if (token.isKarOrVowel) {
                    out.append(token.primary)
                    prevWasConsonant = false
                    prevWasCluster = false
                    pendingReph = false
                    prevWasPlainR = false
                } else {
                    // Avro Rule: "ng" followed by a vowel -> `ঙ` ("rongin" -> রঙিন, "bangali" -> বাঙালি)
                    if (consumed == 2 && ch == 'n' && s[i + 1] == 'g' && i + consumed < n && isVowelChar(s[i + consumed])) {
                        out.append("ঙ")
                        prevWasConsonant = true
                        prevWasCluster = pendingReph
                        pendingReph = false
                        prevWasPlainR = false
                        i += consumed
                        continue
                    }

                    val chosen = if (useAltConsonants) token.alt else token.primary
                    // Handle word-final "y" cleanly as "য়"
                    val finalGlyph = if (consumed == 1 && ch == 'y' && i + 1 == n) "য়" else chosen
                    val endsWithFlap = out.endsWith("ড়") || out.endsWith("ঢ়")
                    val blockSmartJoinAfterR = !allowReph && prevWasPlainR
                    var joinedWithHasanta = false
                    if (prevWasConsonant && !endsWithFlap && !blockSmartJoinAfterR) {
                        if (token.joinWithHasanta) {
                            out.append('্')
                            joinedWithHasanta = true
                        } else if (consumed == 1 && token.isConsonant && ch != 'h' && ch != 'w') {
                            val nextIdx = i + consumed
                            val nextIsVowelOrY = nextIdx < n && (isVowelChar(s[nextIdx]) || s[nextIdx] == 'y')
                            val isLiquidOrNasal = ch == 'r' || ch == 'l' || ch == 'n' || ch == 'm'
                            if (nextIsVowelOrY && (isLiquidOrNasal || finalGlyph in setOf("ত", "ট", "দ", "ড", "ক", "প", "ব", "ম", "জ"))) {
                                // Smart cluster join (e.g. "kto" -> ক্ত, "pl" -> প্ল, "tr" -> ত্র)
                                out.append('্')
                                joinedWithHasanta = true
                            }
                        }
                    }
                    out.append(finalGlyph)
                    prevWasCluster = pendingReph || joinedWithHasanta || finalGlyph.contains('্')
                    pendingReph = false
                    prevWasPlainR = (consumed == 1 && ch == 'r' && finalGlyph == "র")
                    // Standalone 'w' emitting vowel letter 'ও' should not set prevWasConsonant = true
                    prevWasConsonant = if (consumed == 1 && ch == 'w' && finalGlyph == "ও") false else token.isConsonant
                }
                i += consumed
                continue
            }

            out.append(ch)
            prevWasConsonant = false
            prevWasCluster = false
            pendingReph = false
            prevWasPlainR = false
            i++
        }

        return out.toString()
    }
}
