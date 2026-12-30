package com.example.keyboard

import android.content.Context
import org.json.JSONObject

/**
 * Fast, offline, zero-dependency word suggestion engine combining a curated high-frequency
 * English dictionary with persistent user-typed word frequencies stored in SharedPreferences.
 */
object WordSuggestionEngine {
    private const val PREFS_NAME = "glasskey_suggestions_prefs"
    private const val KEY_USER_WORDS = "user_word_freq_json"
    private const val MAX_USER_WORDS = 400

    private val userFreqCache = linkedMapOf<String, Int>()
    private var cacheLoaded = false

    private val DEFAULT_STARTERS = listOf(
        "I", "The", "Hello", "Hi", "Please", "Thanks", "Thank", "Yes", "No", "Okay",
        "Good", "How", "What", "Where", "When", "Can", "We", "You", "My", "This",
        "That", "Sorry", "Sure", "Great", "Nice", "Welcome", "Let", "Let's", "Today", "Tomorrow"
    )

    private val COMMON_WORDS = listOf(
        // Everyday & chat
        "a", "about", "above", "account", "across", "action", "active", "actually", "add", "address",
        "after", "again", "against", "age", "ago", "agree", "ahead", "air", "all", "allow",
        "almost", "alone", "along", "already", "also", "always", "am", "amazing", "among", "amount",
        "an", "and", "android", "angry", "another", "answer", "any", "anyone", "anything", "anyway",
        "app", "appear", "apply", "area", "are", "around", "arrive", "art", "ask", "at",
        "audio", "auto", "available", "away", "awesome",
        "b", "baby", "back", "bad", "bag", "bail", "ball", "band", "Bangla", "Bangladesh",
        "bank", "Bank", "bar", "base", "basic", "battle", "Bazar", "be", "beautiful", "because",
        "become", "bed", "been", "before", "begin", "behind", "believe", "below", "Bengal", "best",
        "better", "between", "big", "bike", "bill", "bird", "birth", "bit", "black", "blue",
        "BNP", "board", "body", "book", "both", "bottom", "box", "boy", "break", "bring",
        "brother", "browser", "build", "bus", "business", "busy", "but", "button", "buy", "by",
        "call", "calm", "came", "camera", "can", "cancel", "cannot", "car", "card", "care",
        "carry", "case", "cat", "catch", "cause", "center", "certain", "chance", "change", "chat",
        "check", "child", "choice", "choose", "city", "class", "clean", "clear", "click", "clipboard",
        "close", "cloud", "code", "cold", "color", "come", "comment", "common", "company", "compare",
        "complete", "computer", "confirm", "connect", "contact", "content", "continue", "control", "cool", "copy",
        "correct", "cost", "could", "count", "country", "couple", "course", "cover", "create", "cup",
        "current", "cursor", "custom", "cut",
        "daily", "dark", "data", "date", "day", "deal", "dear", "decide", "deep", "default",
        "delete", "design", "detail", "device", "did", "different", "direct", "do", "does", "dog",
        "done", "door", "double", "down", "download", "dream", "drink", "drive", "drop", "during",
        "each", "early", "earth", "easy", "eat", "edit", "effect", "either", "else", "email",
        "emoji", "empty", "enable", "end", "energy", "English", "enjoy", "enough", "enter", "equal",
        "error", "even", "evening", "ever", "every", "everyone", "everything", "exact", "example", "excited",
        "exit", "expect", "experience", "extra", "eye",
        "face", "facebook", "fact", "fair", "fall", "family", "far", "fast", "father", "favorite",
        "fear", "feel", "few", "field", "fight", "figure", "file", "fill", "final", "find",
        "fine", "finger", "finish", "fire", "first", "fit", "five", "fix", "floor", "flower",
        "focus", "follow", "font", "food", "foot", "for", "forget", "form", "forward", "found",
        "four", "free", "fresh", "friend", "from", "front", "full", "fun", "funny", "future",
        "game", "garden", "general", "get", "gift", "girl", "give", "glad", "glass", "GlassKey",
        "go", "goal", "god", "going", "gold", "gone", "good", "Google", "got", "great",
        "green", "ground", "group", "grow", "guess", "guide", "guy",
        "had", "hair", "half", "hand", "happen", "happy", "hard", "has", "have", "he",
        "head", "health", "hear", "heart", "heat", "heavy", "hello", "help", "her", "here",
        "hey", "hi", "hide", "high", "him", "himself", "his", "history", "hit", "hold",
        "home", "hope", "hot", "hotel", "hour", "house", "how", "however", "huge", "human",
        "hundred", "hurry", "hurt",
        "I", "idea", "if", "image", "imagine", "important", "improve", "in", "include", "indeed",
        "info", "inside", "install", "instead", "interesting", "internet", "into", "invite", "is", "issue",
        "it", "item", "its", "itself",
        "job", "join", "joke", "journey", "joy", "jump", "just",
        "keep", "key", "keyboard", "kid", "kind", "king", "kitchen", "knew", "know", "knowledge",
        "language", "large", "last", "late", "later", "laugh", "layout", "lead", "learn", "least",
        "leave", "left", "less", "let", "letter", "level", "life", "light", "like", "line",
        "link", "list", "listen", "little", "live", "load", "local", "lock", "login", "long",
        "look", "lose", "lost", "lot", "loud", "love", "low", "luck", "lucky",
        "machine", "made", "magic", "mail", "main", "make", "man", "manage", "many", "map",
        "mark", "market", "match", "matter", "may", "maybe", "me", "mean", "meet", "member",
        "memory", "menu", "message", "middle", "might", "mile", "mind", "mine", "minute", "miss",
        "mobile", "mode", "model", "modern", "moment", "money", "month", "more", "morning", "most",
        "mother", "move", "movie", "much", "music", "must", "my", "myself",
        "name", "natural", "near", "need", "never", "new", "news", "next", "nice", "night",
        "no", "nobody", "none", "normal", "north", "not", "note", "nothing", "notice", "now",
        "number", "numpad",
        "off", "offer", "office", "often", "oh", "oil", "ok", "okay", "old", "on",
        "once", "one", "online", "only", "open", "option", "or", "order", "other", "our",
        "out", "outside", "over", "own",
        "pad", "page", "pain", "pair", "paper", "parent", "part", "party", "pass", "password",
        "past", "paste", "path", "pause", "pay", "peace", "people", "perfect", "person", "phone",
        "photo", "pick", "picture", "piece", "pin", "pinned", "place", "plan", "play", "player",
        "please", "plus", "point", "popup", "possible", "post", "power", "press", "pretty", "price",
        "print", "private", "problem", "process", "product", "profile", "program", "project", "public", "pull",
        "push", "put",
        "quality", "question", "quick", "quickly", "quiet", "quite",
        "rain", "raise", "ran", "random", "range", "rate", "reach", "read", "ready", "real",
        "really", "reason", "recent", "record", "red", "redo", "remember", "remove", "reply", "report",
        "request", "reset", "rest", "result", "return", "rich", "ride", "right", "ring", "rise",
        "road", "rock", "room", "round", "rule", "run", "running",
        "sad", "safe", "said", "same", "save", "saved", "saw", "say", "school", "screen",
        "screenshot", "scroll", "search", "second", "secret", "see", "seem", "select", "selected", "self",
        "sell", "send", "sense", "sent", "serious", "service", "set", "setting", "settings", "several",
        "shadow", "share", "she", "short", "should", "show", "shut", "side", "sign", "simple",
        "since", "sing", "single", "sister", "sit", "site", "six", "size", "sky", "sleep",
        "slow", "small", "smart", "smile", "smooth", "so", "social", "soft", "some", "someone",
        "something", "sometimes", "son", "song", "soon", "sorry", "sort", "sound", "south", "space",
        "speak", "special", "speed", "spend", "stand", "star", "start", "state", "stay", "step",
        "still", "stop", "store", "story", "street", "strong", "student", "study", "style", "such",
        "sudden", "sugar", "suggest", "suggestion", "summer", "sun", "super", "support", "sure", "swap",
        "sweet", "switch", "symbol", "system",
        "tab", "table", "take", "talk", "tall", "tap", "taste", "tea", "teach", "team",
        "tech", "tell", "ten", "test", "text", "than", "thank", "thanks", "that", "the",
        "their", "them", "theme", "then", "there", "these", "they", "thing", "think", "third",
        "this", "those", "though", "thought", "thousand", "three", "through", "throw", "thus", "ticket",
        "time", "tiny", "tired", "title", "to", "today", "together", "told", "tomorrow", "tonight",
        "too", "took", "tool", "toolbar", "top", "total", "touch", "toward", "town", "track",
        "train", "travel", "tree", "trip", "true", "trust", "try", "turn", "two", "type",
        "under", "understand", "undo", "unique", "unit", "until", "up", "update", "upload", "us",
        "use", "useful", "user", "usually",
        "value", "very", "video", "view", "visit", "voice", "volume",
        "wait", "wake", "walk", "wall", "want", "warm", "was", "wash", "watch", "water",
        "way", "we", "weak", "wear", "weather", "web", "website", "week", "weekend", "welcome",
        "well", "went", "were", "west", "what", "when", "where", "whether", "which", "while",
        "white", "who", "whole", "whom", "whose", "why", "wide", "wife", "wifi", "will",
        "win", "window", "wish", "with", "within", "without", "woman", "wonder", "word", "work",
        "working", "world", "worry", "worse", "worth", "would", "write", "wrong",
        "year", "yellow", "yes", "yesterday", "yet", "you", "young", "your", "yourself", "youtube",
        "zero", "zone"
    )

