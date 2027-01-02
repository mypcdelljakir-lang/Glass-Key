package com.example.keyboard

import android.view.inputmethod.EditorInfo

/**
 * Keyboard UI modes supported by the programmatic view hierarchy.
 */
enum class KeyboardMode {
    QWERTY,
    SYMBOLS_PRIMARY,
    SYMBOLS_SECONDARY,
    EMOJI_PANEL,
    CLIPBOARD_PANEL,
    CURSOR_PAD,
    NUMPAD,
    MORE_TOOLS
}

/**
 * Shift key states for alphabetic layouts.
 */
enum class ShiftState {
    OFF,
    SHIFTED,
    CAPS_LOCK
}

/**
 * Active typing language toggled by swiping the ?123 / ABC key.
 */
enum class InputLanguage(val id: String, val spaceLabel: String, val shortBadge: String) {
    ENGLISH("en", "English", "EN"),
    BANGLISH("bn_phonetic", "বাং • Banglish", "বাং");

    companion object {
        fun fromId(id: String?): InputLanguage =
            entries.firstOrNull { it.id == id } ?: ENGLISH
    }
}

/**
 * Toolbar action types mapped directly to the top utility strip icons.
 */
enum class ToolbarAction {
    LANGUAGE_BADGE,
    CURSOR_CONTROL,
    EMOJI_PICKER,
    THEME_PALETTE,
    CLIPBOARD,
    NUMPAD,
    SETTINGS,
    MORE_TOOLS,
    TRANSLATE,
    VOICE_INPUT
}

/**
 * Normalized IME action types derived from EditorInfo.imeOptions.
 */
enum class ImeActionType {
    ENTER,
    DONE,
    GO,
    NEXT,
    SEARCH,
    SEND;

    companion object {
        fun fromEditorInfo(info: EditorInfo?): ImeActionType {
            if (info == null) return ENTER
            if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
                return ENTER
            }
            return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_SEARCH -> SEARCH
                EditorInfo.IME_ACTION_SEND -> SEND
                EditorInfo.IME_ACTION_NEXT -> NEXT
                EditorInfo.IME_ACTION_GO -> GO
                EditorInfo.IME_ACTION_DONE -> DONE
                else -> ENTER
            }
        }
    }
}

/**
 * Callback interface decoupling the programmatic keyboard UI from InputMethodService
 * so the exact same View hierarchy can run both inside the OS IME and in an in-app preview.
 */
interface GlassKeyboardListener {
    fun onTextInput(text: String)
    fun onBackspace()
    fun onEnterAction()
    fun onSpace()
    fun onCursorMove(deltaX: Int, deltaY: Int = 0)
    fun onSelectAll()
    fun onCopy()
    fun onCut() {}
    fun onPaste()
    fun onUndo() {}
    fun onRedo() {}
    fun onSelectWord() {}
    fun onEditPadCursorMove(deltaX: Int, deltaY: Int, extendSelection: Boolean) {
        onCursorMove(deltaX, deltaY)
    }
    fun onEditPadWordMove(forward: Boolean, extendSelection: Boolean) {
        onCursorMove(if (forward) 1 else -1, 0)
    }
    fun onEditPadLineBoundary(toEnd: Boolean, extendSelection: Boolean) {}
    fun onSuggestionSelected(word: String, replaceLength: Int) {
        repeat(replaceLength) { onBackspace() }
        onTextInput("$word ")
    }
    fun onDeleteCurrentWord(replaceLength: Int) {
        repeat(replaceLength) { onBackspace() }
    }
    fun onThemeCycle(newPalette: GlassThemePalette)
    fun onOpenSettings()
    fun onOpenClipboardManager() {}
    fun onVoiceInputRequested()
    fun onLanguageSwitchRequested()
    fun onLanguageModeChanged(language: InputLanguage) {}
    fun onTrimSpaceBeforeComma() {}
    fun getClipboardPreviewItems(): List<String>
    fun getActiveSelectionText(): String = ""
    fun getActiveBoxText(): String = ""
}

data class EmojiCategory(
    val icon: String,
    val label: String,
    val emojis: List<String>
)

/**
 * Immutable layout definitions for key rows, subtle top-right corner hints,
 * long-press alternate symbol suggestions, and emoji categories.
 */
