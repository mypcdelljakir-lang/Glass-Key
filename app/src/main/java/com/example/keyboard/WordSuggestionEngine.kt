package com.example.keyboard

import android.content.Context
import org.json.JSONObject

/**
 * Fast, offline, zero-dependency word suggestion engine featuring:
 * - Frequency-ranked English & Banglish everyday chat dictionary
 * - Contraction auto-suggestions (e.g. "dont" -> "don't", "im" -> "I'm")
 * - Next-word bigram predictions after spaces/sentences
 * - Damerau-Levenshtein typo correction (edit distance <= 1 & adjacent transpositions)
 * - Persistent user-learned word frequencies with case-insensitive deduplication
 */
object WordSuggestionEngine {
    private const val PREFS_NAME = "glasskey_suggestions_prefs"
    private const val KEY_USER_WORDS = "user_word_freq_json"
    private const val MAX_USER_WORDS = 500

    private data class LearnedEntry(val display: String, val count: Int)

    private val userFreqCache = linkedMapOf<String, LearnedEntry>()
    private var cacheLoaded = false

    private val DEFAULT_STARTERS = listOf(
        "I", "The", "Hello", "Hi", "Please", "Thanks", "Thank", "Yes", "No", "Okay",
        "Good", "How", "What", "Where", "When", "Can", "We", "You", "My", "This",
        "That", "Sorry", "Sure", "Great", "Nice", "Welcome", "Assalamu", "Ami", "Tumi", "Today"
    )

    // Words that should preserve capitalization unless typed in ALL CAPS
    private val PROPER_CASE_MAP = mapOf(
        "i" to "I",
        "i'm" to "I'm",
        "i've" to "I've",
        "i'll" to "I'll",
        "i'd" to "I'd",
        "bangladesh" to "Bangladesh",
        "bangla" to "Bangla",
        "bengali" to "Bengali",
        "english" to "English",
        "dhaka" to "Dhaka",
        "chattogram" to "Chattogram",
        "sylhet" to "Sylhet",
        "rajshahi" to "Rajshahi",
        "khulna" to "Khulna",
        "barishal" to "Barishal",
        "rangpur" to "Rangpur",
        "mymensingh" to "Mymensingh",
        "google" to "Google",
        "android" to "Android",
        "facebook" to "Facebook",
        "whatsapp" to "WhatsApp",
        "youtube" to "YouTube",
        "instagram" to "Instagram",
        "tiktok" to "TikTok",
        "telegram" to "Telegram",
        "glasskey" to "GlassKey",
        "monday" to "Monday",
        "tuesday" to "Tuesday",
        "wednesday" to "Wednesday",
        "thursday" to "Thursday",
        "friday" to "Friday",
        "saturday" to "Saturday",
        "sunday" to "Sunday",
        "january" to "January",
        "february" to "February",
        "march" to "March",
        "april" to "April",
        "may" to "May",
        "june" to "June",
        "july" to "July",
        "august" to "August",
        "september" to "September",
        "october" to "October",
        "november" to "November",
        "december" to "December",
        "eid" to "Eid",
        "ramadan" to "Ramadan",
        "allah" to "Allah",
        "inshallah" to "Inshallah",
        "mashallah" to "Mashallah",
        "alhamdulillah" to "Alhamdulillah",
        "assalamu" to "Assalamu",
        "jakir" to "Jakir",
        "ok" to "OK"
    )

