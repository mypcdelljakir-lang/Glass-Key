package com.example.keyboard

import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class ClipboardAutoDelete(val id: String, val label: String, val durationMs: Long?) {
    UNTIL_CLEARED("never", "Never", null),
    ONE_HOUR("1h", "1 hr", 60L * 60L * 1000L),
    SIX_HOURS("6h", "6 hr", 6L * 60L * 60L * 1000L),
    ONE_DAY("24h", "24 hr", 24L * 60L * 60L * 1000L),
    SEVEN_DAYS("7d", "7 days", 7L * 24L * 60L * 60L * 1000L);

    fun helperText(): String = when (this) {
        UNTIL_CLEARED -> "Recent clips stay until you clear them. Pin items to protect them."
        ONE_HOUR -> "Recent clips auto-delete after 1 hour. Pin items to keep them forever."
        SIX_HOURS -> "Recent clips auto-delete after 6 hours. Pin items to keep them forever."
        ONE_DAY -> "Recent clips auto-delete after 24 hours. Pin items to keep them forever."
        SEVEN_DAYS -> "Recent clips auto-delete after 7 days. Pin items to keep them forever."
    }

    companion object {
        fun fromId(id: String?): ClipboardAutoDelete =
            entries.firstOrNull { it.id == id } ?: ONE_DAY
    }
}

enum class ClipboardMaxCopies(val id: String, val label: String, val limit: Int?) {
    MAX_25("25", "25", 25),
    MAX_50("50", "50", 50),
    MAX_100("100", "100", 100),
    MAX_200("200", "200", 200),
    UNLIMITED("unlimited", "All", null);

    companion object {
        fun fromId(id: String?): ClipboardMaxCopies =
            entries.firstOrNull { it.id == id } ?: MAX_50
    }
}

data class ClipboardItem(
    val id: String,
    val text: String,
    val timestampMs: Long,
    val isPinned: Boolean
)

data class ClipboardSettings(
    val enabled: Boolean = true,
    val autoDelete: ClipboardAutoDelete = ClipboardAutoDelete.ONE_DAY,
    val maxCopies: ClipboardMaxCopies = ClipboardMaxCopies.MAX_50,
    val pinnedFirst: Boolean = false,
    val twoColumns: Boolean = true
)

data class ClipboardImportResult(
    val addedCount: Int,
    val updatedPinnedCount: Int,
    val skippedCount: Int,
    val totalAfterImport: Int
)

/**
 * Thread-safe persistent clipboard history & settings store backed by SharedPreferences + JSON.
 * - Every item has a guaranteed unique non-empty UUID so pin/paste/delete never target the wrong card.
 * - Pinned items are ALWAYS protected from auto-delete duration and max-copies limits.
 * - Supports full-screen editing plus JSON/plain-text Export & Import.
 */
object ClipboardHistoryStore {
    private const val PREFS_NAME = "glasskey_clipboard_prefs"
    private const val KEY_ITEMS_JSON = "items_json"
    private const val KEY_ENABLED = "clip_enabled"
    private const val KEY_AUTO_DELETE = "auto_delete"
    private const val KEY_MAX_COPIES = "max_copies"
    private const val KEY_PINNED_FIRST = "pinned_first"
    private const val KEY_TWO_COLUMNS = "two_columns"
    private const val EXPORT_FORMAT_VERSION = 1

    private val lock = Any()

    fun loadSettings(context: Context): ClipboardSettings = synchronized(lock) {
        loadSettingsLocked(context.applicationContext)
    }

    private fun loadSettingsLocked(appContext: Context): ClipboardSettings {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return ClipboardSettings(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            autoDelete = ClipboardAutoDelete.fromId(prefs.getString(KEY_AUTO_DELETE, null)),
            maxCopies = ClipboardMaxCopies.fromId(prefs.getString(KEY_MAX_COPIES, null)),
            pinnedFirst = prefs.getBoolean(KEY_PINNED_FIRST, false),
            twoColumns = prefs.getBoolean(KEY_TWO_COLUMNS, true)
        )
    }