object KeyboardLayoutDefinitions {
    val QUICK_EMOJIS = listOf("👍", "😂", "😘", "😊", "😄", "❤️", "😍", "🙁", "😎")

    val NUMBER_ROW = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

    val QWERTY_ROW_1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
    val QWERTY_ROW_2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
    val QWERTY_ROW_3 = listOf("z", "x", "c", "v", "b", "n", "m")

    // Rich primary symbol page (?123)
    val SYMBOLS_1_ROW_1 = listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/")
    val SYMBOLS_1_ROW_2 = listOf("*", "\"", "'", ":", ";", "!", "?", "~", "`")
    val SYMBOLS_1_ROW_3 = listOf("%", "=", "\\", "|", "[", "]", "{", "}")

    // Rich secondary symbol page (=\<) inspired by reference screenshots
    val SYMBOLS_2_ROW_1 = listOf("•", "√", "π", "÷", "×", "∞", "✓", "★", "→", "¶")
    val SYMBOLS_2_ROW_2 = listOf("£", "¢", "€", "¥", "^", "°", "≠", "≤", "≥")
    val SYMBOLS_2_ROW_3 = listOf("©", "®", "™", "§", "Δ", "±", "<", ">")

    /**
     * Subtle corner hint shown at the top-right of each key.
     * Matches the first quick shortcut symbol revealed on long press.
     */
    val KEY_HINTS: Map<String, String> = mapOf(
        // Number row hints
        "1" to "¹", "2" to "²", "3" to "³", "4" to "⁴", "5" to "⁵",
        "6" to "⁶", "7" to "⁷", "8" to "⁸", "9" to "⁹", "0" to "⁰",
        // QWERTY Row 1 hints
        "q" to "~", "w" to "%", "e" to "_", "r" to ";", "t" to "<",
        "y" to ">", "u" to "+", "i" to "=", "o" to "[", "p" to "]",
        // QWERTY Row 2 hints
        "a" to "@", "s" to "#", "d" to "&", "f" to "*", "g" to "-",
        "h" to "!", "j" to "?", "k" to "(", "l" to ")",
        // QWERTY Row 3 hints (X, C, V reserved cleanly for Cut / Copy / Paste)
        "z" to "\"", "b" to "\\",
        "n" to "^", "m" to "$",
        // Bottom row punctuation hints
        "," to "'", "." to "…",
        // Symbol key hints
        "$" to "৳", "=" to "≠", "\"" to "″", "'" to "′",
        "!" to "¡", "?" to "¿", "*" to "★", "+" to "±",
        "-" to "—", "(" to "‹", ")" to "›", "%" to "‰",
        "/" to "÷", "&" to "§", "•" to "·", "√" to "✓",
        "π" to "Π", "^" to "→", "°" to "℃", "✓" to "✔",
        "★" to "☆", "→" to "←", "×" to "·", "÷" to "¼",
        "©" to "®", "≤" to "«", "≥" to "»", "{" to "⟨",
        "}" to "⟩", "[" to "«", "]" to "»", "~" to "≈"
    )