    // Instant contraction & common-typo shortcuts (lowercase key -> preferred replacement)
    private val SHORTCUT_CORRECTIONS = mapOf(
        "im" to listOf("I'm"),
        "ive" to listOf("I've"),
        "ill" to listOf("I'll"),
        "id" to listOf("I'd", "id"),
        "dont" to listOf("don't"),
        "cant" to listOf("can't"),
        "wont" to listOf("won't"),
        "didnt" to listOf("didn't"),
        "doesnt" to listOf("doesn't"),
        "isnt" to listOf("isn't"),
        "arent" to listOf("aren't"),
        "wasnt" to listOf("wasn't"),
        "werent" to listOf("weren't"),
        "havent" to listOf("haven't"),
        "hasnt" to listOf("hasn't"),
        "hadnt" to listOf("hadn't"),
        "wouldnt" to listOf("wouldn't"),
        "couldnt" to listOf("couldn't"),
        "shouldnt" to listOf("shouldn't"),
        "mustnt" to listOf("mustn't"),
        "youre" to listOf("you're"),
        "youll" to listOf("you'll"),
        "youve" to listOf("you've"),
        "youd" to listOf("you'd"),
        "theyre" to listOf("they're"),
        "theyll" to listOf("they'll"),
        "theyve" to listOf("they've"),
        "were" to listOf("were", "we're"),
        "weve" to listOf("we've"),
        "well" to listOf("well", "we'll"),
        "hes" to listOf("he's"),
        "shes" to listOf("she's"),
        "its" to listOf("it's", "its"),
        "thats" to listOf("that's"),
        "whats" to listOf("what's"),
        "whos" to listOf("who's"),
        "wheres" to listOf("where's"),
        "heres" to listOf("here's"),
        "theres" to listOf("there's"),
        "lets" to listOf("let's"),
        "aint" to listOf("ain't"),
        "teh" to listOf("the"),
        "adn" to listOf("and"),
        "nad" to listOf("and"),
        "hte" to listOf("the"),
        "taht" to listOf("that"),
        "thta" to listOf("that"),
        "waht" to listOf("what"),
        "whta" to listOf("what"),
        "hwat" to listOf("what"),
        "wiht" to listOf("with"),
        "wtih" to listOf("with"),
        "yuo" to listOf("you"),
        "oyu" to listOf("you"),
        "tihs" to listOf("this"),
        "htis" to listOf("this"),
        "thsi" to listOf("this"),
        "helo" to listOf("hello"),
        "hllo" to listOf("hello"),
        "hlw" to listOf("hello"),
        "plz" to listOf("please"),
        "pls" to listOf("please"),
        "thx" to listOf("thanks"),
        "tnx" to listOf("thanks"),
        "tanks" to listOf("thanks"),
        "thansk" to listOf("thanks"),
        "thnaks" to listOf("thanks"),
        "plesae" to listOf("please"),
        "plese" to listOf("please"),
        "recieve" to listOf("receive"),
        "beleive" to listOf("believe"),
        "seperate" to listOf("separate"),
        "definately" to listOf("definitely"),
        "definatly" to listOf("definitely"),
        "tommorow" to listOf("tomorrow"),
        "tomorow" to listOf("tomorrow"),
        "tomarrow" to listOf("tomorrow"),
        "beutiful" to listOf("beautiful"),
        "beautifull" to listOf("beautiful"),
        "frend" to listOf("friend"),
        "frined" to listOf("friend"),
        "freind" to listOf("friend"),
        "bother" to listOf("brother", "bother"),
        "mornign" to listOf("morning"),
        "mornig" to listOf("morning"),
        "becuase" to listOf("because"),
        "becouse" to listOf("because"),
        "bcz" to listOf("because"),
        "godd" to listOf("good"),
        "goood" to listOf("good"),
        "okey" to listOf("okay"),
        "sory" to listOf("sorry"),
        "msg" to listOf("message"),
        "ur" to listOf("your"),
        "u" to listOf("you"),
        "r" to listOf("are"),
        "kmeon" to listOf("kemon"),
        "bhlao" to listOf("bhalo"),
        "vlao" to listOf("valo"),
        "ekdm" to listOf("ekdom"),
        "tmi" to listOf("tumi"),
        "apn" to listOf("apni"),
        "tmar" to listOf("tomar"),
        "amr" to listOf("amar"),
        "kmn" to listOf("kemon"),
        "kthay" to listOf("kothay"),
        "akn" to listOf("ekhon"),
        "ekn" to listOf("ekhon"),
        "aslm" to listOf("assalamu"),
        "insh" to listOf("inshallah"),
        "alhm" to listOf("alhamdulillah"),
        "msh" to listOf("mashallah")
    )

