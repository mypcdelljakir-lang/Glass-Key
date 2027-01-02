package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.keyboard.ClipboardHistoryStore
import com.example.keyboard.GlassKeyboardListener
import com.example.keyboard.InputLanguage
import com.example.keyboard.GlassKeyboardPreferences
import com.example.keyboard.GlassKeyboardService
import com.example.keyboard.GlassKeyboardSettings
import com.example.keyboard.GlassKeyboardThemes
import com.example.keyboard.GlassKeyboardView
import com.example.keyboard.GlassThemePalette
import com.example.keyboard.ImeActionType
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.core.content.ContextCompat
import com.example.keyboard.InlineVoiceController
import com.example.keyboard.InlineVoiceListener
import com.example.keyboard.WordSuggestionEngine
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
    private var openClipboardManagerRequest by mutableStateOf(false)
    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Toast.makeText(
            this,
            if (granted) "Microphone ready — tap Mic on keyboard!" else "Microphone permission denied",
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openClipboardManagerRequest = intent?.getBooleanExtra(EXTRA_OPEN_CLIPBOARD_MANAGER, false) == true
        if (intent?.getBooleanExtra(EXTRA_REQUEST_AUDIO_PERMISSION, false) == true) {
            requestRecordAudioIfNeeded()
        }
        setContent {
            MyApplicationTheme(darkTheme = true, dynamicColor = false) {
                if (openClipboardManagerRequest) {
                    ClipboardManagerScreen(
                        onBack = { openClipboardManagerRequest = false }
                    )
                } else {
                    GlassKeyCompanionScreen(
                        onOpenClipboardManager = { openClipboardManagerRequest = true },
                        onRequestAudioPermission = { requestRecordAudioIfNeeded() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_CLIPBOARD_MANAGER, false)) {
            openClipboardManagerRequest = true
        }
        if (intent.getBooleanExtra(EXTRA_REQUEST_AUDIO_PERMISSION, false)) {
            requestRecordAudioIfNeeded()
        }
    }

    private fun requestRecordAudioIfNeeded() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            Toast.makeText(this, "Microphone already enabled — tap Mic on keyboard!", Toast.LENGTH_SHORT).show()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    companion object {
        const val EXTRA_OPEN_CLIPBOARD_MANAGER = "extra_open_clipboard_manager"
        const val EXTRA_REQUEST_AUDIO_PERMISSION = "extra_request_audio_permission"
    }
}

private data class ImeStatus(
    val isEnabled: Boolean,
    val isSelected: Boolean
)

private fun queryImeStatus(context: Context): ImeStatus {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        ?: return ImeStatus(isEnabled = false, isSelected = false)
    val expectedId = ComponentName(context, GlassKeyboardService::class.java).flattenToShortString()
    val enabled = imm.enabledInputMethodList.any {
        it.id == expectedId || it.packageName == context.packageName
    }
    val defaultIme = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.DEFAULT_INPUT_METHOD
    )
    val selected = defaultIme == expectedId || (defaultIme?.startsWith(context.packageName) == true)
    return ImeStatus(isEnabled = enabled, isSelected = selected)
}

@Composable
private fun GlassKeyCompanionScreen(
    onOpenClipboardManager: () -> Unit,
    onRequestAudioPermission: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var imeStatus by remember { mutableStateOf(queryImeStatus(context)) }
    var settings by remember { mutableStateOf(GlassKeyboardPreferences.load(context)) }
    var previewText by remember { mutableStateOf("GlassKey pure Kotlin UI ✨") }
    val activePalette = remember(settings.themeId) { GlassKeyboardThemes.findById(settings.themeId) }

    androidx.compose.runtime.SideEffect {
        val activity = context as? android.app.Activity ?: return@SideEffect
        val win = activity.window
        @Suppress("DEPRECATION")
        win.navigationBarColor = android.graphics.Color.rgb(
            android.graphics.Color.red(activePalette.bgBottomColor),
            android.graphics.Color.green(activePalette.bgBottomColor),
            android.graphics.Color.blue(activePalette.bgBottomColor)
        )
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            win.isNavigationBarContrastEnforced = false
        }
        androidx.core.view.WindowInsetsControllerCompat(win, win.decorView)
            .isAppearanceLightNavigationBars = false
    }
    var selAnchor by remember { mutableIntStateOf(previewText.length) }
    var cursorPosition by remember { mutableIntStateOf(previewText.length) }
    val undoStack = remember { mutableListOf<Triple<String, Int, Int>>() }
    val redoStack = remember { mutableListOf<Triple<String, Int, Int>>() }
    var systemTestText by remember { mutableStateOf("") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                imeStatus = queryImeStatus(context)
                settings = GlassKeyboardPreferences.load(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color(0xFF0B0E14),
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF0E131D),
                            Color(0xFF141821),
                            Color(0xFF090B10)
                        )
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 42.dp)
                    .widthIn(max = 640.dp)
                    .align(Alignment.TopCenter),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF1A8CFF), Color(0xFF0F4C81))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Keyboard,
                                contentDescription = stringResource(R.string.app_name),
                                tint = Color.White,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                color = Color(0xFFF8FAFC),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stringResource(R.string.companion_subtitle),
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                // System IME Setup & Status Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF161C26))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StatusBadge(
                                label = if (imeStatus.isEnabled) {
                                    stringResource(R.string.status_enabled)
                                } else {
                                    stringResource(R.string.status_disabled)
                                },
                                active = imeStatus.isEnabled,
                                modifier = Modifier.weight(1f)
                            )
                            StatusBadge(
                                label = if (imeStatus.isSelected) {
                                    stringResource(R.string.status_selected)
                                } else {
                                    stringResource(R.string.status_not_selected)
                                },
                                active = imeStatus.isSelected,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    context.startActivity(
                                        Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("enable_keyboard_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF1A8CFF),
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_enable_keyboard),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE)
                                        as? InputMethodManager
                                    imm?.showInputMethodPicker()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("switch_ime_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color(0xFF263142),
                                    contentColor = Color(0xFFE2E8F0)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_select_keyboard),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = onOpenClipboardManager,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_clipboard_manager_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color(0xFF1F2B3E),
                                contentColor = Color(0xFF7DD3FC)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Manage Clipboard (Import / Export)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Live Interactive Programmatic GlassKeyboardView Preview over Sunset Backdrop
                Text(
                    text = stringResource(R.string.preview_section_title),
                    color = Color(0xFFE2E8F0),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(20.dp))
                ) {
                    // Atmospheric sunset + bridge silhouette canvas so the glass translucency is visible
                    SunsetBridgeBackdrop(
                        modifier = Modifier.matchParentSize()
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Simulated input bar above the glass keyboard
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x8810141C))
                                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val len = previewText.length
                            val cStart = min(selAnchor, cursorPosition).coerceIn(0, len)
                            val cEnd = max(selAnchor, cursorPosition).coerceIn(0, len)
                            val displayWithCaret = buildAnnotatedString {
                                if (cEnd > cStart) {
                                    append(previewText.substring(0, cStart))
                                    pushStyle(
                                        SpanStyle(
                                            background = Color(0x66EBC456),
                                            color = Color(0xFFFFFFFF)
                                        )
                                    )
                                    append(previewText.substring(cStart, cEnd))
                                    pop()
                                    append(previewText.substring(cEnd))
                                } else {
                                    append(previewText.substring(0, cStart))
                                    append("│")
                                    append(previewText.substring(cStart))
                                }
                            }
                            Text(
                                text = displayWithCaret,
                                color = Color(0xFFF8FAFC),
                                fontSize = 15.sp,
                                modifier = Modifier.weight(1f),
                                maxLines = 3
                            )
                            IconButton(
                                onClick = {
                                    undoStack.add(Triple(previewText, selAnchor, cursorPosition))
                                    redoStack.clear()
                                    previewText = ""
                                    selAnchor = 0
                                    cursorPosition = 0
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("clear_preview_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Clear,
                                    contentDescription = stringResource(R.string.action_clear_text),
                                    tint = Color(0xFFCBD5E1)
                                )
                            }
                        }

                        var previewKeyboardRef by remember { mutableStateOf<GlassKeyboardView?>(null) }
                        val previewVoiceController = remember(context) {
                            InlineVoiceController(
                                context = context,
                                callback = object : InlineVoiceListener {
                                    override fun onVoiceStatusChanged(active: Boolean, statusText: String) {
                                        previewKeyboardRef?.updateVoiceMode(active, statusText)
                                    }

                                    override fun onVoiceRmsChanged(normalizedLevel: Float) {
                                        previewKeyboardRef?.updateVoiceRmsLevel(normalizedLevel)
                                    }

                                    override fun onVoiceFinalText(text: String) {
                                        undoStack.add(Triple(previewText, selAnchor, cursorPosition))
                                        redoStack.clear()
                                        val len = previewText.length
                                        val s = min(selAnchor, cursorPosition).coerceIn(0, len)
                                        val e = max(selAnchor, cursorPosition).coerceIn(0, len)
                                        previewText = previewText.substring(0, s) + "$text " + previewText.substring(e)
                                        val next = s + text.length + 1
                                        selAnchor = next
                                        cursorPosition = next
                                    }

                                    override fun onVoicePermissionNeeded() {
                                        onRequestAudioPermission()
                                    }
                                }
                            )
                        }
                        DisposableEffect(previewVoiceController) {
                            onDispose { previewVoiceController.release() }
                        }

                        // Real pure-Kotlin programmatic GlassKeyboardView embedded via AndroidView
                        val previewListener = remember {
                            object : GlassKeyboardListener {
                                private fun pushUndo() {
                                    undoStack.add(Triple(previewText, selAnchor, cursorPosition))
                                    if (undoStack.size > 40) undoStack.removeAt(0)
                                    redoStack.clear()
                                }

                                override fun onTextInput(text: String) {
                                    pushUndo()
                                    val len = previewText.length
                                    val s = min(selAnchor, cursorPosition).coerceIn(0, len)
                                    val e = max(selAnchor, cursorPosition).coerceIn(0, len)
                                    previewText = previewText.substring(0, s) + text + previewText.substring(e)
                                    val next = s + text.length
                                    selAnchor = next
                                    cursorPosition = next
                                }

                                override fun onBackspace() {
                                    val len = previewText.length
                                    val s = min(selAnchor, cursorPosition).coerceIn(0, len)
                                    val e = max(selAnchor, cursorPosition).coerceIn(0, len)
                                    if (e > s) {
                                        pushUndo()
                                        previewText = previewText.removeRange(s, e)
                                        selAnchor = s
                                        cursorPosition = s
                                    } else if (s > 0) {
                                        pushUndo()
                                        val deleteCount = if (
                                            s >= 2 &&
                                            Character.isSurrogatePair(previewText[s - 2], previewText[s - 1])
                                        ) 2 else 1
                                        previewText = previewText.removeRange(s - deleteCount, s)
                                        val next = s - deleteCount
                                        selAnchor = next
                                        cursorPosition = next
                                    }
                                }

                                override fun onEnterAction() {
                                    val prefix = previewText.substring(0, cursorPosition.coerceIn(0, previewText.length))
                                        .takeLastWhile { it.isLetterOrDigit() || it == '\'' || it == '-' }
                                    if (settings.inputLanguageId != InputLanguage.BANGLISH.id && prefix.length >= 2) {
                                        WordSuggestionEngine.learnWord(context, prefix)
                                    }
                                    onTextInput("\n")
                                }

                                override fun onSpace() {
                                    val prefix = previewText.substring(0, cursorPosition.coerceIn(0, previewText.length))
                                        .takeLastWhile { it.isLetterOrDigit() || it == '\'' || it == '-' }
                                    if (settings.inputLanguageId != InputLanguage.BANGLISH.id && prefix.length >= 2) {
                                        WordSuggestionEngine.learnWord(context, prefix)
                                    }
                                    onTextInput(" ")
                                }

                                override fun onSuggestionSelected(word: String, replaceLength: Int) {
                                    pushUndo()
                                    val len = previewText.length
                                    val c = cursorPosition.coerceIn(0, len)
                                    val start = (c - replaceLength).coerceIn(0, c)
                                    previewText = previewText.substring(0, start) + "$word " + previewText.substring(c)
                                    val next = start + word.length + 1
                                    selAnchor = next
                                    cursorPosition = next
                                    if (settings.inputLanguageId != InputLanguage.BANGLISH.id) {
                                        WordSuggestionEngine.learnWord(context, word)
                                    }
                                }

                                override fun onDeleteCurrentWord(replaceLength: Int) {
                                    val len = previewText.length
                                    val c = cursorPosition.coerceIn(0, len)
                                    val start = (c - replaceLength).coerceIn(0, c)
                                    if (c > start) {
                                        pushUndo()
                                        previewText = previewText.removeRange(start, c)
                                        selAnchor = start
                                        cursorPosition = start
                                    }
                                }

                                override fun onCursorMove(deltaX: Int, deltaY: Int) {
                                    val next = (cursorPosition + deltaX).coerceIn(0, previewText.length)
                                    selAnchor = next
                                    cursorPosition = next
                                }

                                override fun onEditPadCursorMove(
                                    deltaX: Int,
                                    deltaY: Int,
                                    extendSelection: Boolean
                                ) {
                                    val next = (cursorPosition + deltaX + deltaY * 20).coerceIn(0, previewText.length)
                                    if (!extendSelection) {
                                        selAnchor = next
                                    }
                                    cursorPosition = next
                                }

                                override fun onEditPadWordMove(forward: Boolean, extendSelection: Boolean) {
                                    val text = previewText
                                    val len = text.length
                                    var target = cursorPosition.coerceIn(0, len)
                                    if (forward) {
                                        while (target < len && text[target].isWhitespace()) target++
                                        while (target < len && !text[target].isWhitespace()) target++
                                    } else {
                                        while (target > 0 && text[target - 1].isWhitespace()) target--
                                        while (target > 0 && !text[target - 1].isWhitespace()) target--
                                    }
                                    if (!extendSelection) selAnchor = target
                                    cursorPosition = target
                                }

                                override fun onEditPadLineBoundary(toEnd: Boolean, extendSelection: Boolean) {
                                    val len = previewText.length
                                    val target = if (toEnd) len else 0
                                    if (!extendSelection) selAnchor = target
                                    cursorPosition = target
                                }

                                override fun onSelectAll() {
                                    selAnchor = 0
                                    cursorPosition = previewText.length
                                }

                                override fun onSelectWord() {
                                    val text = previewText
                                    val len = text.length
                                    if (len == 0) return
                                    val c = cursorPosition.coerceIn(0, len)
                                    var s = c
                                    var e = c
                                    val isWord: (Char) -> Boolean = { it.isLetterOrDigit() || it == '_' }
                                    if (c < len && isWord(text[c])) {
                                        while (s > 0 && isWord(text[s - 1])) s--
                                        while (e < len && isWord(text[e])) e++
                                    } else if (c > 0 && isWord(text[c - 1])) {
                                        while (s > 0 && isWord(text[s - 1])) s--
                                    } else {
                                        while (s > 0 && !text[s - 1].isWhitespace()) s--
                                        while (e < len && !text[e].isWhitespace()) e++
                                    }
                                    selAnchor = s
                                    cursorPosition = e
                                }

                                override fun onCopy() {
                                    val len = previewText.length
                                    val s = min(selAnchor, cursorPosition).coerceIn(0, len)
                                    val e = max(selAnchor, cursorPosition).coerceIn(0, len)
                                    val selected = if (e > s) previewText.substring(s, e) else previewText
                                    if (selected.isNotEmpty()) {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("GlassKey", selected))
                                        ClipboardHistoryStore.addClip(context, selected, force = true)
                                        Toast.makeText(
                                            context,
                                            if (e > s) "Copied ${selected.length} chars" else "Copied all",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }

                                override fun onCut() {
                                    val len = previewText.length
                                    if (len == 0) return
                                    val s = min(selAnchor, cursorPosition).coerceIn(0, len)
                                    val e = max(selAnchor, cursorPosition).coerceIn(0, len)
                                    val cutStart = if (e > s) s else 0
                                    val cutEnd = if (e > s) e else len
                                    val selected = previewText.substring(cutStart, cutEnd)
                                    if (selected.isNotEmpty()) {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("GlassKey", selected))
                                        ClipboardHistoryStore.addClip(context, selected, force = true)
                                        pushUndo()
                                        previewText = previewText.removeRange(cutStart, cutEnd)
                                        selAnchor = cutStart
                                        cursorPosition = cutStart
                                        Toast.makeText(
                                            context,
                                            if (e > s) "Cut ${selected.length} chars" else "Cut all",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }

                                override fun onUndo() {
                                    val prev = undoStack.removeLastOrNull() ?: return
                                    redoStack.add(Triple(previewText, selAnchor, cursorPosition))
                                    previewText = prev.first
                                    selAnchor = prev.second.coerceIn(0, previewText.length)
                                    cursorPosition = prev.third.coerceIn(0, previewText.length)
                                }

                                override fun onRedo() {
                                    val next = redoStack.removeLastOrNull() ?: return
                                    undoStack.add(Triple(previewText, selAnchor, cursorPosition))
                                    previewText = next.first
                                    selAnchor = next.second.coerceIn(0, previewText.length)
                                    cursorPosition = next.third.coerceIn(0, previewText.length)
                                }

                                override fun onPaste() {
                                    val clip = getClipboardPreviewItems().firstOrNull()
                                    if (!clip.isNullOrEmpty()) {
                                        onTextInput(clip)
                                    }
                                }

                                override fun onThemeCycle(newPalette: GlassThemePalette) {
                                    settings = settings.copy(themeId = newPalette.id)
                                    Toast.makeText(context, "Theme: ${newPalette.displayName}", Toast.LENGTH_SHORT).show()
                                }

                                override fun onOpenSettings() {
                                    Toast.makeText(context, "Scroll down for appearance settings", Toast.LENGTH_SHORT).show()
                                }

                                override fun onOpenClipboardManager() {
                                    onOpenClipboardManager()
                                }

                                override fun onVoiceInputRequested() {
                                    previewVoiceController.toggleListening()
                                }

                                override fun onLanguageSwitchRequested() {
                                    Toast.makeText(context, "Swipe ?123 to switch EN ↔ বাং", Toast.LENGTH_SHORT).show()
                                }

                                override fun onLanguageModeChanged(language: InputLanguage) {
                                    settings = settings.copy(inputLanguageId = language.id)
                                }

                                override fun onTrimSpaceBeforeComma() {
                                    val len = previewText.length
                                    val c = cursorPosition.coerceIn(0, len)
                                    if (c > 0 && previewText[c - 1] == ' ') {
                                        previewText = previewText.removeRange(c - 1, c)
                                        selAnchor = c - 1
                                        cursorPosition = c - 1
                                    }
                                }

                                override fun getClipboardPreviewItems(): List<String> {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val item = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                                    val text = item?.coerceToText(context)?.toString()?.trim()
                                    return if (text.isNullOrEmpty()) {
                                        listOf("Hello from GlassKey!", "Pure Kotlin InputMethodService")
                                    } else {
                                        listOf(text)
                                    }
                                }

                                override fun getActiveSelectionText(): String {
                                    val len = previewText.length
                                    val s = min(selAnchor, cursorPosition).coerceIn(0, len)
                                    val e = max(selAnchor, cursorPosition).coerceIn(0, len)
                                    return if (e > s) previewText.substring(s, e) else ""
                                }

                                override fun getActiveBoxText(): String {
                                    val selected = getActiveSelectionText()
                                    return selected.ifBlank { previewText }
                                }
                            }
                        }

                        val selectedLen = abs(cursorPosition - selAnchor)
                        val undoReady = undoStack.isNotEmpty()
                        val redoReady = redoStack.isNotEmpty()
                        val (currentPrefix, previousWord) = remember(previewText, cursorPosition) {
                            val before = previewText.substring(0, cursorPosition.coerceIn(0, previewText.length))
                            val isWordChar: (Char) -> Boolean = {
                                it.isLetterOrDigit() || it in '\u0980'..'\u09FF' || it == '\'' || it == '-' || it == '^' || it == ':'
                            }
                            val prefix = before.takeLastWhile(isWordChar)
                            val withoutPrefix = before.dropLast(prefix.length)
                            val trimmedBefore = withoutPrefix.trimEnd { !isWordChar(it) }
                            val prev = if (trimmedBefore.isNotEmpty() && withoutPrefix.lastOrNull()?.let { it == ' ' || it == '\t' } == true) {
                                trimmedBefore.takeLastWhile(isWordChar)
                            } else {
                                ""
                            }
                            prefix to prev
                        }
                        val shouldAutoCap = remember(previewText, cursorPosition, settings.inputLanguageId) {
                            if (settings.inputLanguageId == InputLanguage.BANGLISH.id) {
                                false
                            } else {
                                val before = previewText.substring(0, cursorPosition.coerceIn(0, previewText.length))
                                val trimmed = before.trimEnd(' ', '\t')
                                trimmed.isEmpty() || trimmed.endsWith('\n') || trimmed.endsWith('\r')
                            }
                        }
                        LaunchedEffect(previewKeyboardRef, previewText, cursorPosition, settings.inputLanguageId) {
                            previewKeyboardRef?.updateAutoCapitalize(shouldAutoCap)
                        }
                        AndroidView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("programmatic_keyboard_preview"),
                            factory = { ctx ->
                                GlassKeyboardView(ctx, settings).apply {
                                    previewKeyboardRef = this
                                    listener = previewListener
                                    updateImeAction(ImeActionType.ENTER)
                                    updateSelectionState(selectedLen, undoReady, redoReady)
                                    updateWordContext(currentPrefix, previousWord)
                                    updateAutoCapitalize(shouldAutoCap)
                                }
                            },
                            update = { view ->
                                previewKeyboardRef = view
                                view.listener = previewListener
                                view.updateSettings(settings)
                                view.updateSelectionState(selectedLen, undoReady, redoReady)
                                view.updateWordContext(currentPrefix, previousWord)
                            }
                        )
                    }
                }

                // System IME Playground TextField
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF161C26))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.playground_label),
                            color = Color(0xFFF1F5F9),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = systemTestText,
                            onValueChange = { systemTestText = it },
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.playground_hint),
                                    color = Color(0xFF64748B)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("playground_text_field"),
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF1A8CFF),
                                unfocusedBorderColor = Color(0xFF334155),
                                focusedTextColor = Color(0xFFF8FAFC),
                                unfocusedTextColor = Color(0xFFF8FAFC)
                            ),
                            trailingIcon = {
                                if (systemTestText.isNotEmpty()) {
                                    IconButton(
                                        onClick = { systemTestText = "" },
                                        modifier = Modifier.testTag("clear_text_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Clear,
                                            contentDescription = stringResource(R.string.action_clear_text),
                                            tint = Color(0xFF94A3B8)
                                        )
                                    }
                                }
                            }
                        )
                    }
                }

                // Appearance & Behavior Controls
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF161C26))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_title),
                            color = Color(0xFFF1F5F9),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = Color(0xFF38BDF8),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.setting_theme),
                                color = Color(0xFFCBD5E1),
                                fontSize = 13.5.sp
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            GlassKeyboardThemes.ALL.forEach { theme ->
                                val isSelected = theme.id == settings.themeId
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isSelected) Color(0xFF1A8CFF) else Color(0xFF232B3A)
                                        )
                                        .clickable {
                                            GlassKeyboardPreferences.saveThemeId(context, theme.id)
                                            settings = settings.copy(themeId = theme.id)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                        .testTag("theme_chip_${theme.id}")
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(theme.accentDotColor))
                                                .border(1.dp, Color.White, CircleShape)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = theme.displayName,
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }

                        SettingToggleRow(
                            label = stringResource(R.string.setting_haptic),
                            checked = settings.hapticEnabled,
                            tag = "haptic_switch",
                            onCheckedChange = { enabled ->
                                GlassKeyboardPreferences.saveHapticEnabled(context, enabled)
                                settings = settings.copy(hapticEnabled = enabled)
                            }
                        )

                        SettingToggleRow(
                            label = stringResource(R.string.setting_number_row),
                            checked = settings.showNumberRow,
                            tag = "number_row_switch",
                            onCheckedChange = { show ->
                                GlassKeyboardPreferences.saveShowNumberRow(context, show)
                                settings = settings.copy(showNumberRow = show)
                            }
                        )
                    }
                }

                // Architecture Integration Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF131922))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.architecture_title),
                            color = Color(0xFF38BDF8),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.architecture_body),
                            color = Color(0xFF94A3B8),
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        Text(
                            text = "override fun onCreateInputView(): View =\n    GlassKeyboardView(this, prefs).apply { listener = this@GlassKeyboardService }",
                            color = Color(0xFFE2E8F0),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0A0D12))
                                .padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (active) Color(0x2210B981) else Color(0x22F59E0B)
    val fg = if (active) Color(0xFF34D399) else Color(0xFFFBBF24)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = Color(0xFFE2E8F0),
            fontSize = 14.sp
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