    /**
     * Long-press alternate symbol lists displayed in the fluffy suggestion popup box.
     * The first item matches the key's top-right hint so shortcuts feel intuitive.
     */
    val KEY_ALTERNATES: Map<String, List<String>> = mapOf(
        // Numbers -> superscripts & fractions
        "1" to listOf("¹", "½", "⅓", "¼", "⅛"),
        "2" to listOf("²", "⅔", "⅖", "″"),
        "3" to listOf("³", "¾", "⅜"),
        "4" to listOf("⁴", "⅘"),
        "5" to listOf("⁵", "⅝"),
        "6" to listOf("⁶", "⅚"),
        "7" to listOf("⁷", "⅞"),
        "8" to listOf("⁸", "∞"),
        "9" to listOf("⁹", "‹", "«"),
        "0" to listOf("⁰", "∅", "°", "›", "»"),
        // QWERTY Row 1
        "q" to listOf("~", "`", "≈", "§"),
        "w" to listOf("%", "‰", "℃", "℉"),
        "e" to listOf("_", "é", "è", "ê", "ë", "€"),
        "r" to listOf(";", "®", "₹", "₽"),
        "t" to listOf("<", "«", "™", "†"),
        "y" to listOf(">", "»", "¥", "ý"),
        "u" to listOf("+", "±", "ú", "ù", "û", "ü"),
        "i" to listOf("=", "≠", "≈", "í", "ì", "î", "ï"),
        "o" to listOf("[", "{", "ó", "ò", "ô", "ö", "ø"),
        "p" to listOf("]", "}", "π", "¶"),
        // QWERTY Row 2
        "a" to listOf("@", "á", "à", "â", "ä", "ã", "å", "æ"),
        "s" to listOf("#", "§", "ß", "š", "$"),
        "d" to listOf("&", "°", "†", "‡"),
        "f" to listOf("*", "×", "·", "•"),
        "g" to listOf("-", "–", "—", "±"),
        "h" to listOf("!", "¡", "♥", "❤"),
        "j" to listOf("?", "¿", "…", "⁉"),
        "k" to listOf("(", "[", "{", "‹", "«"),
        "l" to listOf(")", "]", "}", "›", "»", "£"),
        // QWERTY Row 3 (x, c, v have no character alternates — long press performs Cut, Copy, Paste)
        "z" to listOf("\"", "“", "”", "„", "″", "«", "»"),
        "b" to listOf("\\", "|", "•", "·"),
        "n" to listOf("^", "ñ", "ń", "№"),
        "m" to listOf("$", "৳", "€", "£", "¥", "₹", "µ"),
        // Bottom punctuation
        "," to listOf("'", "\"", "“", "”", ";", ":", "—"),
        "." to listOf("…", "!", "?", ",", ":", ";", "·", "•", "'"),
        // Primary & Secondary Symbols
        "@" to listOf("©", "®", "™", "℠"),
        "#" to listOf("№", "§", "¶"),
        "$" to listOf("৳", "€", "£", "¥", "₹", "¢", "₩"),
        "_" to listOf("–", "—", "―", "−"),
        "&" to listOf("§", "¶", "†", "‡"),
        "-" to listOf("–", "—", "−", "±"),
        "+" to listOf("±", "⊕", "∞", "∑"),
        "(" to listOf("‹", "«", "[", "{"),
        ")" to listOf("›", "»", "]", "}"),
        "/" to listOf("÷", "\\", "|", "∕"),
        "*" to listOf("★", "☆", "✪", "✦", "×", "•"),
        "\"" to listOf("″", "“", "”", "„", "«", "»"),
        "'" to listOf("′", "‘", "’", "‚", "`"),
        ":" to listOf("∶", "∷", "…"),
        ";" to listOf("؛", "…", ":"),
        "!" to listOf("¡", "‼", "⁉", "❕"),
        "?" to listOf("¿", "⁈", "⁉", "❔"),
        "~" to listOf("≈", "≃", "≅", "∼"),
        "`" to listOf("′", "″", "‴"),
        "%" to listOf("‰", "‱", "¼", "½", "¾"),
        "=" to listOf("≠", "≈", "≡", "≤", "≥", "±"),
        "\\" to listOf("/", "|", "¦"),
        "|" to listOf("¦", "‖", "∣"),
        "[" to listOf("«", "‹", "{", "⟨"),
        "]" to listOf("»", "›", "}", "⟩"),
        "{" to listOf("⟨", "[", "("),
        "}" to listOf("⟩", "]", ")"),
        "•" to listOf("·", "◦", "▪", "▸", "◆", "●"),
        "√" to listOf("∛", "∜", "✓", "✔"),
        "π" to listOf("Π", "Ω", "α", "β", "θ", "λ", "Δ"),
        "÷" to listOf("¼", "½", "¾", "⅓", "⅔"),
        "×" to listOf("·", "⊗", "✕", "✗"),
        "∞" to listOf("∝", "∑", "∏", "∫"),
        "✓" to listOf("✔", "☑", "✗", "✘"),
        "★" to listOf("☆", "✪", "✦", "✧", "✩"),
        "→" to listOf("←", "↑", "↓", "↔", "⇒", "⇐", "➜", "➤"),
        "¶" to listOf("§", "†", "‡"),
        "£" to listOf("€", "¥", "₹", "৳", "$"),
        "¢" to listOf("€", "£", "¥", "₹", "৳"),
        "€" to listOf("£", "¥", "₹", "৳", "$"),
        "¥" to listOf("€", "£", "₹", "৳", "$"),
        "^" to listOf("→", "←", "↑", "↓", "▲", "▼"),
        "°" to listOf("℃", "℉", "′", "″", "‰"),
        "≠" to listOf("≈", "≡", "≤", "≥"),
        "≤" to listOf("«", "‹", "≪", "<"),
        "≥" to listOf("»", "›", "≫", ">"),
        "©" to listOf("®", "™", "℠"),
        "®" to listOf("©", "™", "℠"),
        "™" to listOf("®", "©", "℠"),
        "§" to listOf("¶", "†", "‡"),
        "Δ" to listOf("α", "β", "γ", "θ", "λ", "Σ", "Ω"),
        "±" to listOf("∓", "+", "−"),
        "<" to listOf("≤", "«", "‹", "⟨"),
        ">" to listOf("≥", "»", "›", "⟩")
    )