    // Curated frequency-ordered English words (index 0 = highest frequency)
    private val FREQUENCY_ENGLISH_WORDS: List<String> = listOf(
        // Top 100 ultra-high-frequency words
        "the", "to", "and", "a", "of", "in", "I", "is", "you", "that",
        "it", "for", "on", "with", "as", "are", "be", "this", "at", "have",
        "from", "or", "by", "not", "but", "was", "we", "they", "can", "will",
        "my", "your", "me", "all", "so", "if", "do", "one", "out", "up",
        "what", "about", "there", "when", "who", "just", "get", "like", "know", "time",
        "good", "now", "more", "some", "would", "could", "should", "has", "had", "been",
        "their", "our", "them", "him", "her", "his", "she", "he", "no", "yes",
        "how", "where", "why", "which", "very", "also", "here", "then", "than", "only",
        "want", "need", "go", "come", "see", "make", "take", "give", "find", "think",
        "tell", "say", "said", "please", "thank", "thanks", "hello", "hi", "hey", "ok",
        // 101-300 core conversation & daily life
        "okay", "sorry", "sure", "great", "nice", "fine", "well", "back", "day", "today",
        "tomorrow", "yesterday", "tonight", "night", "morning", "evening", "afternoon", "week", "month", "year",
        "work", "home", "phone", "call", "text", "message", "send", "sent", "reply", "wait",
        "help", "love", "happy", "hope", "feel", "life", "friend", "friends", "family", "brother",
        "sister", "mother", "father", "baby", "boy", "girl", "man", "woman", "people", "person",
        "someone", "everyone", "everything", "nothing", "anything", "something", "always", "never", "sometimes", "often",
        "maybe", "really", "actually", "already", "still", "again", "soon", "later", "early", "late",
        "right", "left", "next", "last", "first", "second", "third", "new", "old", "big",
        "small", "long", "short", "high", "low", "fast", "slow", "hard", "easy", "best",
        "better", "worse", "bad", "good", "cool", "awesome", "amazing", "beautiful", "perfect", "ready",
        "busy", "free", "open", "close", "start", "stop", "keep", "stay", "leave", "move",
        "turn", "show", "look", "watch", "listen", "hear", "read", "write", "speak", "talk",
        "ask", "answer", "check", "try", "use", "using", "used", "done", "doing", "going",
        "coming", "getting", "making", "looking", "working", "waiting", "thinking", "saying", "talking", "feeling",
        "after", "before", "between", "under", "over", "into", "around", "through", "during", "without",
        "within", "against", "because", "though", "while", "until", "since", "unless", "whether", "however",
        "money", "price", "cost", "pay", "paid", "buy", "sell", "order", "shop", "store",
        "market", "food", "water", "tea", "coffee", "eat", "drink", "sleep", "tired", "sick",
        "pain", "health", "happy", "sad", "angry", "scared", "proud", "excited", "glad", "sorry",
        "welcome", "name", "number", "address", "email", "password", "account", "login", "profile", "settings",
        // 301-700 high-utility vocabulary
        "app", "android", "google", "facebook", "whatsapp", "youtube", "instagram", "telegram", "internet", "wifi",
        "mobile", "device", "screen", "camera", "photo", "picture", "image", "video", "audio", "music",
        "sound", "volume", "song", "game", "play", "player", "link", "page", "site", "website",
        "web", "online", "offline", "download", "upload", "install", "update", "delete", "remove", "save",
        "saved", "share", "copy", "cut", "paste", "undo", "redo", "select", "selected", "edit",
        "search", "find", "filter", "list", "menu", "button", "key", "keyboard", "space", "enter",
        "click", "tap", "press", "touch", "scroll", "swipe", "zoom", "lock", "unlock", "reset",
        "error", "issue", "problem", "fix", "fixed", "bug", "crash", "slow", "fast", "smooth",
        "clear", "clean", "dark", "light", "color", "theme", "font", "size", "style", "design",
        "layout", "mode", "option", "feature", "version", "build", "release", "debug", "test", "code",
        "data", "file", "folder", "memory", "storage", "battery", "charge", "power", "signal", "network",
        "city", "town", "country", "village", "house", "room", "door", "window", "street", "road",
        "car", "bus", "train", "bike", "flight", "ticket", "travel", "trip", "journey", "place",
        "school", "college", "class", "student", "teacher", "exam", "study", "book", "note", "notes",
        "office", "job", "company", "team", "group", "member", "meeting", "project", "plan", "report",
        "business", "service", "product", "quality", "support", "contact", "info", "detail", "details", "reason",
        "result", "change", "changes", "create", "add", "added", "allow", "enable", "disable", "confirm",
        "cancel", "accept", "agree", "decide", "choice", "choose", "pick", "bring", "carry", "hold",
        "push", "pull", "drop", "fall", "rise", "jump", "run", "walk", "drive", "ride",
        "sit", "stand", "wake", "wash", "wear", "live", "meet", "visit", "join", "follow",
        "forget", "remember", "believe", "understand", "explain", "learn", "teach", "practice", "improve", "enjoy",
        "laugh", "smile", "cry", "worry", "care", "trust", "respect", "miss", "wish", "dream",
        "idea", "thought", "mind", "heart", "body", "head", "hand", "eye", "eyes", "face",
        "hair", "foot", "voice", "word", "words", "letter", "story", "news", "post", "comment",
        "chat", "question", "request", "invite", "party", "birthday", "gift", "wish", "congratulations", "bless",
        "peace", "god", "lord", "pray", "prayer", "morning", "weekend", "holiday", "vacation", "weather",
        "rain", "sun", "hot", "cold", "warm", "wind", "sky", "fire", "earth", "river",
        "sea", "tree", "flower", "garden", "park", "hotel", "hospital", "doctor", "medicine", "bank",
        "card", "cash", "bill", "amount", "total", "half", "full", "empty", "extra", "special",
        "simple", "normal", "common", "real", "true", "false", "wrong", "correct", "exact", "certain",
        "possible", "important", "serious", "safe", "secure", "private", "public", "local", "modern", "smart",
        "sweet", "fresh", "clean", "young", "rich", "poor", "strong", "weak", "heavy", "quiet",
        "loud", "funny", "cute", "kind", "dear", "lovely", "wonderful", "fantastic", "brilliant", "lucky",
        "definitely", "probably", "especially", "finally", "suddenly", "quickly", "slowly", "easily", "nearly", "almost",
        "enough", "together", "alone", "ahead", "behind", "inside", "outside", "above", "below", "front",
        "side", "top", "bottom", "middle", "center", "corner", "point", "line", "part", "piece",
        "whole", "couple", "pair", "both", "each", "every", "either", "neither", "many", "much",
        "few", "little", "less", "most", "several", "other", "another", "same", "different", "such",
        "zero", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "hundred", "thousand", "million", "minute", "minutes", "hour", "hours", "days", "weeks", "years",
        "moment", "second", "seconds", "daily", "weekly", "monthly", "forever", "always", "soon", "ago",
        "about", "myself", "yourself", "himself", "herself", "itself", "ourselves", "themselves", "nobody", "anybody",
        "somebody", "everybody", "somewhere", "anywhere", "nowhere", "everywhere", "whatever", "whenever", "wherever", "whoever",
        "don't", "can't", "won't", "didn't", "doesn't", "isn't", "aren't", "wasn't", "weren't", "haven't",
        "hasn't", "hadn't", "wouldn't", "couldn't", "shouldn't", "I'm", "I've", "I'll", "I'd", "you're",
        "you'll", "you've", "they're", "we're", "we'll", "he's", "she's", "it's", "that's", "what's",
        "who's", "where's", "there's", "here's", "let's", "ain't",
        // Extra common verbs & nouns
        "accept", "achieve", "action", "active", "actual", "advice", "afford", "afraid", "agree", "ahead",
        "airport", "alarm", "album", "alert", "alive", "allow", "anger", "animal", "appear", "apply",
        "area", "arrive", "art", "article", "attack", "attend", "auto", "available", "avoid", "award",
        "aware", "away", "bag", "ball", "band", "base", "basic", "beach", "bear", "beat",
        "bed", "begin", "benefit", "bird", "birth", "bit", "black", "block", "blood", "blue",
        "board", "boat", "bonus", "border", "born", "boss", "box", "brain", "brand", "bread",
        "break", "breakfast", "bridge", "bright", "brown", "budget", "build", "building", "burn", "busy",
        "cake", "calm", "camp", "capable", "capital", "capture", "case", "cat", "catch", "cause",
        "celebrate", "cell", "chain", "chair", "chance", "channel", "chapter", "character", "chart", "cheap",
        "cheese", "chicken", "child", "children", "choice", "choose", "circle", "claim", "classic", "client",
        "clock", "clothes", "cloud", "club", "coach", "coast", "coffee", "collect", "comfort", "command",
        "commit", "common", "compare", "complain", "complete", "computer", "condition", "connect", "consider", "continue",
        "control", "cook", "count", "cover", "cream", "credit", "cross", "crowd", "cup", "current",
        "cursor", "custom", "customer", "cycle", "damage", "dance", "danger", "deal", "deep", "default",
        "deliver", "demand", "depend", "describe", "desire", "desk", "dinner", "direct", "dirty", "discover",
        "discuss", "distance", "double", "doubt", "dozen", "draft", "drama", "draw", "dress", "duty",
        "earn", "east", "north", "south", "west", "edge", "effect", "effort", "egg", "energy",
        "engine", "english", "escape", "event", "exact", "example", "exchange", "excuse", "exist", "expect",
        "experience", "expert", "express", "extra", "fact", "fail", "fair", "faith", "famous", "farm",
        "fashion", "fault", "favorite", "fear", "feed", "field", "fight", "figure", "fill", "final",
        "finger", "finish", "fish", "fit", "flat", "floor", "fly", "focus", "force", "form",
        "format", "forward", "found", "frame", "fruit", "fun", "future", "gain", "gate", "general",
        "gentle", "glass", "glasskey", "global", "goal", "gold", "grade", "grand", "grass", "green",
        "ground", "grow", "guard", "guess", "guest", "guide", "guilty", "habit", "hall", "handle",
        "happen", "harm", "hate", "heat", "heaven", "height", "hero", "hide", "hill", "history",
        "hit", "honest", "honor", "horse", "huge", "human", "humor", "hungry", "hurry", "hurt",
        "icon", "ignore", "impact", "include", "income", "increase", "indeed", "index", "indoor", "inform",
        "input", "inside", "instant", "instead", "interesting", "island", "item", "jacket", "jealous", "joke",
        "judge", "juice", "key", "kid", "kids", "king", "kitchen", "knife", "knowledge", "label",
        "lack", "lake", "land", "language", "large", "law", "layer", "lazy", "lead", "leader",
        "lesson", "level", "library", "license", "limit", "load", "local", "logic", "lonely", "loose",
        "lose", "lost", "lot", "luck", "lunch", "machine", "magic", "mail", "main", "manage",
        "manner", "map", "mark", "marry", "master", "match", "matter", "meal", "mean", "measure",
        "media", "milk", "million", "mirror", "mistake", "mix", "model", "mood", "moon", "motor",
        "mountain", "mouth", "movie", "music", "narrow", "nation", "natural", "nature", "near", "neat",
        "neck", "notice", "novel", "number", "numpad", "object", "ocean", "offer", "oil", "once",
        "opinion", "orange", "ordinary", "origin", "output", "owner", "pack", "package", "page", "paint",
        "paper", "parent", "parents", "pass", "past", "path", "pause", "pencil", "pepper", "percent",
        "period", "permit", "personal", "pet", "phase", "pilot", "pin", "pinned", "pink", "pipe",
        "planet", "plant", "plastic", "plate", "pleasure", "plenty", "pocket", "poem", "police", "polite",
        "pool", "popup", "position", "positive", "potato", "pound", "practice", "prefer", "prepare", "present",
        "pretty", "prevent", "print", "priority", "prize", "process", "profit", "program", "progress", "promise",
        "proper", "protect", "prove", "provide", "pure", "purple", "purpose", "puzzle", "queen", "quiet",
        "quite", "radio", "range", "rapid", "rare", "rate", "reach", "react", "receive", "recent",
        "record", "red", "reduce", "refer", "reflect", "refuse", "region", "regret", "reject", "relax",
        "relief", "remain", "remark", "remind", "remote", "rent", "repair", "repeat", "replace", "require",
        "rescue", "research", "resolve", "response", "rest", "return", "review", "reward", "rice", "ring",
        "risk", "roof", "root", "rose", "rough", "round", "route", "row", "royal", "rule",
        "running", "rush", "safety", "salary", "sale", "salt", "sample", "sand", "scale", "scene",
        "schedule", "science", "score", "screenshot", "season", "seat", "secret", "section", "security", "seem",
        "sense", "separate", "series", "serve", "session", "shadow", "shake", "shape", "sheet", "shelf",
        "shine", "shirt", "shock", "shoe", "shoes", "shoot", "shoulder", "shout", "shut", "sight",
        "sign", "silence", "silent", "silver", "similar", "sing", "single", "skin", "sleepy", "slice",
        "slide", "slip", "smoke", "snow", "soap", "social", "soft", "soil", "solid", "solution",
        "solve", "son", "source", "space", "spare", "speed", "spell", "spend", "spirit", "split",
        "sport", "spot", "spread", "spring", "square", "stage", "stamp", "star", "state", "station",
        "status", "steam", "steel", "step", "stick", "stock", "stomach", "stone", "storm", "straight",
        "strange", "stream", "stress", "strict", "strike", "string", "student", "studio", "subject", "submit",
        "success", "sudden", "suffer", "sugar", "suggest", "suggestion", "suit", "summer", "super", "supply",
        "surprise", "survey", "switch", "symbol", "system", "table", "talent", "target", "task", "taste",
        "tax", "tea", "tech", "temple", "term", "thankful", "thick", "thin", "thing", "things",
        "throat", "thumb", "thunder", "tight", "tiny", "tip", "title", "toast", "toilet", "tone",
        "tongue", "tool", "toolbar", "tooth", "topic", "tower", "toy", "track", "trade", "traffic",
        "trash", "treat", "trick", "trouble", "truck", "truth", "tube", "twice", "twin", "type",
        "typing", "ugly", "uncle", "uniform", "union", "unique", "unit", "universe", "university", "unknown",
        "upload", "upper", "upset", "useful", "user", "usual", "usually", "valid", "value", "variety",
        "view", "virus", "vision", "visual", "vital", "wait", "wall", "wallet", "warm", "warn",
        "waste", "wave", "wealth", "weapon", "weight", "wheel", "white", "wide", "wife", "wild",
        "win", "winner", "winter", "wire", "wise", "wonder", "wood", "world", "worth", "wrap",
        "yellow", "youth", "zone",
        // Months & weekdays
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"
    ).distinctBy { it.lowercase() }