/**
 * Draws a moody twilight sky & suspension bridge silhouette behind the live preview
 * so the semi-transparent ARGB glass keyboard visually demonstrates translucency.
 */
@Composable
private fun SunsetBridgeBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF2B1E24),
                    Color(0xFF5D342C),
                    Color(0xFF3B2424),
                    Color(0xFF141216)
                )
            )
        )
        // Warm sunset glow
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x55FF8A4C), Color.Transparent),
                center = Offset(size.width * 0.42f, size.height * 0.25f),
                radius = size.width * 0.45f
            ),
            radius = size.width * 0.45f,
            center = Offset(size.width * 0.42f, size.height * 0.25f)
        )

        // Minimal suspension bridge tower silhouette
        val towerX = size.width * 0.56f
        val towerTop = size.height * 0.08f
        val towerBottom = size.height * 0.88f
        val towerWidth = size.width * 0.12f
        val silhouetteColor = Color(0xAA0C0D12)

        drawLine(
            color = silhouetteColor,
            start = Offset(towerX - towerWidth / 2f, towerTop),
            end = Offset(towerX - towerWidth / 2f, towerBottom),
            strokeWidth = 10f
        )
        drawLine(
            color = silhouetteColor,
            start = Offset(towerX + towerWidth / 2f, towerTop),
            end = Offset(towerX + towerWidth / 2f, towerBottom),
            strokeWidth = 10f
        )
        for (frac in listOf(0.22f, 0.44f, 0.66f)) {
            val y = towerTop + (towerBottom - towerTop) * frac
            drawLine(
                color = silhouetteColor,
                start = Offset(towerX - towerWidth / 2f, y),
                end = Offset(towerX + towerWidth / 2f, y),
                strokeWidth = 12f
            )
        }

        // Suspension cables
        val cablePath = Path().apply {
            moveTo(0f, size.height * 0.42f)
            quadraticTo(towerX * 0.45f, size.height * 0.34f, towerX - towerWidth / 2f, towerTop + 12f)
            moveTo(towerX + towerWidth / 2f, towerTop + 12f)
            quadraticTo(size.width * 0.82f, size.height * 0.34f, size.width, size.height * 0.48f)
        }
        drawPath(cablePath, color = silhouetteColor, style = Stroke(width = 4f))
    }
}