    fun hintFor(key: String): String? = KEY_HINTS[key.lowercase()]

    fun alternatesFor(key: String): List<String> = KEY_ALTERNATES[key.lowercase()].orEmpty()

    val EMOJI_CATEGORIES = listOf(
        EmojiCategory(
            icon = "😀",
            label = "Smileys & People",
            emojis = listOf(
                "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂",
                "🙃", "🫠", "😉", "😊", "😇", "🥰", "😍", "🤩", "😘",
                "😗", "☺️", "😚", "😙", "🥲", "😋", "😛", "😜", "🤪",
                "😝", "🤑", "🤗", "🤭", "🫢", "🫣", "🤫", "🤔", "🫡",
                "🤐", "🤨", "😐", "😑", "😶", "😏", "😒", "🙄", "😬",
                "🤥", "😌", "😔", "😪", "🤤", "😴", "😷", "🤒", "🤕",
                "🤢", "🤮", "🤧", "🥵", "🥶", "🥴", "😵", "🤯", "🤠",
                "🥳", "🥸", "😎", "🤓", "🧐", "😕", "🫤", "😟", "🙁",
                "😮", "😯", "😲", "😳", "🥺", "🥹", "😦", "😧", "😨",
                "😰", "😥", "😢", "😭", "😱", "😖", "😣", "😞", "😓",
                "😩", "😫", "🥱", "😤", "😡", "😠", "🤬", "😈", "👿",
                "💀", "☠️", "💩", "🤡", "👹", "👺", "👻", "👽", "🤖",
                "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎",
                "💔", "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝",
                "👍", "👎", "👏", "🙌", "👐", "🤲", "🤝", "🙏", "✌️",
                "🤞", "🤟", "🤘", "👌", "🤌", "🤏", "👈", "👉", "👆",
                "👇", "☝️", "✋", "🤚", "🖐️", "👋", "💪", "🫶", "🫡"
            )
        ),
        EmojiCategory(
            icon = "✿",
            label = "Animals & Nature",
            emojis = listOf(
                "🐵", "🐒", "🦍", "🦧", "🐶", "🐕", "🦮", "🐩", "🐺",
                "🦊", "🦝", "🐱", "🐈", "🦁", "🐯", "🐅", "🐆", "🐴",
                "🐎", "🦄", "🦓", "🦌", "🦬", "🐮", "🐂", "🐃", "🐄",
                "🐷", "🐖", "🐗", "🐽", "🐏", "🐑", "🐐", "🐪", "🐫",
                "🦙", "🦒", "🐘", "🦣", "🦏", "🦛", "🐭", "🐁", "🐀",
                "🐹", "🐰", "🐇", "🐿️", "🦫", "🦔", "🦇", "🐻", "🐻‍❄️",
                "🐨", "🐼", "🦥", "🦦", "🦨", "🦘", "🦡", "🐾", "🦃",
                "🐔", "🐓", "🐣", "🐤", "🐥", "🐦", "🐧", "🕊️", "🦅",
                "🦆", "🦢", "🦉", "🦤", "🦩", "🦚", "🦜", "🐸", "🐊",
                "🐢", "🦎", "🐍", "🐲", "🐉", "🦕", "🦖", "🐳", "🐋",
                "🐬", "🦭", "🐟", "🐠", "🐡", "🦈", "🐙", "🐚", "🐌",
                "🦋", "🐛", "🐜", "🐝", "🪲", "🐞", "🦗", "🕷️", "🕸️",
                "🌸", "🌺", "🌻", "🌹", "🥀", "🌷", "🌼", "💐", "🌱",
                "🌿", "☘️", "🍀", "🍁", "🍂", "🍃", "🌵", "🌴", "🌲"
            )
        ),
        EmojiCategory(
            icon = "🎂",
            label = "Food & Drink",
            emojis = listOf(
                "🍇", "🍈", "🍉", "🍊", "🍋", "🍌", "🍍", "🥭", "🍎",
                "🍏", "🍐", "🍑", "🍒", "🍓", "🫐", "🥝", "🍅", "🫒",
                "🥥", "🥑", "🍆", "🥔", "🥕", "🌽", "🌶️", "🥒", "🥬",
                "🥦", "🧄", "🧅", "🍄", "🥜", "🌰", "🍞", "🥐", "🥖",
                "🫓", "🥨", "🥯", "🥞", "🧇", "🧀", "🍖", "🍗", "🥩",
                "🥓", "🍔", "🍟", "🍕", "🌭", "🥪", "🌮", "🌯", "🥚",
                "🍳", "🥘", "🍲", "🥣", "🥗", "🍿", "🧂", "🥫", "🍱",
                "🍚", "🍛", "🍜", "🍝", "🍠", "🍣", "🍤", "🍥", "🥟",
                "🍦", "🍧", "🍨", "🍩", "🍪", "🎂", "🍰", "🧁", "🥧",
                "🍫", "🍬", "🍭", "🍮", "🍯", "☕", "🍵", "🧃", "🥤",
                "🧋", "🥛", "🍺", "🍻", "🥂", "🍷", "🥃", "🍸", "🍹"
            )
        ),
        EmojiCategory(
            icon = "🏀",
            label = "Activities",
            emojis = listOf(
                "⚽", "🏀", "🏈", "⚾", "🥎", "🎾", "🏐", "🏉", "🥏",
                "🎱", "🪀", "🏓", "🏸", "🏒", "🏑", "🥍", "🏏", "🪃",
                "🥅", "⛳", "🪁", "🏹", "🎣", "🤿", "🥊", "🥋", "🎽",
                "🛹", "🛼", "🛷", "⛸️", "🥌", "🎿", "⛷️", "🏂", "🪂",
                "🏋️", "🤼", "🤸", "⛹️", "🤺", "🤾", "🏌️", "🧘", "🏆",
                "🥇", "🥈", "🥉", "🏅", "🎖️", "🏵️", "🎗️", "🎫", "🎟️",
                "🎪", "🤹", "🎭", "🎨", "🎬", "🎤", "🎧", "🎼", "🎹",
                "🥁", "🎷", "🎺", "🎸", "🪕", "🎻", "🎲", "♟️", "🎯",
                "🎳", "🎮", "🎰", "🧩", "🎉", "🎊", "🎈", "🎁", "🎀"
            )
        ),
        EmojiCategory(
            icon = "🚗",
            label = "Travel & Places",
            emojis = listOf(
                "🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚓", "🚑", "🚒",
                "🚐", "🛻", "🚚", "🚛", "🚜", "🏍️", "🛵", "🚲", "🛴",
                "🚨", "🚔", "🚍", "🚘", "🚖", "🚡", "🚠", "🚟", "🚃",
                "🚋", "🚞", "🚝", "🚄", "🚅", "🚈", "🚂", "🚆", "🚇",
                "🚊", "🚉", "✈️", "🛫", "🛬", "🛩️", "🚀", "🛸", "🚁",
                "🛶", "⛵", "🚤", "🛥️", "🛳️", "⛴️", "🚢", "⚓", "⛽",
                "🚧", "🚦", "🚥", "🗺️", "🗿", "🗽", "🗼", "🏰", "🏯",
                "🏟️", "🎡", "🎢", "🎠", "⛲", "⛱️", "🏖️", "🏝️", "🏜️",
                "🌋", "⛰️", "🏔️", "🗻", "🏕️", "🏠", "🏡", "🏢", "🏥",
                "🏦", "🏨", "🏩", "🏪", "🏫", "🏬", "🏭", "⛪", "🕌",
                "🛕", "🕋", "🌙", "⭐", "🌟", "☀️", "⛅", "🌧️", "⚡", "🌈"
            )
        ),
        EmojiCategory(
            icon = "👑",
            label = "Objects",
            emojis = listOf(
                "⌚", "📱", "📲", "💻", "⌨️", "🖥️", "🖨️", "🖱️", "🖲️",
                "💾", "💿", "📀", "📷", "📸", "📹", "🎥", "📞", "☎️",
                "📺", "📻", "🎙️", "⏰", "⏱️", "⏲️", "⏳", "📡", "🔋",
                "🔌", "💡", "🔦", "🕯️", "💸", "💵", "💴", "💶", "💷",
                "🪙", "💰", "💳", "💎", "⚖️", "🔧", "🔨", "⚒️", "🛠️",
                "⛏️", "🔩", "⚙️", "🔗", "⛓️", "🧰", "🧲", "🧪", "🧫",
                "🧬", "🔬", "🔭", "💉", "💊", "🩹", "🩺", "🚪", "🛏️",
                "🛋️", "🪑", "🚽", "🚿", "🛁", "🪒", "🧴", "🧹", "🧺",
                "🧻", "🧼", "🧽", "🛒", "🎁", "🎈", "🎉", "👑", "💍",
                "👓", "🕶️", "👔", "👕", "👖", "👗", "👟", "👠", "🧢",
                "🎒", "💼", "🔑", "🔒", "🔓", "📌", "📎", "✂️", "✏️", "📚"
            )
        ),
        EmojiCategory(
            icon = "▲",
            label = "Symbols",
            emojis = listOf(
                "💯", "🔥", "✨", "⭐", "🌟", "💫", "⚡", "💥", "💢",
                "💦", "💨", "🕳️", "💬", "👁️", "🗨️", "🗯️", "💭", "💤",
                "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎",
                "💔", "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝",
                "☮️", "✝️", "☪️", "🕉️", "☸️", "✡️", "🔯", "🕎", "☯️",
                "🛐", "⛎", "♈", "♉", "♊", "♋", "♌", "♍", "♎",
                "♏", "♐", "♑", "♒", "♓", "🆔", "⚛️", "☢️", "☣️",
                "📴", "📳", "✴️", "🆚", "💮", "🉐", "㊙️", "㊗️", "🈴",
                "🈵", "🈹", "🈲", "🅰️", "🅱️", "🆎", "🆘", "❌", "⭕",
                "🛑", "⛔", "📛", "🚫", "❗", "❕", "❓", "❔", "‼️",
                "⁉️", "🔅", "🔆", "⚠️", "♻️", "✅", "✳️", "❎", "🌐",
                "⬆️", "↗️", "➡️", "↘️", "⬇️", "↙️", "⬅️", "↖️", "↕️",
                "↔️", "🔄", "🔃", "🎵", "🎶", "➕", "➖", "➗", "✖️", "♾️"
            )
        ),
        EmojiCategory(
            icon = "⚑",
            label = "Flags",
            emojis = listOf(
                "🇧🇩", "🇮🇳", "🇵🇰", "🇺🇸", "🇬🇧", "🇨🇦", "🇦🇺", "🇸🇦", "🇦🇪",
                "🇶🇦", "🇰🇼", "🇴🇲", "🇧🇭", "🇲🇾", "🇸🇬", "🇯🇵", "🇰🇷", "🇨🇳",
                "🇹🇭", "🇻🇳", "🇮🇩", "🇵🇭", "🇳🇵", "🇱🇰", "🇦🇫", "🇮🇷", "🇮🇶",
                "🇹🇷", "🇪🇬", "🇲🇦", "🇿🇦", "🇳🇬", "🇰🇪", "🇧🇷", "🇦🇷", "🇲🇽",
                "🇨🇱", "🇨🇴", "🇩🇪", "🇫🇷", "🇮🇹", "🇪🇸", "🇵🇹", "🇳🇱", "🇧🇪",
                "🇨🇭", "🇦🇹", "🇸🇪", "🇳🇴", "🇩🇰", "🇫🇮", "🇵🇱", "🇷🇺", "🇺🇦",
                "🇬🇷", "🇮🇪", "🇳🇿", "🏳️", "🏴", "🏁", "🚩", "🏳️‍🌈"
            )
        )
    )
}