    // Common everyday Banglish words (lightly ranked below top English words unless matched closely/learned)
    private val BANGLISH_WORDS: List<String> = listOf(
        "ami", "tumi", "apni", "amader", "tomader", "apnader", "amar", "tomar", "tumar", "apnar",
        "tader", "tini", "uni", "ora", "kemon", "bhalo", "valo", "bhalobashi", "achi", "asi",
        "acho", "aso", "achen", "asen", "kori", "koro", "korbo", "korchi", "kore", "korche",
        "korlam", "korte", "kora", "hobe", "hoy", "hoise", "hoyeche", "hoto", "jabe", "jai",
        "jabo", "jacchi", "jachi", "jete", "jawa", "gelo", "geche", "giye", "asho", "aso",
        "asbo", "aschi", "ashe", "asbe", "eshe", "eseche", "nai", "nei", "ache", "ase",
        "chilo", "thake", "thakbe", "thako", "thaki", "thak", "chai", "cai", "chao", "cao",
        "lagbe", "lage", "lagche", "laglo", "parbo", "pari", "pare", "parchi", "parina", "parbe",
        "dorkar", "ekdom", "ekhon", "akhon", "tokhon", "jokhon", "kothay", "kotha", "kintu", "tahole",
        "tarpor", "tobe", "jodi", "ekhane", "okhane", "sekhane", "eta", "ota", "sheta", "egulo",
        "ogulo", "egula", "ogula", "thik", "moto", "kaj", "taka", "poisha", "somoy", "shomoy",
        "din", "raat", "shokal", "sokal", "bikal", "dupur", "sondha", "sundor", "darun", "khub",
        "beshi", "kom", "boro", "choto", "chhoto", "niche", "upore", "piche", "samne", "pashe",
        "bhai", "vai", "apu", "baba", "maa", "bon", "bondhu", "dost", "bari", "ghor",
        "khabar", "pani", "bhat", "cha", "ghum", "ghuma", "ghumiye", "kharap", "bujhi", "bujhte",
        "bujhlam", "bujho", "jani", "jano", "janina", "jane", "shono", "sono", "dekho", "dekhi",
        "dekhe", "dekhlam", "bolo", "boli", "bolchi", "bolbo", "bollam", "bolte", "dao", "debo",
        "dite", "dilo", "nao", "nebo", "nite", "nilo", "khai", "khabo", "kheyechi", "khelo",
        "dhonnobad", "assalamu", "alaikum", "waalaikum", "assalam", "salam", "inshallah", "mashallah", "alhamdulillah", "subhanallah",
        "allah", "dua", "shuvo", "mobarak", "eid", "ramadan", "khoda", "hafez", "bangla", "bangladesh",
        "bengali", "dhaka", "chattogram", "sylhet", "rajshahi", "khulna", "barishal", "rangpur", "mymensingh", "jakir",
        "obostha", "ki", "keno", "kokhon", "kivabe", "koto", "kisu", "kichu", "sob", "sobai",
        "shob", "shobai", "keu", "kono", "sathe", "kache", "dure", "notun", "purano", "shanti",
        "bazar", "porashona", "pora", "lekha", "likhe", "likhbo", "mon", "hashi", "kanna", "rag",
        "bhoy", "khushi", "kosto", "shopno", "asole", "sotti", "shotti", "mittha", "ache", "hobe"
    ).distinctBy { it.lowercase() }