    private fun ensureLoaded(context: Context) {
        if (cacheLoaded) return
        cacheLoaded = true
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_USER_WORDS, null) ?: return
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                userFreqCache[k] = obj.optInt(k, 1)
            }
        } catch (_: Exception) {
            // Ignore malformed prefs
        }
    }

    fun learnWord(context: Context, rawWord: String) {
        val cleaned = rawWord.trim().trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }
        if (cleaned.length < 2 || cleaned.length > 28) return
        if (!cleaned.any { it.isLetter() }) return
        ensureLoaded(context)
        val count = (userFreqCache[cleaned] ?: 0) + 1
        userFreqCache[cleaned] = count

        if (userFreqCache.size > MAX_USER_WORDS) {
            val minEntry = userFreqCache.entries.minByOrNull { it.value }
            if (minEntry != null) {
                userFreqCache.remove(minEntry.key)
            }
        }
        val obj = JSONObject()
        userFreqCache.forEach { (k, v) -> obj.put(k, v) }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_WORDS, obj.toString())
            .apply()
    }

    /**
     * Returns up to [limit] ranked suggestions for the current word prefix.
     * User-learned words appear boosted first, followed by curated dictionary matches.
     */
    fun getSuggestions(context: Context, prefix: String, limit: Int = 18): List<String> {
        ensureLoaded(context)
        val trimmed = prefix.trim()
        if (trimmed.isEmpty()) {
            val learnedTop = userFreqCache.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(6)
            return (learnedTop + DEFAULT_STARTERS)
                .distinctBy { it.lowercase() }
                .take(limit)
        }

        val lower = trimmed.lowercase()
        val results = linkedMapOf<String, Int>()

        // 1. User-learned words matching prefix (highest score boost)
        for ((word, freq) in userFreqCache) {
            if (word.lowercase().startsWith(lower)) {
                results[word] = 1000 + freq * 10
            }
        }

        // 2. Curated common dictionary matches
        val startsWithCap = trimmed.first().isUpperCase()
        for (idx in COMMON_WORDS.indices) {
            val raw = COMMON_WORDS[idx]
            if (raw.lowercase().startsWith(lower)) {
                val display = if (startsWithCap && raw.first().isLowerCase()) {
                    raw.replaceFirstChar { it.uppercase() }
                } else {
                    raw
                }
                if (results.keys.none { it.equals(display, ignoreCase = true) }) {
                    val exactBonus = if (raw.equals(trimmed, ignoreCase = true)) 250 else 0
                    val lengthBonus = (20 - raw.length).coerceAtLeast(0)
                    results[display] = exactBonus + lengthBonus + (500 - idx.coerceAtMost(450))
                }
            }
        }

        val ranked = results.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .toMutableList()

        // Always keep the literal prefix accessible if dictionary has fewer than 3 matches
        if (ranked.none { it.equals(trimmed, ignoreCase = true) }) {
            ranked.add(0, trimmed)
        }
        return ranked.take(limit)
    }
}
