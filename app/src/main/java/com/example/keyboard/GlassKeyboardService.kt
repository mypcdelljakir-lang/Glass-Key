package com.example.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import com.example.MainActivity

/**
 * Production InputMethodService hosting the programmatic GlassKeyboardView.
 * Zero XML layout files are used for the keyboard UI hierarchy.
 */
class GlassKeyboardService : InputMethodService(), GlassKeyboardListener {

    private data class TextSnapshot(val text: String, val selStart: Int, val selEnd: Int)

    private var keyboardView: GlassKeyboardView? = null
    private var navBarBottomInsetPx: Int = 0
    private var lastSelStart: Int = 0
    private var lastSelEnd: Int = 0
    private var selectionAnchor: Int? = null
    private val undoSnapshots = ArrayDeque<TextSnapshot>()
    private val redoSnapshots = ArrayDeque<TextSnapshot>()
    private var voiceController: InlineVoiceController? = null
    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        ClipboardHistoryStore.syncFromSystemClipboard(this, forceCapture = false)
    }

    override fun onCreate() {
        super.onCreate()
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.addPrimaryClipChangedListener(clipChangedListener)
        voiceController = InlineVoiceController(
            context = this,
            callback = object : InlineVoiceListener {
                override fun onVoiceStatusChanged(active: Boolean, statusText: String) {
                    keyboardView?.updateVoiceMode(active, statusText)
                }

                override fun onVoiceRmsChanged(normalizedLevel: Float) {
                    keyboardView?.updateVoiceRmsLevel(normalizedLevel)
                }

                override fun onVoiceFinalText(text: String) {
                    val ic = currentInputConnection ?: return
                    captureUndoSnapshot()
                    ic.commitText("$text ", 1)
                    val lastWord = text.trim().split(Regex("\\s+")).lastOrNull().orEmpty()
                    keyboardView?.updateWordContext("", lastWord)
                }

                override fun onVoicePermissionNeeded() {
                    val intent = Intent(this@GlassKeyboardService, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(MainActivity.EXTRA_REQUEST_AUDIO_PERMISSION, true)
                    }
                    startActivity(intent)
                }
            }
        )
    }

    override fun onCreateInputView(): View {
        val settings = GlassKeyboardPreferences.load(this)
        val palette = GlassKeyboardThemes.findById(settings.themeId)
        val view = GlassKeyboardView(this, settings).apply {
            listener = this@GlassKeyboardService
        }

        // Preserve bottom navigation / gesture bar inset while letting the hazy keyboard surface extend cleanly
        val baseSidePad = KeyboardDrawableFactory.dpToPx(this, 5f)
        val baseTopPad = KeyboardDrawableFactory.dpToPx(this, 6f)
        val baseBottomPad = KeyboardDrawableFactory.dpToPx(this, 8f)
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            navBarBottomInsetPx = navBars.bottom
            v.setPadding(baseSidePad, baseTopPad, baseSidePad, baseBottomPad + navBars.bottom)
            applyImeWindowStyling(GlassKeyboardThemes.findById(GlassKeyboardPreferences.load(this).themeId))
            insets
        }

        keyboardView = view
        applyImeWindowStyling(palette)
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val settings = GlassKeyboardPreferences.load(this)
        applyImeWindowStyling(GlassKeyboardThemes.findById(settings.themeId))
        val view = keyboardView ?: return
        view.updateSettings(settings)
        view.updateImeAction(ImeActionType.fromEditorInfo(info))
        if (!restarting) {
            selectionAnchor = null
            undoSnapshots.clear()
            redoSnapshots.clear()
            view.resetToQwerty()
        }
        ClipboardHistoryStore.syncFromSystemClipboard(this, forceCapture = false)
        val selectedLen = currentInputConnection?.getSelectedText(0)?.length ?: 0
        view.updateSelectionState(selectedLen, canUndo = true, canRedo = true)
        val (prefix, prevWord) = currentWordContext()
        view.updateWordContext(prefix, prevWord)
        view.updateAutoCapitalize(shouldAutoCapitalize())
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd
        )
        lastSelStart = newSelStart.coerceAtLeast(0)
        lastSelEnd = newSelEnd.coerceAtLeast(0)
        if (lastSelStart == lastSelEnd) {
            selectionAnchor = null
        }
        val count = abs(lastSelEnd - lastSelStart)
        keyboardView?.updateSelectionState(count, canUndo = true, canRedo = true)
        val (prefix, prevWord) = currentWordContext()
        keyboardView?.updateWordContext(prefix, prevWord)
        if (oldSelStart != newSelStart || oldSelEnd != newSelEnd) {
            keyboardView?.updateAutoCapitalize(shouldAutoCapitalize())
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        val settings = GlassKeyboardPreferences.load(this)
        applyImeWindowStyling(GlassKeyboardThemes.findById(settings.themeId))
        keyboardView?.updateSettings(settings)
    }

    override fun onEvaluateFullscreenMode(): Boolean {
        // Keep IME docked at the bottom so the hazy translucent background remains visible
        return false
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        voiceController?.stopListening()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        voiceController?.release()
        voiceController = null
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.removePrimaryClipChangedListener(clipChangedListener)
        keyboardView?.listener = null
        keyboardView = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun applyImeWindowStyling(palette: GlassThemePalette) {
        val win = window?.window ?: return
        win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        win.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            win.isNavigationBarContrastEnforced = false
        }
        // Avoid double-compositing alpha when the keyboard view already draws behind the navigation bar;
        // otherwise color the system navigation bar directly to match the keyboard's bgBottomColor.
        win.navigationBarColor = if (navBarBottomInsetPx > 0) {
            Color.TRANSPARENT
        } else {
            palette.bgBottomColor
        }
        val controller = WindowInsetsControllerCompat(win, win.decorView)
        controller.isAppearanceLightNavigationBars = false
    }

    override fun onTextInput(text: String) {
        captureUndoSnapshot()
        currentInputConnection?.commitText(text, 1)
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        captureUndoSnapshot()
        val selected = ic.getSelectedText(0)
        if (!TextUtils.isEmpty(selected)) {
            ic.commitText("", 1)
        } else {
            val before = ic.getTextBeforeCursor(2, 0)
            if (before != null && before.length >= 2 && Character.isSurrogatePair(before[0], before[1])) {
                ic.deleteSurroundingText(2, 0)
            } else {
                ic.deleteSurroundingText(1, 0)
            }
        }
    }

    override fun onEnterAction() {
        val ic = currentInputConnection ?: return
        val word = currentWordPrefix()
        val isBanglish = GlassKeyboardPreferences.load(this).inputLanguageId == InputLanguage.BANGLISH.id
        if (!isBanglish && word.length >= 2) {
            WordSuggestionEngine.learnWord(this, word)
        }
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = (info?.imeOptions?.and(EditorInfo.IME_FLAG_NO_ENTER_ACTION) ?: 0) != 0

        if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            captureUndoSnapshot()
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
        keyboardView?.updateWordContext("", "")
    }

    override fun onSpace() {
        val word = currentWordPrefix()
        val isBanglish = GlassKeyboardPreferences.load(this).inputLanguageId == InputLanguage.BANGLISH.id
        if (!isBanglish && word.length >= 2) {
            WordSuggestionEngine.learnWord(this, word)
        }
        captureUndoSnapshot()
        currentInputConnection?.commitText(" ", 1)
        keyboardView?.updateWordContext("", word)
    }

    override fun onSuggestionSelected(word: String, replaceLength: Int) {
        val ic = currentInputConnection ?: return
        captureUndoSnapshot()
        val before = ic.getTextBeforeCursor(64, 0)?.toString()
        val actualReplaceLen = if (replaceLength > 0 && before != null) {
            val wordTailLen = before.takeLastWhile(::isWordChar).length
            // Handle multi-word Banglish re-picks (e.g. "বুঝতে পারছিনা") whose length includes internal space
            if (replaceLength > wordTailLen &&
                before.length >= replaceLength &&
                !before.takeLast(replaceLength).contains('\n')
            ) {
                replaceLength
            } else {
                wordTailLen
            }
        } else if (before != null) {
            before.takeLastWhile(::isWordChar).length
        } else {
            replaceLength.coerceAtLeast(0)
        }
        if (actualReplaceLen > 0) {
            ic.deleteSurroundingText(actualReplaceLen, 0)
        }
        ic.commitText("$word ", 1)
        keyboardView?.updateWordContext("", word)
    }

    override fun onDeleteCurrentWord(replaceLength: Int) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(64, 0)?.toString()
        val actual = if (before != null) {
            before.takeLastWhile(::isWordChar).length
        } else {
            replaceLength.coerceAtLeast(0)
        }
        if (actual > 0) {
            captureUndoSnapshot()
            ic.deleteSurroundingText(actual, 0)
        }
        val (_, prevWord) = currentWordContext()
        keyboardView?.updateWordContext("", prevWord)
    }

    override fun onTrimSpaceBeforeComma() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        if (before.endsWith(" ")) {
            ic.deleteSurroundingText(1, 0)
        }
    }

    override fun onLanguageModeChanged(language: InputLanguage) {
        GlassKeyboardPreferences.saveInputLanguageId(this, language.id)
        keyboardView?.updateAutoCapitalize(shouldAutoCapitalize())
    }

    private fun isWordChar(ch: Char): Boolean =
        ch.isLetterOrDigit() || ch in '\u0980'..'\u09FF' || ch == '\'' || ch == '-' || ch == '^' || ch == ':'

    private fun currentWordPrefix(): String {
        val before = currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        return before.takeLastWhile(::isWordChar)
    }

    private fun currentWordContext(): Pair<String, String> {
        val before = currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val prefix = before.takeLastWhile(::isWordChar)
        val withoutPrefix = before.dropLast(prefix.length)
        val trimmedBefore = withoutPrefix.trimEnd { !isWordChar(it) }
        val prevWord = if (trimmedBefore.isNotEmpty() && withoutPrefix.lastOrNull()?.let { it == ' ' || it == '\t' } == true) {
            trimmedBefore.takeLastWhile(::isWordChar)
        } else {
            ""
        }
        return prefix to prevWord
    }

    private fun shouldAutoCapitalize(): Boolean {
        val currentLang = InputLanguage.fromId(GlassKeyboardPreferences.load(this).inputLanguageId)
        if (currentLang == InputLanguage.BANGLISH) return false
        val ic = currentInputConnection ?: return false
        val info = currentInputEditorInfo
        if (info != null) {
            val variation = info.inputType and android.text.InputType.TYPE_MASK_VARIATION
            val isNoAutoCapField =
                variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_URI
            if (isNoAutoCapField) return false
        }
        val before = ic.getTextBeforeCursor(8, 0) ?: return false
        val trimmed = before.toString().trimEnd(' ', '\t')
        return trimmed.isEmpty() || trimmed.endsWith('\n') || trimmed.endsWith('\r')
    }

    override fun onCursorMove(deltaX: Int, deltaY: Int) {
        if (deltaX < 0) {
            repeat(-deltaX) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT) }
        } else if (deltaX > 0) {
            repeat(deltaX) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT) }
        }
        if (deltaY < 0) {
            repeat(-deltaY) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP) }
        } else if (deltaY > 0) {
            repeat(deltaY) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN) }
        }
    }

    override fun onSelectAll() {
        val ic = currentInputConnection ?: return
        ic.performContextMenuAction(android.R.id.selectAll)
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted != null) {
            keyboardView?.updateSelectionState(
                abs(extracted.selectionEnd - extracted.selectionStart),
                canUndo = true,
                canRedo = true
            )
        }
    }

    override fun onCopy() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty()) {
            ic.performContextMenuAction(android.R.id.copy)
            saveClipToSystemAndStore(selected)
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
            return
        }
        val allText = readAllInputText(ic)
        if (allText.isNotEmpty()) {
            saveClipToSystemAndStore(allText)
            Toast.makeText(this, "Copied all", Toast.LENGTH_SHORT).show()
        } else {
            ic.performContextMenuAction(android.R.id.selectAll)
            ic.performContextMenuAction(android.R.id.copy)
        }
    }

    override fun onCut() {
        val ic = currentInputConnection ?: return
        captureUndoSnapshot()
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty()) {
            saveClipToSystemAndStore(selected)
            if (!ic.performContextMenuAction(android.R.id.cut)) {
                ic.commitText("", 1)
            }
            keyboardView?.updateWordPrefix("")
            Toast.makeText(this, "Cut", Toast.LENGTH_SHORT).show()
            return
        }
        val allText = readAllInputText(ic)
        if (allText.isNotEmpty()) {
            saveClipToSystemAndStore(allText)
            ic.beginBatchEdit()
            try {
                val selectedAll = ic.performContextMenuAction(android.R.id.selectAll)
                if (selectedAll && !ic.getSelectedText(0).isNullOrEmpty()) {
                    if (!ic.performContextMenuAction(android.R.id.cut)) {
                        ic.commitText("", 1)
                    }
                } else {
                    ic.setSelection(0, allText.length)
                    ic.commitText("", 1)
                }
            } finally {
                ic.endBatchEdit()
            }
            // Re-ensure ClipboardManager & history hold the full cut text even if commitText cleared it
            saveClipToSystemAndStore(allText)
            selectionAnchor = null
            keyboardView?.updateSelectionState(0, canUndo = true, canRedo = true)
            keyboardView?.updateWordPrefix("")
            Toast.makeText(this, "Cut all", Toast.LENGTH_SHORT).show()
        } else {
            ic.performContextMenuAction(android.R.id.selectAll)
            ic.performContextMenuAction(android.R.id.cut)
        }
    }

    private fun readAllInputText(ic: android.view.inputmethod.InputConnection): String {
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)?.text?.toString()
        if (!extracted.isNullOrEmpty()) return extracted
        val before = ic.getTextBeforeCursor(10000, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(10000, 0)?.toString().orEmpty()
        return before + after
    }

    private fun saveClipToSystemAndStore(text: String) {
        if (text.isEmpty()) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("GlassKey", text))
        ClipboardHistoryStore.addClip(this, text, force = true)
    }

    override fun onUndo() {
        val ic = currentInputConnection ?: return
        // Prefer our in-IME snapshot when available for reliable undo across Compose/WebView/EditText
        val prev = undoSnapshots.removeLastOrNull()
        if (prev != null) {
            readCurrentSnapshot()?.let { current ->
                if (current.text != prev.text) {
                    redoSnapshots.addLast(current)
                    applySnapshot(prev)
                    return
                }
            }
        }
        // Fallback to native context menu undo, then Ctrl+Z shortcut for WebView/Chrome/rich editors
        val nativeHandled = ic.performContextMenuAction(android.R.id.undo)
        if (!nativeHandled) {
            sendModifiedKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON)
        }
    }

    override fun onRedo() {
        val ic = currentInputConnection ?: return
        val next = redoSnapshots.removeLastOrNull()
        if (next != null) {
            readCurrentSnapshot()?.let { current ->
                if (current.text != next.text) {
                    undoSnapshots.addLast(current)
                    applySnapshot(next)
                    return
                }
            }
        }
        val nativeHandled = ic.performContextMenuAction(android.R.id.redo)
        if (!nativeHandled) {
            sendModifiedKey(KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)
        }
    }

    private fun readCurrentSnapshot(): TextSnapshot? {
        val ic = currentInputConnection ?: return null
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return null
        val txt = extracted.text?.toString() ?: return null
        if (txt.length > MAX_SNAPSHOT_CHARS) return null
        return TextSnapshot(
            text = txt,
            selStart = extracted.selectionStart.coerceIn(0, txt.length),
            selEnd = extracted.selectionEnd.coerceIn(0, txt.length)
        )
    }

    private fun captureUndoSnapshot() {
        val snap = readCurrentSnapshot() ?: return
        if (undoSnapshots.lastOrNull()?.text != snap.text) {
            undoSnapshots.addLast(snap)
            while (undoSnapshots.size > MAX_UNDO_STEPS) {
                undoSnapshots.removeFirst()
            }
            redoSnapshots.clear()
        }
    }

    private fun applySnapshot(snapshot: TextSnapshot) {
        val ic = currentInputConnection ?: return
        val current = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return
        val curLen = current.text?.length ?: 0
        ic.beginBatchEdit()
        try {
            ic.setSelection(0, curLen)
            ic.commitText(snapshot.text, 1)
            ic.setSelection(snapshot.selStart, snapshot.selEnd)
        } finally {
            ic.endBatchEdit()
        }
    }

    override fun onSelectWord() {
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted?.text != null) {
            val text = extracted.text
            val len = text.length
            if (len == 0) return
            val cursor = extracted.selectionEnd.coerceIn(0, len)
            var start = cursor
            var end = cursor
            val isWordChar: (Char) -> Boolean = { it.isLetterOrDigit() || it == '_' }
            if (cursor < len && isWordChar(text[cursor])) {
                while (start > 0 && isWordChar(text[start - 1])) start--
                while (end < len && isWordChar(text[end])) end++
            } else if (cursor > 0 && isWordChar(text[cursor - 1])) {
                while (start > 0 && isWordChar(text[start - 1])) start--
            } else {
                while (start > 0 && !text[start - 1].isWhitespace()) start--
                while (end < len && !text[end].isWhitespace()) end++
            }
            if (end > start) {
                selectionAnchor = start
                ic.setSelection(start, end)
            }
            return
        }
        // Fallback for editors without ExtractedText support
        val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(64, 0)?.toString().orEmpty()
        val leftCount = before.takeLastWhile { !it.isWhitespace() }.length
        val rightCount = after.takeWhile { !it.isWhitespace() }.length
        if (leftCount + rightCount > 0) {
            val start = (lastSelStart - leftCount).coerceAtLeast(0)
            val end = lastSelStart + rightCount
            selectionAnchor = start
            ic.setSelection(start, end)
        }
    }

    override fun onEditPadCursorMove(deltaX: Int, deltaY: Int, extendSelection: Boolean) {
        if (!extendSelection) {
            selectionAnchor = null
            onCursorMove(deltaX, deltaY)
            return
        }
        val ic = currentInputConnection
        val extracted = ic?.getExtractedText(ExtractedTextRequest(), 0)
        if (ic != null && extracted?.text != null) {
            val text = extracted.text
            val len = text.length
            val selStart = extracted.selectionStart.coerceIn(0, len)
            val selEnd = extracted.selectionEnd.coerceIn(0, len)

            val anchor = selectionAnchor?.coerceIn(0, len)
                ?: if (deltaX < 0 || deltaY < 0) selEnd else selStart
            val focus = if (selectionAnchor != null) {
                if (selStart == anchor) selEnd else selStart
            } else {
                if (deltaX < 0 || deltaY < 0) selStart else selEnd
            }

            var target = focus.coerceIn(0, len)
            if (deltaX != 0) {
                target = stepCursorByCodePoints(text, target, deltaX)
            }
            if (deltaY != 0) {
                target = stepCursorByLines(text, target, deltaY)
            }

            selectionAnchor = anchor
            ic.setSelection(anchor, target)
            return
        }
        if (deltaX < 0) {
            repeat(-deltaX) { sendModifiedKey(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_SHIFT_ON) }
        } else if (deltaX > 0) {
            repeat(deltaX) { sendModifiedKey(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_SHIFT_ON) }
        }
        if (deltaY < 0) {
            repeat(-deltaY) { sendModifiedKey(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON) }
        } else if (deltaY > 0) {
            repeat(deltaY) { sendModifiedKey(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON) }
        }
    }

    private fun stepCursorByCodePoints(text: CharSequence, start: Int, delta: Int): Int {
        var idx = start.coerceIn(0, text.length)
        val step = if (delta < 0) -1 else 1
        repeat(abs(delta)) {
            idx = try {
                Character.offsetByCodePoints(text, idx, step)
            } catch (_: IndexOutOfBoundsException) {
                (idx + step).coerceIn(0, text.length)
            }
        }
        return idx.coerceIn(0, text.length)
    }

    private fun stepCursorByLines(text: CharSequence, start: Int, deltaY: Int): Int {
        val len = text.length
        var pos = start.coerceIn(0, len)
        val stepCount = abs(deltaY)
        repeat(stepCount) {
            val curLineStart = (if (pos > 0) text.lastIndexOf('\n', (pos - 1).coerceAtLeast(0)) else -1) + 1
            val curLineEnd = text.indexOf('\n', pos).let { if (it == -1) len else it }
            val col = pos - curLineStart
            pos = if (deltaY < 0) {
                if (curLineStart == 0) {
                    0
                } else {
                    val prevLineEnd = curLineStart - 1
                    val prevLineStart = (if (prevLineEnd > 0) text.lastIndexOf('\n', (prevLineEnd - 1).coerceAtLeast(0)) else -1) + 1
                    (prevLineStart + col).coerceAtMost(prevLineEnd)
                }
            } else {
                if (curLineEnd >= len) {
                    len
                } else {
                    val nextLineStart = curLineEnd + 1
                    val nextLineEnd = text.indexOf('\n', nextLineStart).let { if (it == -1) len else it }
                    (nextLineStart + col).coerceAtMost(nextLineEnd)
                }
            }
        }
        return pos.coerceIn(0, len)
    }

    override fun onEditPadWordMove(forward: Boolean, extendSelection: Boolean) {
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted?.text != null) {
            val text = extracted.text
            val len = text.length
            val selStart = extracted.selectionStart.coerceIn(0, len)
            val selEnd = extracted.selectionEnd.coerceIn(0, len)
            val anchor = if (extendSelection) {
                selectionAnchor ?: if (forward) selStart else selEnd
            } else {
                selectionAnchor = null
                selEnd
            }
            val currentFocus = if (extendSelection && selectionAnchor != null) {
                if (selStart == selectionAnchor) selEnd else selStart
            } else {
                if (forward) selEnd else selStart
            }
            var target = currentFocus.coerceIn(0, len)
            if (forward) {
                while (target < len && text[target].isWhitespace()) target++
                while (target < len && !text[target].isWhitespace()) target++
            } else {
                while (target > 0 && text[target - 1].isWhitespace()) target--
                while (target > 0 && !text[target - 1].isWhitespace()) target--
            }
            if (extendSelection) {
                selectionAnchor = anchor
                ic.setSelection(anchor, target)
            } else {
                ic.setSelection(target, target)
            }
            return
        }
        val meta = if (extendSelection) KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON else KeyEvent.META_CTRL_ON
        sendModifiedKey(if (forward) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT, meta)
    }

    override fun onEditPadLineBoundary(toEnd: Boolean, extendSelection: Boolean) {
        val ic = currentInputConnection ?: return
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0)
        if (extracted?.text != null) {
            val text = extracted.text
            val len = text.length
            val selStart = extracted.selectionStart.coerceIn(0, len)
            val selEnd = extracted.selectionEnd.coerceIn(0, len)
            val anchor = if (extendSelection) {
                selectionAnchor ?: if (toEnd) selStart else selEnd
            } else {
                selectionAnchor = null
                selEnd
            }
            val target = if (toEnd) len else 0
            if (extendSelection) {
                selectionAnchor = anchor
                ic.setSelection(anchor, target)
            } else {
                ic.setSelection(target, target)
            }
            return
        }
        val allText = readAllInputText(ic)
        if (allText.isNotEmpty() || !toEnd) {
            val target = if (toEnd) allText.length else 0
            if (extendSelection) {
                val anchor = selectionAnchor ?: if (toEnd) lastSelStart else lastSelEnd
                selectionAnchor = anchor
                ic.setSelection(anchor, target)
            } else {
                selectionAnchor = null
                ic.setSelection(target, target)
            }
            return
        }
        val keyCode = if (toEnd) KeyEvent.KEYCODE_MOVE_END else KeyEvent.KEYCODE_MOVE_HOME
        val meta = KeyEvent.META_CTRL_ON or (if (extendSelection) KeyEvent.META_SHIFT_ON else 0)
        sendModifiedKey(keyCode, meta)
    }

    private fun sendModifiedKey(keyCode: Int, metaState: Int) {
        val ic = currentInputConnection ?: return
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }

    override fun onPaste() {
        val ic = currentInputConnection ?: return
        captureUndoSnapshot()
        if (!ic.performContextMenuAction(android.R.id.paste)) {
            val clip = getClipboardPreviewItems().firstOrNull()
            if (!clip.isNullOrEmpty()) {
                ic.commitText(clip, 1)
            }
        }
    }

    override fun onThemeCycle(newPalette: GlassThemePalette) {
        GlassKeyboardPreferences.saveThemeId(this, newPalette.id)
        applyImeWindowStyling(newPalette)
    }

    override fun onOpenSettings() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    override fun onOpenClipboardManager() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_OPEN_CLIPBOARD_MANAGER, true)
        }
        startActivity(intent)
    }

    override fun onVoiceInputRequested() {
        val controller = voiceController ?: return
        controller.toggleListening()
    }

    override fun onLanguageSwitchRequested() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (!switchToNextInputMethod(false)) {
                imm?.showInputMethodPicker()
            }
        } else {
            imm?.showInputMethodPicker()
        }
    }

    override fun getClipboardPreviewItems(): List<String> {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return emptyList()
        val clip: ClipData = clipboard.primaryClip ?: return emptyList()
        val results = mutableListOf<String>()
        for (i in 0 until clip.itemCount) {
            val text = clip.getItemAt(i).coerceToText(this)?.toString()?.trim()
            if (!text.isNullOrEmpty()) {
                results.add(text)
            }
        }
        return results
    }

    override fun getActiveSelectionText(): String {
        val ic = currentInputConnection ?: return ""
        return ic.getSelectedText(0)?.toString().orEmpty()
    }

    override fun getActiveBoxText(): String {
        val ic = currentInputConnection ?: return ""
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrBlank()) return selected
        return readAllInputText(ic)
    }

    private companion object {
        const val MAX_UNDO_STEPS = 30
        const val MAX_SNAPSHOT_CHARS = 8000
    }
}