    // Ranked lookup table (lowercase word -> canonical display + base score)
    private data class DictEntry(val display: String, val baseScore: Int, val isBanglish: Boolean)

    private val DICTIONARY: List<DictEntry> by lazy {
        val list = mutableListOf<DictEntry>()
        val seen = HashSet<String>()
        val engSize = FREQUENCY_ENGLISH_WORDS.size
        FREQUENCY_ENGLISH_WORDS.forEachIndexed { idx, raw ->
            val key = raw.lowercase()
            if (seen.add(key)) {
                val display = PROPER_CASE_MAP[key] ?: raw
                // Steep frequency curve so top 100 words always dominate
                val score = when {
                    idx < 25 -> 920 - idx * 4
                    idx < 100 -> 820 - (idx - 25) * 2
                    idx < 300 -> 670 - (idx - 100)
                    else -> 470 - ((idx - 300) * 320 / (engSize - 300).coerceAtLeast(1))
                }
                list.add(DictEntry(display, score, isBanglish = false))
            }
        }
        BANGLISH_WORDS.forEachIndexed { idx, raw ->
            val key = raw.lowercase()
            if (seen.add(key)) {
                val display = PROPER_CASE_MAP[key] ?: raw
                val score = 560 - (idx * 260 / BANGLISH_WORDS.size.coerceAtLeast(1))
                list.add(DictEntry(display, score, isBanglish = true))
            }
        }
        list
    }