    fun saveSettings(context: Context, settings: ClipboardSettings) = synchronized(lock) {
        val appContext = context.applicationContext
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, settings.enabled)
            .putString(KEY_AUTO_DELETE, settings.autoDelete.id)
            .putString(KEY_MAX_COPIES, settings.maxCopies.id)
            .putBoolean(KEY_PINNED_FIRST, settings.pinnedFirst)
            .putBoolean(KEY_TWO_COLUMNS, settings.twoColumns)
            .apply()
        val current = readRawItemsLocked(appContext)
        pruneAndSaveLocked(appContext, current, settings)
    }

    fun loadItems(context: Context): List<ClipboardItem> = synchronized(lock) {
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val raw = readRawItemsLocked(appContext)
        val repaired = ensureUniqueIds(raw)
        val cleaned = prune(repaired.items, settings)
        if (repaired.needsPersist || cleaned.size != raw.size) {
            saveItemsLocked(appContext, cleaned)
        }
        cleaned
    }

    fun syncFromSystemClipboard(context: Context, forceCapture: Boolean = false): Boolean =
        synchronized(lock) {
            val appContext = context.applicationContext
            val settings = loadSettingsLocked(appContext)
            if (!settings.enabled && !forceCapture) return@synchronized false
            val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@synchronized false
            val clip = try {
                cm.primaryClip
            } catch (_: SecurityException) {
                null
            } ?: return@synchronized false

            var added = false
            for (i in 0 until clip.itemCount) {
                val text = try {
                    clip.getItemAt(i)?.coerceToText(appContext)?.toString()?.trim()
                } catch (_: Exception) {
                    null
                }
                if (!text.isNullOrEmpty()) {
                    if (addClipLocked(appContext, text, force = forceCapture, pinNew = false)) {
                        added = true
                    }
                }
            }
            added
        }

    fun addClip(
        context: Context,
        text: String,
        force: Boolean = false,
        pinNew: Boolean = false
    ): Boolean = synchronized(lock) {
        addClipLocked(context.applicationContext, text, force = force, pinNew = pinNew)
    }

    private fun addClipLocked(
        appContext: Context,
        text: String,
        force: Boolean,
        pinNew: Boolean
    ): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val settings = loadSettingsLocked(appContext)
        if (!settings.enabled && !force) return false

        val current = ensureUniqueIds(readRawItemsLocked(appContext)).items.toMutableList()
        val existingIdx = current.indexOfFirst { it.text == trimmed }
        if (existingIdx != -1) {
            val existing = current.removeAt(existingIdx)
            val updated = existing.copy(
                timestampMs = System.currentTimeMillis(),
                isPinned = existing.isPinned || pinNew
            )
            current.add(0, updated)
            pruneAndSaveLocked(appContext, current, settings)
            return false
        }
        current.add(
            0,
            ClipboardItem(
                id = UUID.randomUUID().toString(),
                text = trimmed,
                timestampMs = System.currentTimeMillis(),
                isPinned = pinNew
            )
        )
        pruneAndSaveLocked(appContext, current, settings)
        return true
    }

    fun togglePin(context: Context, itemId: String): Boolean? = synchronized(lock) {
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val current = ensureUniqueIds(readRawItemsLocked(appContext)).items
        var newPinnedState: Boolean? = null
        val updated = current.map { item ->
            if (item.id == itemId) {
                val toggled = !item.isPinned
                newPinnedState = toggled
                item.copy(isPinned = toggled)
            } else {
                item
            }
        }
        if (newPinnedState != null) {
            pruneAndSaveLocked(appContext, updated, settings)
        }
        newPinnedState
    }

    fun updateItemText(context: Context, itemId: String, newText: String): Boolean = synchronized(lock) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return@synchronized false
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val current = ensureUniqueIds(readRawItemsLocked(appContext)).items
        var found = false
        val updated = current.map { item ->
            if (item.id == itemId) {
                found = true
                item.copy(text = trimmed, timestampMs = System.currentTimeMillis())
            } else {
                item
            }
        }
        if (found) {
            // Deduplicate if user edited text to match an existing entry (keep the edited one)
            val deduped = updated.distinctBy { it.text }
            pruneAndSaveLocked(appContext, deduped, settings)
        }
        found
    }

    fun deleteItem(context: Context, itemId: String): Boolean = synchronized(lock) {
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val current = ensureUniqueIds(readRawItemsLocked(appContext)).items
        val updated = current.filterNot { it.id == itemId }
        val removed = updated.size != current.size
        if (removed) {
            pruneAndSaveLocked(appContext, updated, settings)
        }
        removed
    }

    fun clearUnpinned(context: Context): Int = synchronized(lock) {
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val current = ensureUniqueIds(readRawItemsLocked(appContext)).items
        val kept = current.filter { it.isPinned }
        val removed = current.size - kept.size
        pruneAndSaveLocked(appContext, kept, settings)
        removed
    }

    fun clearAll(context: Context): Int = synchronized(lock) {
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val current = ensureUniqueIds(readRawItemsLocked(appContext)).items
        val count = current.size
        pruneAndSaveLocked(appContext, emptyList(), settings)
        count
    }

    fun exportToJson(context: Context): String = synchronized(lock) {
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val items = prune(ensureUniqueIds(readRawItemsLocked(appContext)).items, settings)

        val root = JSONObject().apply {
            put("app", "GlassKey")
            put("version", EXPORT_FORMAT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put(
                "settings",
                JSONObject().apply {
                    put("enabled", settings.enabled)
                    put("autoDelete", settings.autoDelete.id)
                    put("maxCopies", settings.maxCopies.id)
                    put("pinnedFirst", settings.pinnedFirst)
                    put("twoColumns", settings.twoColumns)
                }
            )
            val arr = JSONArray()
            for (item in items) {
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("text", item.text)
                        put("ts", item.timestampMs)
                        put("pinned", item.isPinned)
                    }
                )
            }
            put("items", arr)
        }
        root.toString(2)
    }

    fun importFromText(context: Context, rawContent: String): ClipboardImportResult = synchronized(lock) {
        val appContext = context.applicationContext
        val settings = loadSettingsLocked(appContext)
        val existing = ensureUniqueIds(readRawItemsLocked(appContext)).items.toMutableList()
        val byText = linkedMapOf<String, ClipboardItem>()
        for (item in existing) {
            if (!byText.containsKey(item.text)) {
                byText[item.text] = item
            }
        }

        val incomingItems = parseIncomingClips(rawContent)
        var added = 0
        var updatedPinned = 0
        var skipped = 0

        for (inc in incomingItems) {
            val cleanText = inc.text.trim()
            if (cleanText.isEmpty()) {
                skipped++
                continue
            }
            val match = byText[cleanText]
            if (match != null) {
                if (inc.isPinned && !match.isPinned) {
                    byText[cleanText] = match.copy(isPinned = true)
                    updatedPinned++
                } else {
                    skipped++
                }
            } else {
                byText[cleanText] = ClipboardItem(
                    id = UUID.randomUUID().toString(),
                    text = cleanText,
                    timestampMs = if (inc.timestampMs > 0L) inc.timestampMs else System.currentTimeMillis(),
                    isPinned = inc.isPinned
                )
                added++
            }
        }

        val merged = byText.values.toList()
        val cleaned = prune(merged, settings)
        saveItemsLocked(appContext, cleaned)
        ClipboardImportResult(
            addedCount = added,
            updatedPinnedCount = updatedPinned,
            skippedCount = skipped,
            totalAfterImport = cleaned.size
        )
    }

    fun formatRelativeTime(timestampMs: Long): String {
        val diff = (System.currentTimeMillis() - timestampMs).coerceAtLeast(0L)
        val minutes = diff / 60_000L
        val hours = diff / 3_600_000L
        val days = diff / 86_400_000L
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "${minutes}m ago"
            hours < 24 -> "${hours}h ago"
            days < 7 -> "${days}d ago"
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestampMs))
        }
    }

    private fun parseIncomingClips(raw: String): List<ClipboardItem> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        // Try GlassKey JSON object { "items": [...] }
        if (trimmed.startsWith("{")) {
            try {
                val obj = JSONObject(trimmed)
                val arr = obj.optJSONArray("items")
                if (arr != null) {
                    return parseJsonArray(arr)
                }
            } catch (_: Exception) {
                // Fall through to array / plain-text parser
            }
        }

        // Try raw JSON array [...]
        if (trimmed.startsWith("[")) {
            try {
                val arr = JSONArray(trimmed)
                return parseJsonArray(arr)
            } catch (_: Exception) {
                // Fall through to plain-text parser
            }
        }

        // Plain-text fallback: import non-empty lines as separate clips
        return trimmed.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map {
                ClipboardItem(
                    id = UUID.randomUUID().toString(),
                    text = it,
                    timestampMs = System.currentTimeMillis(),
                    isPinned = false
                )
            }
    }

    private fun parseJsonArray(array: JSONArray): List<ClipboardItem> {
        val out = mutableListOf<ClipboardItem>()
        for (i in 0 until array.length()) {
            val elem = array.opt(i)
            when (elem) {
                is JSONObject -> {
                    val text = elem.optString("text", "").trim()
                    if (text.isNotEmpty()) {
                        out.add(
                            ClipboardItem(
                                id = UUID.randomUUID().toString(),
                                text = text,
                                timestampMs = elem.optLong("ts", System.currentTimeMillis()),
                                isPinned = elem.optBoolean("pinned", false)
                            )
                        )
                    }
                }
                is String -> {
                    val text = elem.trim()
                    if (text.isNotEmpty()) {
                        out.add(
                            ClipboardItem(
                                id = UUID.randomUUID().toString(),
                                text = text,
                                timestampMs = System.currentTimeMillis(),
                                isPinned = false
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private data class UniqueIdResult(val items: List<ClipboardItem>, val needsPersist: Boolean)

    private fun ensureUniqueIds(items: List<ClipboardItem>): UniqueIdResult {
        val seenIds = hashSetOf<String>()
        val seenTexts = hashSetOf<String>()
        var changed = false
        val out = mutableListOf<ClipboardItem>()
        for (item in items) {
            if (item.text.isBlank()) {
                changed = true
                continue
            }
            if (!seenTexts.add(item.text)) {
                // Merge duplicate text safely (keep pinned if either was pinned)
                val idx = out.indexOfFirst { it.text == item.text }
                if (idx != -1 && item.isPinned && !out[idx].isPinned) {
                    out[idx] = out[idx].copy(isPinned = true)
                }
                changed = true
                continue
            }
            val safeId = if (item.id.isBlank() || !seenIds.add(item.id)) {
                changed = true
                val fresh = UUID.randomUUID().toString()
                seenIds.add(fresh)
                fresh
            } else {
                item.id
            }
            out.add(if (safeId == item.id) item else item.copy(id = safeId))
        }
        return UniqueIdResult(out, changed)
    }

    private fun readRawItemsLocked(appContext: Context): List<ClipboardItem> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val items = mutableListOf<ClipboardItem>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val text = obj.optString("text", "").trim()
                if (text.isEmpty()) continue
                val rawId = obj.optString("id", "").trim()
                items.add(
                    ClipboardItem(
                        id = if (rawId.isNotEmpty()) rawId else UUID.randomUUID().toString(),
                        text = text,
                        timestampMs = obj.optLong("ts", System.currentTimeMillis()),
                        isPinned = obj.optBoolean("pinned", false)
                    )
                )
            }
            items
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun prune(items: List<ClipboardItem>, settings: ClipboardSettings): List<ClipboardItem> {
        val now = System.currentTimeMillis()
        val maxAge = settings.autoDelete.durationMs
        val pinned = items.filter { it.isPinned }.sortedByDescending { it.timestampMs }
        var recent = items.filter { !it.isPinned }.sortedByDescending { it.timestampMs }
        if (maxAge != null) {
            recent = recent.filter { (now - it.timestampMs) <= maxAge }
        }
        val maxCount = settings.maxCopies.limit
        if (maxCount != null && recent.size > maxCount) {
            recent = recent.take(maxCount)
        }
        return pinned + recent
    }

    private fun pruneAndSaveLocked(
        appContext: Context,
        items: List<ClipboardItem>,
        settings: ClipboardSettings
    ) {
        val unique = ensureUniqueIds(items).items
        val cleaned = prune(unique, settings)
        saveItemsLocked(appContext, cleaned)
    }

    private fun saveItemsLocked(appContext: Context, items: List<ClipboardItem>) {
        val array = JSONArray()
        for (item in items) {
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("text", item.text)
                    put("ts", item.timestampMs)
                    put("pinned", item.isPinned)
                }
            )
        }
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_ITEMS_JSON, array.toString())
            .apply()
    }
}