    // Fast next-word prediction table (lowercase previous word -> ordered list of likely next words)
    private val NEXT_WORD_MAP: Map<String, List<String>> = mapOf(
        "i" to listOf("am", "will", "have", "want", "need", "think", "know", "love", "can", "don't"),
        "i'm" to listOf("going", "sorry", "happy", "not", "good", "busy", "here", "ready", "coming", "tired"),
        "i've" to listOf("been", "already", "got", "seen", "done", "sent"),
        "i'll" to listOf("be", "call", "send", "do", "check", "come", "let"),
        "you" to listOf("are", "can", "have", "want", "know", "need", "will", "too", "doing"),
        "you're" to listOf("welcome", "right", "great", "amazing", "so", "doing"),
        "we" to listOf("are", "can", "will", "have", "need", "should", "all"),
        "they" to listOf("are", "will", "have", "can", "were", "said"),
        "he" to listOf("is", "was", "will", "has", "can", "said"),
        "she" to listOf("is", "was", "will", "has", "can", "said"),
        "it" to listOf("is", "was", "will", "works", "looks", "sounds", "seems"),
        "it's" to listOf("okay", "good", "fine", "great", "not", "time", "raining"),
        "that" to listOf("is", "was", "would", "sounds", "looks", "means"),
        "that's" to listOf("great", "good", "nice", "true", "right", "awesome", "fine"),
        "this" isNext listOf("is", "was", "will", "one", "morning", "week", "app"),
        "there" to listOf("is", "are", "was", "will"),
        "how" to listOf("are", "is", "do", "about", "much", "many", "to", "was"),
        "what" to listOf("is", "are", "do", "about", "time", "happened", "a", "to"),
        "what's" to listOf("up", "your", "the", "going", "happening", "wrong"),
        "where" to listOf("are", "is", "do", "did", "can", "you"),
        "when" to listOf("are", "is", "will", "do", "did", "you"),
        "why" to listOf("are", "is", "do", "did", "not", "don't"),
        "who" to listOf("is", "are", "was", "did", "can"),
        "are" to listOf("you", "we", "they", "going", "ready", "free", "okay"),
        "is" to listOf("it", "that", "this", "there", "he", "she", "not", "good"),
        "was" to listOf("a", "the", "not", "so", "very", "great", "good"),
        "am" to listOf("good", "fine", "okay", "here", "going", "coming", "sorry", "ready"),
        "do" to listOf("you", "not", "it", "this", "that", "we"),
        "don't" to listOf("know", "worry", "want", "think", "have", "forget", "mind"),
        "did" to listOf("you", "not", "it", "they", "he", "she"),
        "can" to listOf("you", "I", "we", "help", "do", "send", "call"),
        "can't" to listOf("wait", "believe", "find", "do", "make", "stop"),
        "will" to listOf("be", "you", "call", "send", "come", "go", "do"),
        "would" to listOf("you", "be", "like", "love", "prefer"),
        "could" to listOf("you", "be", "not", "we", "I"),
        "should" to listOf("be", "I", "we", "do", "go"),
        "have" to listOf("a", "you", "to", "not", "been", "any", "fun"),
        "has" to listOf("been", "a", "to", "not"),
        "want" to listOf("to", "a", "some", "you", "it", "this"),
        "need" to listOf("to", "a", "help", "some", "you", "more"),
        "going" to listOf("to", "home", "out", "now", "back", "on"),
        "come" to listOf("here", "back", "on", "with", "to", "home"),
        "go" to listOf("to", "home", "back", "out", "ahead", "now"),
        "call" to listOf("me", "you", "him", "her", "back", "later"),
        "send" to listOf("me", "it", "the", "a", "that", "your"),
        "let" to listOf("me", "us", "it", "them", "you"),
        "let's" to listOf("go", "do", "meet", "talk", "see", "start"),
        "good" to listOf("morning", "night", "afternoon", "evening", "job", "luck", "idea", "news"),
        "happy" to listOf("birthday", "new", "Eid", "to", "anniversary"),
        "thank" to listOf("you", "God", "so", "very"),
        "thanks" to listOf("a", "for", "so", "bro", "much"),
        "thankyou" to listOf("so", "very", "much"),
        "please" to listOf("send", "help", "check", "call", "let", "tell", "wait", "share"),
        "sorry" to listOf("for", "to", "I", "bro", "about", "that"),
        "see" to listOf("you", "soon", "later", "tomorrow", "what"),
        "my" to listOf("name", "phone", "friend", "brother", "home", "love", "life"),
        "your" to listOf("name", "phone", "number", "home", "help", "time", "message"),
        "the" to listOf("best", "same", "first", "next", "new", "app", "time", "day"),
        "very" to listOf("good", "nice", "much", "happy", "well", "important", "fast"),
        "so" to listOf("much", "good", "nice", "happy", "sorry", "many", "fast"),
        "too" to listOf("much", "late", "good", "bad", "many", "busy"),
        "no" to listOf("problem", "worries", "thanks", "way", "need", "one"),
        "yes" to listOf("I", "please", "sure", "of", "sir", "bro"),
        "okay" to listOf("bro", "I", "thanks", "good", "see", "done"),
        "ok" to listOf("bro", "thanks", "good", "fine", "done", "see"),
        "hello" to listOf("everyone", "brother", "friend", "how", "there", "sir"),
        "hi" to listOf("there", "bro", "everyone", "how", "friend"),
        "hey" to listOf("there", "bro", "how", "what's", "friend"),
        "in" to listOf("the", "a", "my", "this", "Dhaka", "Bangladesh", "time"),
        "on" to listOf("the", "my", "time", "your", "this", "Monday"),
        "at" to listOf("the", "home", "work", "night", "all", "least"),
        "for" to listOf("you", "me", "the", "a", "your", "this", "all"),
        "with" to listOf("you", "me", "my", "the", "us", "them"),
        "to" to listOf("be", "do", "go", "get", "see", "make", "you", "me"),
        "assalamu" to listOf("alaikum"),
        "waalaikum" to listOf("assalam"),
        "eid" to listOf("mubarak", "mobarak"),
        "khoda" to listOf("hafez"),
        "ami" to listOf("ekhon", "bhalo", "valo", "bari", "kaj", "jabo", "parbo", "jani"),
        "tumi" to listOf("kemon", "kothay", "ki", "ekhon", "koro", "asbe"),
        "apni" to listOf("kemon", "kothay", "ki", "ekhon", "achen"),
        "kemon" to listOf("acho", "aso", "achen", "asen", "lagche"),
        "bhalo" to listOf("achi", "asi", "lagche", "hobe", "manush", "thako"),
        "valo" to listOf("achi", "asi", "lagche", "hobe", "thako"),
        "thik" to listOf("ase", "ache", "moto", "korbo", "koro", "hobe"),
        "ki" to listOf("koro", "korcho", "obostha", "khabar", "hobe", "kotha", "dorkar"),
        "kothay" to listOf("aso", "acho", "jaccho", "tumi", "ekhon"),
        "amar" to listOf("nam", "bari", "phone", "sathe", "kache", "lagbe", "mon"),
        "tomar" to listOf("nam", "bari", "phone", "sathe", "kache", "lagbe"),
        "apnar" to listOf("nam", "bari", "phone", "sathe", "kache"),
        "kaj" to listOf("korchi", "sesh", "ase", "nai", "korte"),
        "khub" to listOf("bhalo", "valo", "sundor", "darun", "kharap", "dorkar"),
        "ekhon" to listOf("bari", "office", "kaj", "kothay", "ami", "na"),
        "shuvo" to listOf("sokal", "raat", "bikal", "jonmodin")
    )

    private infix fun String.isNext(words: List<String>): Pair<String, List<String>> = this to words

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
                val lower = k.lowercase()
                val count = obj.optInt(k, 1).coerceAtLeast(1)
                val existing = userFreqCache[lower]
                if (existing == null) {
                    userFreqCache[lower] = LearnedEntry(k, count)
                } else {
                    userFreqCache[lower] = LearnedEntry(existing.display, existing.count + count)
                }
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
        val lower = cleaned.lowercase()
        val existing = userFreqCache[lower]
        val canonical = PROPER_CASE_MAP[lower] ?: existing?.display ?: cleaned
        userFreqCache[lower] = LearnedEntry(canonical, (existing?.count ?: 0) + 1)

        if (userFreqCache.size > MAX_USER_WORDS) {
            val minEntry = userFreqCache.entries.minByOrNull { it.value.count }
            if (minEntry != null) {
                userFreqCache.remove(minEntry.key)
            }
        }
        val obj = JSONObject()
        userFreqCache.forEach { (_, entry) -> obj.put(entry.display, entry.count) }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER_WORDS, obj.toString())
            .apply()
    }

    /**
     * Returns up to [limit] ranked suggestions for the current word prefix and optional previous word.
     * Priority order:
     *  1. Exact / contraction / shortcut match
     *  2. User-learned words matching prefix
     *  3. Frequency-ranked English & Banglish prefix matches
     *  4. Typo / fuzzy matches (edit distance <= 1 or adjacent transposition) when prefix >= 3 chars
     * When [prefix] is empty, returns context-aware next-word predictions if [previousWord] is known.
     */
    fun getSuggestions(
        context: Context,
        prefix: String,
        limit: Int = 18,
        previousWord: String = ""
    ): List<String> {
        ensureLoaded(context)
        val trimmed = prefix.trim()
        if (trimmed.isEmpty()) {
            val prevKey = previousWord.trim().lowercase()
            val nextPredicted = if (prevKey.isNotEmpty()) {
                NEXT_WORD_MAP[prevKey].orEmpty()
            } else {
                emptyList()
            }
            val learnedTop = userFreqCache.values
                .sortedByDescending { it.count }
                .map { it.display }
                .take(6)
            return (nextPredicted + DEFAULT_STARTERS + learnedTop)
                .distinctBy { it.lowercase() }
                .take(limit)
        }

        val lower = trimmed.lowercase()
        val isAllCaps = trimmed.length >= 2 && trimmed.all { !it.isLetter() || it.isUpperCase() }
        val isTitleCase = !isAllCaps && trimmed.first().isUpperCase()

        val scores = linkedMapOf<String, Int>()
        val displayMap = linkedMapOf<String, String>()

        fun addCandidate(rawDisplay: String, score: Int) {
            val key = rawDisplay.lowercase()
            val formatted = formatCase(rawDisplay, key, isAllCaps, isTitleCase)
            val prev = scores[key]
            if (prev == null || score > prev) {
                scores[key] = score
                displayMap[key] = formatted
            }
        }

        // 1. Contractions & high-confidence typo/shorthand shortcuts
        SHORTCUT_CORRECTIONS[lower]?.forEachIndexed { idx, replacement ->
            val bonus = if (idx == 0) 2200 else 1900 - idx * 80
            addCandidate(replacement, bonus)
        }

        // 2. User-learned words matching prefix
        for ((key, entry) in userFreqCache) {
            if (key.startsWith(lower)) {
                val exactBoost = if (key == lower) 300 else 0
                val score = 1400 + exactBoost + (entry.count.coerceAtMost(50) * 12) - (key.length - lower.length) * 3
                addCandidate(entry.display, score)
            }
        }

        // 3. Curated frequency-ranked dictionary prefix matches
        for (entry in DICTIONARY) {
            val key = entry.display.lowercase()
            if (key.startsWith(lower)) {
                val exactBonus = if (key == lower) 420 else 0
                val lenPenalty = (key.length - lower.length).coerceAtMost(14) * 12
                val score = entry.baseScore + exactBonus - lenPenalty
                addCandidate(entry.display, score)
            }
        }

        // 4. Fuzzy typo correction (Damerau-Levenshtein distance == 1) when typing >= 3 chars
        // Runs fast on our compact curated dictionary (~700 entries) in < 1 ms
        if (lower.length >= 3) {
            val needMore = scores.size < 6 || lower.length >= 4
            if (needMore) {
                for (entry in DICTIONARY) {
                    val key = entry.display.lowercase()
                    if (key == lower || key.startsWith(lower)) continue
                    if (kotlin.math.abs(key.length - lower.length) > 1) continue
                    // First letter matches or is transposed with second letter
                    val plausibleStart = key[0] == lower[0] ||
                        (key.length >= 2 && lower.length >= 2 && key[0] == lower[1] && key[1] == lower[0])
                    if (!plausibleStart && lower.length < 4) continue
                    if (isWithinOneEdit(lower, key)) {
                        val fuzzyScore = entry.baseScore - 180
                        if (fuzzyScore > 120) {
                            addCandidate(entry.display, fuzzyScore)
                        }
                    }
                }
            }
        }

        val ranked = scores.entries
            .sortedByDescending { it.value }
            .mapNotNull { displayMap[it.key] }
            .toMutableList()

        // Ensure the user's literal word is always reachable (top-3 slot) if not already present
        if (ranked.none { it.equals(trimmed, ignoreCase = true) }) {
            if (ranked.size >= 2) {
                ranked.add(1, trimmed)
            } else {
                ranked.add(0, trimmed)
            }
        }

        return ranked.take(limit)
    }

    private fun formatCase(
        rawDisplay: String,
        lowerKey: String,
        isAllCaps: Boolean,
        isTitleCase: Boolean
    ): String {
        if (isAllCaps) return rawDisplay.uppercase()
        val proper = PROPER_CASE_MAP[lowerKey]
        if (proper != null) return proper
        if (isTitleCase && rawDisplay.isNotEmpty() && rawDisplay[0].isLowerCase()) {
            return rawDisplay.replaceFirstChar { it.uppercase() }
        }
        return rawDisplay
    }

    /**
     * Returns true if strings [a] and [b] differ by at most 1 edit:
     * single substitution, single insertion, single deletion, or single adjacent transposition.
     */
    private fun isWithinOneEdit(a: String, b: String): Boolean {
        val lenA = a.length
        val lenB = b.length
        if (kotlin.math.abs(lenA - lenB) > 1) return false

        if (lenA == lenB) {
            var diffs = 0
            var firstDiff = -1
            var secondDiff = -1
            for (i in 0 until lenA) {
                if (a[i] != b[i]) {
                    diffs++
                    if (diffs == 1) firstDiff = i
                    else if (diffs == 2) secondDiff = i
                    else return false
                }
            }
            if (diffs <= 1) return true
            // Adjacent transposition (e.g., "teh" vs "the", "frined" vs "friend")
            return secondDiff == firstDiff + 1 &&
                a[firstDiff] == b[secondDiff] &&
                a[secondDiff] == b[firstDiff]
        }

        // Insertion / deletion (len differs by exactly 1)
        val shorter = if (lenA < lenB) a else b
        val longer = if (lenA < lenB) b else a
        var i = 0
        var j = 0
        var skipped = false
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else if (!skipped) {
                skipped = true
                j++
            } else {
                return false
            }
        }
        return true
    }
}
