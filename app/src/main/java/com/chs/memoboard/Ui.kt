package com.chs.memoboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.BreakIterator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

// ---------- look ----------
@Immutable
data class Palette(
    val bg: Color, val panel: Color, val chip: Color, val border: Color,
    val text: Color, val muted: Color, val accent: Color, val danger: Color,
)

val LightPalette = Palette(
    Color(0xFFFDFBF7), Color(0xFFF7F4ED), Color(0xFFE9E4D8), Color(0xFFDFDDD5),
    Color(0xFF2B2925), Color(0xFF8A857A), Color(0xFF7A6A4F), Color(0xFFB2453A),
)
val DarkPalette = Palette(
    Color(0xFF1E1E1E), Color(0xFF2B2B2B), Color(0xFF454545), Color(0xFF3A3A3A),
    Color(0xFFE8E4DC), Color(0xFF9A958B), Color(0xFFCDB98F), Color(0xFFE07A6F),
)
val LocalPalette = staticCompositionLocalOf { LightPalette }
val Ridi = FontFamily(Font(R.font.ridibatang))

fun ts(size: Float, color: Color, lh: Float = 1.4f, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Ridi, fontSize = size.sp, lineHeight = (size * lh).sp, color = color, fontWeight = weight)

private fun Typography.ridi() = copy(
    titleLarge = titleLarge.copy(fontFamily = Ridi), titleMedium = titleMedium.copy(fontFamily = Ridi),
    titleSmall = titleSmall.copy(fontFamily = Ridi), bodyLarge = bodyLarge.copy(fontFamily = Ridi),
    bodyMedium = bodyMedium.copy(fontFamily = Ridi), bodySmall = bodySmall.copy(fontFamily = Ridi),
    labelLarge = labelLarge.copy(fontFamily = Ridi), labelMedium = labelMedium.copy(fontFamily = Ridi),
    labelSmall = labelSmall.copy(fontFamily = Ridi),
)

sealed interface Screen {
    data object Posts : Screen
    data class View(val localId: String) : Screen
    data class Edit(val localId: String) : Screen
    data class History(val localId: String) : Screen
    data object Settings : Screen
    data object Archive : Screen
}

// ---------- root ----------
@Composable
fun MemoApp(app: AppState, window: Window) {
    val dark = app.prefs.dark
    val pal = if (dark) DarkPalette else LightPalette
    val view = LocalView.current
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Posts)) }
    val pop: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }
    val push: (Screen) -> Unit = { s -> stack = stack + s }

    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = pal.accent, background = pal.bg, surface = pal.bg, onSurface = pal.text, onBackground = pal.text,
        surfaceContainerHigh = pal.panel, surfaceContainer = pal.panel,
    )
    CompositionLocalProvider(LocalPalette provides pal) {
        MaterialTheme(colorScheme = scheme, typography = Typography().ridi()) {
            Box(Modifier.fillMaxSize().background(pal.bg).safeDrawingPadding()) {
                when (val s = stack.last()) {
                    Screen.Posts -> PostsScreen(app,
                        onOpen = { push(Screen.View(it)) },
                        onNew = { push(Screen.Edit(UUID.randomUUID().toString())) },
                        onSettings = { push(Screen.Settings) },
                        onArchive = { push(Screen.Archive) })
                    Screen.Archive -> PostsScreen(app, archive = true,
                        onOpen = { push(Screen.View(it)) }, onBack = pop)
                    is Screen.View -> ViewScreen(app, s.localId, onBack = pop,
                        onEdit = { push(Screen.Edit(s.localId)) },
                        onHistory = { push(Screen.History(s.localId)) })
                    is Screen.History -> HistoryScreen(app, s.localId, onBack = pop)
                    is Screen.Edit -> EditScreen(app, s.localId, onDone = {
                        val prev = stack.getOrNull(stack.size - 2)
                        val exists = app.store.get(s.localId) != null
                        stack = if (!exists || (prev is Screen.View && prev.localId == s.localId)) stack.dropLast(1)
                        else stack.dropLast(1) + Screen.View(s.localId)
                    })
                    Screen.Settings -> SettingsScreen(app, onBack = pop)
                }
            }
            BackHandler(enabled = stack.size > 1 && stack.last() !is Screen.Edit) { pop() }
        }
    }
}

@Composable
fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Text(
        label,
        style = ts(13f, if (on) pal.bg else pal.text, 1.2f),
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) pal.accent else pal.chip)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, password: Boolean = false, onDone: (() -> Unit)? = null) {
    val pal = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = ts(16f, pal.text),
        cursorBrush = SolidColor(pal.accent),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(pal.panel)
            .border(1.dp, pal.border, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
        decorationBox = { inner ->
            Box { if (value.isEmpty()) Text(placeholder, style = ts(16f, pal.muted)); inner() }
        },
    )
}

// ---------- list ----------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostsScreen(
    app: AppState, onOpen: (String) -> Unit, onNew: () -> Unit = {}, onSettings: () -> Unit = {},
    onArchive: () -> Unit = {}, archive: Boolean = false, onBack: () -> Unit = {},
) {
    val pal = LocalPalette.current
    val posts by app.store.posts.collectAsState()
    val busy by app.sync.busy.collectAsState()
    val status by app.sync.status.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    // Several tags at once: a post must carry every chosen tag (intersection).
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var sortMenu by remember { mutableStateOf(false) }
    val fs = app.prefs.fontSize
    val sortKey = app.prefs.sortKey
    val sortAsc = app.prefs.sortAsc

    val visible = remember(posts, query, chosen, sortKey, sortAsc) {
        val q = query.trim().lowercase()
        posts.filter { p ->
            !p.deleted && p.archived == archive && chosen.all { it in p.tags } &&
                (q.isEmpty() || p.body.lowercase().contains(q) || p.title.lowercase().contains(q) || p.tags.any { it.lowercase().contains(q) })
        }.sortedWith(
            compareByDescending<Post> { it.pinned }.then(Comparator { a, b ->
                val r = if (sortKey == "title") {
                    val t = String.CASE_INSENSITIVE_ORDER.compare(a.title.ifEmpty { "Untitled" }, b.title.ifEmpty { "Untitled" })
                    if (t != 0) t else a.created.compareTo(b.created)
                } else {
                    val t = a.updated.ifEmpty { a.created }.compareTo(b.updated.ifEmpty { b.created })
                    if (t != 0) t else a.created.compareTo(b.created)
                }
                if (sortAsc) r else -r
            })
        )
    }
    val tags = remember(posts, archive) {
        if (!archive) app.allTags()
        else posts.filter { it.archived && !it.deleted }.flatMap { it.tags }.groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value }
    }
    val archivedCount = remember(posts) { posts.count { it.archived && !it.deleted } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = if (archive) 0.dp else 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (archive) BarIcon(LineIcons.Back, "Back", onClick = onBack)
            Text(if (archive) "Archive" else "Posts", style = ts(16f, pal.muted))
            Spacer(Modifier.weight(1f))
            Text(status, style = ts(12f, pal.muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(2f, fill = false))
            Box {
                BarIcon(LineIcons.Sort, "Sort order") { sortMenu = true }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf("title" to "Title", "updated" to "Last updated").forEach { (key, name) ->
                        val mark = if (sortKey == key) (if (sortAsc) "  ↑" else "  ↓") else ""
                        DropdownMenuItem(
                            text = { Text(name + mark, style = ts(15f, pal.text)) },
                            onClick = { app.prefs.sortBy(key); sortMenu = false },
                        )
                    }
                }
            }
            if (!archive) {
                BarIcon(LineIcons.Archive, "Archive", badge = archivedCount, onClick = onArchive)
                if (app.hasToken) BarIcon(LineIcons.Plus, "New post", onClick = onNew)
                BarIcon(LineIcons.Settings, "Settings", onClick = onSettings)
            }
        }
        Field(query, { query = it }, "Search", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (tags.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item { Chip("All", chosen.isEmpty()) { chosen = emptySet() } }
                items(tags, key = { it.first }) { (name, n) ->
                    Chip("$name $n", name in chosen) { chosen = if (name in chosen) chosen - name else chosen + name }
                }
            }
        }
        PullToRefreshBox(isRefreshing = busy, onRefresh = { app.requestSync() }, modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (visible.isEmpty()) item {
                    Text(when {
                        archive && archivedCount == 0 -> "Archive is empty."
                        posts.isEmpty() -> "No posts yet. Pull down to sync."
                        else -> "No matching posts."
                    },
                        style = ts(15f, pal.muted), modifier = Modifier.padding(16.dp))
                }
                items(visible, key = { it.localId }) { p -> PostRow(p, fs) { onOpen(p.localId) } }
            }
        }
    }
}

@Composable
fun PostRow(p: Post, fs: Float, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val excerpt = remember(p.body, p.title) { p.excerpt() }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (p.pinned) Icon(LineIcons.Pin, "Pinned", tint = pal.accent, modifier = Modifier.size(13.dp).padding(end = 1.dp))
            if (p.dirty) Text("• ", style = ts(fs * 0.88f, pal.accent, 1.3f))
            Text(p.title.ifEmpty { "Untitled" }, style = ts(fs * 0.88f, pal.text, 1.3f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text("  ${textCount(p.rest()).second}", style = ts(fs * 0.62f, pal.muted, 1.3f))
        }
        if (excerpt.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(excerpt, style = ts(fs * 0.75f, pal.muted, 1.3f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(color = pal.border, thickness = 0.5.dp)
}

// ---------- viewer ----------
fun fmtDate(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
}.getOrDefault("")

fun fmtDateTime(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
}.getOrDefault("")

/** Line icons (24×24, stroked) drawn in code, so no icon library is needed. */
object LineIcons {
    private fun icon(name: String, vararg d: String): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (path in d) b.addPath(
            pathData = addPathNodes(path),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
        return b.build()
    }
    val List = icon("list", "M4 6H20M4 12H20M4 18H14")
    val Read = icon("read", "M4 9H8L13 5V19L8 15H4Z", "M16 9Q18.5 12 16 15", "M18.5 6.5Q22.5 12 18.5 17.5")
    val Stop = icon("stop", "M7 7H17V17H7Z")
    val Smaller = icon("smaller", "M3 19L8 6L13 19M4.9 14.5H11.1", "M16 12H22")
    val Larger = icon("larger", "M3 19L8 6L13 19M4.9 14.5H11.1", "M16 12H22M19 9V15")
    val Edit = icon("edit", "M4 20H8L19 9L15 5L4 16Z", "M13.5 6.5L17.5 10.5")
    val Plus = icon("plus", "M12 5V19M5 12H19")
    val Settings = icon("settings", "M12 9A3 3 0 1 1 12 15A3 3 0 1 1 12 9Z",
        "M12 2V5M12 19V22M2 12H5M19 12H22M4.9 4.9L7 7M17 17L19.1 19.1M4.9 19.1L7 17M17 7L19.1 4.9")
    val Tag = icon("tag", "M3 12V4H11L20 13L13 20Z", "M7.5 7.5H7.6")
    val Attach = icon("attach", "M20 11L12 19A5 5 0 0 1 5 12L13 4A3.5 3.5 0 0 1 18 9L10.5 16.5A2 2 0 0 1 7.5 13.5L14.5 6.5")
    val Mic = icon("mic", "M12 3A3 3 0 0 1 15 6V11A3 3 0 0 1 9 11V6A3 3 0 0 1 12 3Z", "M5 11A7 7 0 0 0 19 11", "M12 18V21")
    val Cancel = icon("cancel", "M6 6L18 18M18 6L6 18")
    val Done = icon("done", "M5 12.5L10 17.5L19 7")
    val Back = icon("back", "M15 5L8 12L15 19")
    val Pin = icon("pin", "M12 3A3.4 3.4 0 1 1 12 9.8A3.4 3.4 0 1 1 12 3Z", "M12 9.8V21")
    val History = icon("history", "M12 3.5A8.5 8.5 0 1 1 12 20.5A8.5 8.5 0 1 1 12 3.5Z", "M12 7.5V12L15.5 14")
    val Comment = icon("comment", "M4 5H20V16H13L8 20.5V16H4Z")
    val Archive = icon("archive", "M3 4H21V8H3Z", "M5 8V20H19V8", "M10 12H14")
    val Sort = icon("sort", "M7 4V20M7 20L4 17M7 20L10 17", "M17 20V4M17 4L14 7M17 4L20 7")
    val More = icon("more",
        "M11 5A1 1 0 1 1 13 5A1 1 0 1 1 11 5Z",
        "M11 12A1 1 0 1 1 13 12A1 1 0 1 1 11 12Z",
        "M11 19A1 1 0 1 1 13 19A1 1 0 1 1 11 19Z")
}

@Composable
fun BarIcon(icon: ImageVector, label: String, badge: Int = 0, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = pal.text.copy(alpha = 0.7f), modifier = Modifier.size(24.dp))
        if (badge > 0) Text(badge.toString(), style = ts(10f, pal.accent, 1f), modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ViewScreen(app: AppState, localId: String, onBack: () -> Unit, onEdit: () -> Unit, onHistory: () -> Unit) {
    val pal = LocalPalette.current
    val posts by app.store.posts.collectAsState()
    val p = posts.find { it.localId == localId }
    var confirmDelete by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(true) }
    var more by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var composing by remember { mutableStateOf(false) }
    val fs = app.prefs.fontSize
    val lh = app.prefs.lineHeight
    val margin = app.prefs.margin.dp
    val bottom = app.prefs.menuBottom
    val reader = app.reader

    DisposableEffect(localId) { onDispose { reader.stop() } }
    val readAloud = rememberReadAloud(app)
    if (p == null || p.deleted) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val rest = remember(p.body, p.title) { p.rest() }

    var screen by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var body by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var bodyLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val barHeight = with(LocalDensity.current) { 48.dp.toPx() }
    /** From the first sentence on the screen, or from the title while the start of the text is there. */
    fun textOnScreen(): String {
        val all = p.title + "\n" + rest
        val s = screen?.takeIf { it.isAttached } ?: return all
        val b = body?.takeIf { it.isAttached } ?: return all
        val layout = bodyLayout ?: return all
        // The menu bar covers the text at one end.
        val top = s.localPositionOf(b, Offset.Zero).y
        val from = firstSentence(layout, (if (bottom) 0f else barHeight) - top, s.size.height - (if (bottom) barHeight else 0f) - top)
        return if (from == 0 || rest.substring(from).isBlank()) all else rest.substring(from)
    }

    // Tap the middle of the screen to show or hide the menu bar. The bar floats over the text so nothing jumps.
    Box(Modifier.fillMaxSize().onGloballyPositioned { screen = it }.pointerInput(Unit) {
        detectTapGestures(onTap = { o -> if (o.y > size.height * 0.25f && o.y < size.height * 0.75f) menu = !menu })
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = margin)) {
            Spacer(Modifier.height(if (bottom) 12.dp else 52.dp))
            Text(p.title.ifEmpty { "Untitled" }, style = ts(fs * 1.35f, pal.text, 1.4f, FontWeight.Bold))
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val edited = if (p.updated.isNotEmpty() && p.updated != p.created) " · edited ${fmtDate(p.updated)}" else ""
                val (chars, sheets) = remember(rest) { textCount(rest) }
                Text(fmtDate(p.created) + edited + " · $chars chars · $sheets sheets (200)", style = ts(13f, pal.muted))
                p.tags.forEach { Chip(it, false) {} }
            }
            Spacer(Modifier.height(16.dp))
            SelectionContainer {
                Text(rest, style = ts(fs, pal.text, lh).copy(textAlign = TextAlign.Justify),
                    onTextLayout = { bodyLayout = it }, modifier = Modifier.onGloballyPositioned { body = it })
            }
            if (p.attachments.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    p.attachments.forEachIndexed { i, a ->
                        Text("Attachment ${i + 1}", style = ts(14f, pal.accent).copy(textDecoration = TextDecoration.Underline),
                            modifier = Modifier.clickable { image = a }.padding(vertical = 4.dp))
                    }
                }
            }
            if (p.comments.isNotEmpty()) {
                Spacer(Modifier.height(28.dp))
                HorizontalDivider(color = pal.border)
                Spacer(Modifier.height(10.dp))
                Text("Comments ${p.comments.size}", style = ts(13f, pal.muted))
                p.comments.forEach { c ->
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmtDateTime(c.created), style = ts(12f, pal.muted))
                        if (app.hasToken) Text("   Delete", style = ts(12f, pal.accent),
                            modifier = Modifier.clickable { app.deleteComment(localId, c.id) })
                    }
                    Text(c.text, style = ts(fs * 0.92f, pal.text, lh))
                }
            }
            Spacer(Modifier.height(24.dp))
            if (app.hasToken && p.archived) {
                HorizontalDivider(color = pal.border)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { app.unarchive(localId); onBack() }) { Text("Restore") }
                    TextButton(onClick = { confirmDelete = true }) { Text("Delete permanently", color = pal.danger) }
                }
            }
            Spacer(Modifier.height(if (bottom) 64.dp else 40.dp))
        }
        if (menu) {
            Row(
                Modifier.align(if (bottom) Alignment.BottomCenter else Alignment.TopCenter).fillMaxWidth()
                    .background(pal.bg).padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarIcon(LineIcons.List, if (p.archived) "Archive" else "Posts", onClick = onBack)
                Spacer(Modifier.weight(1f))
                BarIcon(if (reader.speaking) LineIcons.Stop else LineIcons.Read, if (reader.speaking) "Stop reading" else "Read aloud") {
                    if (reader.speaking) reader.stop() else readAloud(p.title, textOnScreen())
                }
                BarIcon(LineIcons.Smaller, "Smaller text") { app.prefs.setFont(fs - 1) }
                BarIcon(LineIcons.Larger, "Larger text") { app.prefs.setFont(fs + 1) }
                if (app.hasToken) BarIcon(LineIcons.Comment, "Comment", badge = p.comments.size) { composing = true }
                if (app.hasToken) BarIcon(LineIcons.Edit, "Edit", onClick = onEdit)
                Box {
                    BarIcon(LineIcons.More, "More") { more = true }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        if (app.hasToken) DropdownMenuItem(
                            text = { Text(if (p.pinned) "Unpin" else "Pin to top", style = ts(15f, pal.text)) },
                            onClick = { more = false; app.togglePin(localId) },
                        )
                        if (app.hasToken) DropdownMenuItem(
                            text = { Text("Tags ${p.tags.size}", style = ts(15f, pal.text)) },
                            onClick = { more = false; showTags = true },
                        )
                        DropdownMenuItem(
                            text = { Text("History", style = ts(15f, pal.text)) },
                            onClick = { more = false; onHistory() },
                        )
                        if (app.hasToken && !p.archived) DropdownMenuItem(
                            text = { Text("Move to archive", style = ts(15f, pal.danger)) },
                            onClick = { more = false; app.archive(localId); onBack() },
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            confirmButton = { TextButton(onClick = { confirmDelete = false; app.delete(localId); onBack() }) { Text("Delete", color = pal.danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            text = { Text("Delete this post permanently? It stays in the repository history.", style = ts(16f, pal.text)) },
            containerColor = pal.bg,
        )
    }
    image?.let { ImageDialog(app, it) { image = null } }
    if (showTags) TagDialog(app.allTags(), p.tags) { app.setTags(localId, it); showTags = false }
    if (composing) CommentDialog(
        onAdd = { app.addComment(localId, it); composing = false },
        onCancel = { composing = false },
    )
}

/** Write one note under a post. */
@Composable
fun CommentDialog(onAdd: (String) -> Unit, onCancel: () -> Unit) {
    val pal = LocalPalette.current
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.bg)
                .border(1.dp, pal.border, RoundedCornerShape(12.dp)).padding(14.dp)
        ) {
            Text("Comment", style = ts(15f, pal.muted))
            Spacer(Modifier.height(8.dp))
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = ts(16f, pal.text, 1.6f),
                cursorBrush = SolidColor(pal.accent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 240.dp).focusRequester(focus)
                    .clip(RoundedCornerShape(8.dp)).background(pal.panel)
                    .border(1.dp, pal.border, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
                decorationBox = { inner ->
                    Box { if (text.isEmpty()) Text("Write a note", style = ts(16f, pal.muted)); inner() }
                },
            )
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onCancel) { Text("Cancel") }
                TextButton(enabled = text.isNotBlank(), onClick = { onAdd(text) }) { Text("Add") }
            }
        }
    }
}

// ---------- history ----------
/** Every version of a post kept in the repository. Pick one to read it, and bring it back if you want. */
@Composable
fun HistoryScreen(app: AppState, localId: String, onBack: () -> Unit) {
    val pal = LocalPalette.current
    val post = remember(localId) { app.store.get(localId) }
    var versions by remember { mutableStateOf<List<Version>?>(null) }
    var error by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Version?>(null) }
    var preview by remember { mutableStateOf<FrontMatter.Parsed?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }
    var labeling by remember { mutableStateOf(false) }
    val fs = app.prefs.fontSize
    val lh = app.prefs.lineHeight

    LaunchedEffect(localId) {
        if (post == null) { onBack(); return@LaunchedEffect }
        withContext(Dispatchers.IO) { runCatching { app.versions(post) } }
            .onSuccess { versions = it }
            .onFailure { error = it.message ?: "Could not load the history" }
    }
    LaunchedEffect(selected) {
        preview = null
        val v = selected ?: return@LaunchedEffect
        if (post == null) return@LaunchedEffect
        preview = withContext(Dispatchers.IO) { runCatching { app.versionText(post, v) }.getOrNull() }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BarIcon(LineIcons.Back, "Back") { if (selected != null) selected = null else onBack() }
            Text("History", style = ts(16f, pal.muted))
            Spacer(Modifier.weight(1f))
            if (selected != null) TextButton(onClick = { labeling = true }) {
                Text(if (selected?.let { app.versionLabel(it.id) } == null) "Add tag" else "Edit tag")
            }
            if (preview != null && app.hasToken) TextButton(onClick = { confirmRestore = true }) { Text("Restore") }
        }
        HorizontalDivider(color = pal.border)

        val list = versions
        when {
            error.isNotEmpty() -> Text(error, style = ts(15f, pal.danger), modifier = Modifier.padding(16.dp))
            list == null -> Text("Loading…", style = ts(15f, pal.muted), modifier = Modifier.padding(16.dp))
            list.isEmpty() -> Text("No history yet. It starts after the first sync.", style = ts(15f, pal.muted), modifier = Modifier.padding(16.dp))
            selected == null -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id }) { v ->
                    Column(Modifier.fillMaxWidth().clickable { selected = v }.padding(horizontal = 16.dp, vertical = 11.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fmtDateTime(v.date), style = ts(15f, pal.text, 1.3f))
                            app.versionLabel(v.id)?.let { lab ->
                                Spacer(Modifier.width(8.dp))
                                Text(lab, style = ts(11f, pal.bg, 1.2f, FontWeight.Bold), maxLines = 1,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(pal.accent).padding(horizontal = 7.dp, vertical = 2.dp))
                            }
                        }
                        if (v.message.isNotEmpty()) Text(v.message, style = ts(12f, pal.muted, 1.3f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    HorizontalDivider(color = pal.border, thickness = 0.5.dp)
                }
            }
            else -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = app.prefs.margin.dp)) {
                val pv = preview
                if (pv == null) {
                    Text("Loading…", style = ts(15f, pal.muted), modifier = Modifier.padding(vertical = 16.dp))
                } else {
                    Spacer(Modifier.height(12.dp))
                    Text(pv.title.ifEmpty { "Untitled" }, style = ts(fs * 1.35f, pal.text, 1.4f, FontWeight.Bold))
                    Spacer(Modifier.height(4.dp))
                    Text(fmtDateTime(selected?.date ?: ""), style = ts(13f, pal.muted))
                    Spacer(Modifier.height(16.dp))
                    val body = remember(pv) {
                        val (first, rest) = FrontMatter.splitTitle(pv.body)
                        if (first.isNotEmpty() && first == pv.title.trim()) rest else pv.body
                    }
                    SelectionContainer { Text(body, style = ts(fs, pal.text, lh).copy(textAlign = TextAlign.Justify)) }
                    Spacer(Modifier.height(40.dp))
                }
            }
        }
    }

    val target = selected
    if (labeling && target != null) {
        var text by remember(target.id) { mutableStateOf(app.versionLabel(target.id) ?: "") }
        AlertDialog(
            onDismissRequest = { labeling = false },
            confirmButton = { TextButton(onClick = { app.setVersionLabel(target.id, text); labeling = false }) { Text("Save") } },
            dismissButton = {
                Row {
                    if (app.versionLabel(target.id) != null)
                        TextButton(onClick = { app.setVersionLabel(target.id, ""); labeling = false }) { Text("Remove", color = pal.danger) }
                    TextButton(onClick = { labeling = false }) { Text("Cancel") }
                }
            },
            text = { Field(text, { text = it }, "Tag for this version", onDone = { app.setVersionLabel(target.id, text); labeling = false }) },
            containerColor = pal.bg,
        )
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    preview?.let { app.restore(localId, it) }
                    onBack()
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } },
            text = {
                Text("Restore this version? It becomes the newest version; the current text stays in the history too.",
                    style = ts(16f, pal.text))
            },
            containerColor = pal.bg,
        )
    }
}

@Composable
fun ImageDialog(app: AppState, path: String, onClose: () -> Unit) {
    val result by produceState<Pair<Boolean, ImageBitmap?>>(false to null, path) {
        val bmp = withContext(Dispatchers.IO) {
            runCatching { app.ensureLocal(path)?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }.getOrNull()
        }
        value = true to bmp
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            val (done, bmp) = result
            when {
                bmp != null -> Image(bmp, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                done -> Text("Could not load image", color = Color.White)
                else -> Text("Loading…", color = Color.White)
            }
        }
    }
}

/** Starts reading a text under a title, asking once for the notification that holds the Stop button. */
@Composable
private fun rememberReadAloud(app: AppState): (title: String, text: String) -> Unit {
    val ctx = LocalContext.current
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return { title, text ->
        // Reading works without it.
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        app.reader.speak(title, text)
    }
}

/** Where the first sentence that begins between [top] and [bottom] starts; if none does, the first line there. */
private fun firstSentence(layout: TextLayoutResult, top: Float, bottom: Float): Int {
    val text = layout.layoutInput.text.text
    // The start of the text is on the screen, or none of it is.
    if (top <= 0f || top >= layout.size.height) return 0
    var line = layout.getLineForVerticalPosition(top)
    // A line that is mostly cut off does not count.
    if ((layout.getLineTop(line) + layout.getLineBottom(line)) / 2 < top && line < layout.lineCount - 1) line++
    val start = layout.getLineStart(line)
    val sentences = BreakIterator.getSentenceInstance(Locale.KOREAN).apply { setText(text) }
    if (start >= text.length || sentences.isBoundary(start)) return start
    val next = sentences.following(start)
    val seen = next != BreakIterator.DONE && next < text.length && layout.getLineTop(layout.getLineForOffset(next)) < bottom
    return if (seen) next else start
}

// ---------- editor ----------
@OptIn(FlowPreview::class)
@Composable
fun EditScreen(app: AppState, localId: String, onDone: () -> Unit) {
    val pal = LocalPalette.current
    val existing = remember(localId) { app.store.get(localId) }
    val initial = remember(localId) { existing?.editorText() ?: "" }
    val state = rememberTextFieldState(initial, TextRange(0))
    var tags by remember { mutableStateOf(existing?.tags ?: emptyList()) }
    var attachments by remember { mutableStateOf(existing?.attachments ?: emptyList()) }
    var showTags by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val fs = app.prefs.fontSize
    val lh = app.prefs.lineHeight

    var edited by remember(localId) { mutableStateOf(false) }
    val ctx = LocalContext.current
    val dictation = app.dictation
    var askKey by remember { mutableStateOf(false) }

    fun saveNow() {
        val text = state.text.toString()
        // Only what was changed in this editor counts: a background pull may have replaced the stored
        // text with another device's edit, and saving the untouched editor text would overwrite it.
        if (text != initial || tags != (existing?.tags ?: emptyList<String>()) ||
            attachments != (existing?.attachments ?: emptyList<String>())) edited = true
        if (edited) app.saveLocal(localId, text, tags, attachments)
    }
    fun finish() {
        dictation.finish()
        saveNow()
        app.requestSync(500)
        onDone()
    }

    LaunchedEffect(localId) {
        focus.requestFocus()
        snapshotFlow { state.text.toString() }.drop(1).debounce(400).collect { saveNow() }
    }
    LaunchedEffect(tags, attachments) { saveNow() }
    DisposableEffect(localId) {
        app.editorFlush = { saveNow() }
        dictation.onText = { text ->
            state.edit {
                val from = selection.min
                val before = if (from > 0) charAt(from - 1) else ' '
                val add = if (before.isWhitespace()) text else " $text"
                replace(from, selection.max, add)
                placeCursorBeforeCharAt(from + add.length)
            }
            saveNow()
        }
        onDispose { app.editorFlush = null; dictation.onText = null }
    }
    BackHandler { finish() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            note = "Attaching…"
            val added = withContext(Dispatchers.IO) { uris.mapNotNull { runCatching { app.importImage(it) }.getOrNull() } }
            attachments = attachments + added
            note = if (added.size == uris.size) "Attached ${added.size}" else "Attached ${added.size} of ${uris.size}"
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) dictation.start() else note = "Allow the microphone in Android settings"
    }
    fun dictate() {
        note = ""
        when {
            dictation.phase == Dictation.Phase.Recording -> dictation.finish()
            !dictation.hasKey -> askKey = true
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            else -> { app.reader.stop(); dictation.start() }
        }
    }
    KeepScreenOn(dictation.phase != Dictation.Phase.Idle)

    Box(Modifier.fillMaxSize().background(pal.bg)) {
        BasicTextField(
            state = state,
            textStyle = ts(fs, pal.text, lh),
            cursorBrush = SolidColor(pal.accent),
            modifier = Modifier.fillMaxSize().focusRequester(focus)
                .padding(start = app.prefs.margin.dp, end = app.prefs.margin.dp, top = 44.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val mod = e.isCtrlPressed || e.isMetaPressed
                    when {
                        mod && e.key == Key.S -> { saveNow(); app.requestSync(); note = "Saved"; true }
                        mod && e.key == Key.K -> { showTags = true; true }
                        e.key == Key.Escape -> { finish(); true }
                        else -> false
                    }
                },
        )
        Row(Modifier.align(Alignment.TopEnd).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            when (dictation.phase) {
                Dictation.Phase.Idle -> {
                    if (note.isNotEmpty()) Text(note, style = ts(12f, pal.muted), modifier = Modifier.padding(end = 4.dp))
                    BarIcon(LineIcons.Mic, "Dictate") { dictate() }
                }
                Dictation.Phase.Recording -> {
                    Text("● %d:%02d · %s".format(dictation.seconds / 60, dictation.seconds % 60, app.words.current.name),
                        style = ts(12f, pal.danger), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 4.dp).widthIn(max = 140.dp))
                    BarIcon(LineIcons.Cancel, "Cancel dictation") { dictation.cancel() }
                    BarIcon(LineIcons.Stop, "Finish dictation") { dictate() }
                }
                Dictation.Phase.Transcribing ->
                    Text("Transcribing…", style = ts(12f, pal.muted), modifier = Modifier.padding(end = 4.dp))
            }
            BarIcon(LineIcons.Tag, "Tags", tags.size) { showTags = true }
            BarIcon(LineIcons.Attach, "Attach image", attachments.size) {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            BarIcon(LineIcons.Done, "Done") { finish() }
        }
    }

    if (showTags) TagDialog(app.allTags(), tags) { tags = it; showTags = false; focus.requestFocus() }
    if (askKey) AlertDialog(
        onDismissRequest = { askKey = false },
        confirmButton = { TextButton(onClick = { askKey = false }) { Text("Close") } },
        text = { Column { GeminiKeySection(app) } },
        containerColor = pal.bg,
    )
    dictation.error?.let { e ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = { TextButton(onClick = { dictation.retry() }) { Text("Try Again") } },
            dismissButton = { TextButton(onClick = { dictation.discard() }) { Text("Discard", color = pal.danger) } },
            title = { Text("Dictation failed", style = ts(18f, pal.text, weight = FontWeight.Bold)) },
            text = { Text(e, style = ts(15f, pal.text)) },
            containerColor = pal.bg,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagDialog(all: List<Pair<String, Int>>, initial: List<String>, onDone: (List<String>) -> Unit) {
    val pal = LocalPalette.current
    var selected by remember { mutableStateOf(initial) }
    var input by remember { mutableStateOf("") }
    fun add(t: String) {
        val n = t.trim().replace(",", "")
        if (n.isNotEmpty() && n !in selected) selected = selected + n
        input = ""
    }
    fun finish() { if (input.isNotBlank()) add(input); onDone(selected) }

    Dialog(onDismissRequest = { finish() }) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.bg)
                .border(1.dp, pal.border, RoundedCornerShape(12.dp)).padding(14.dp)
        ) {
            if (selected.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    selected.forEach { t -> Chip("$t  ×", true) { selected = selected - t } }
                }
                Spacer(Modifier.height(10.dp))
            }
            Field(input, { input = it }, "Add tag", onDone = { if (input.isBlank()) finish() else add(input) })
            val q = input.trim().lowercase()
            val options = all.filter { it.first !in selected && it.first.lowercase().contains(q) }
            LazyColumn(Modifier.heightIn(max = 260.dp).padding(top = 6.dp)) {
                items(options, key = { it.first }) { (name, n) ->
                    Row(Modifier.fillMaxWidth().clickable { add(name) }.padding(horizontal = 4.dp, vertical = 9.dp)) {
                        Text(name, style = ts(16f, pal.text))
                        Text("  $n", style = ts(12f, pal.muted))
                    }
                }
                val typed = input.trim()
                if (typed.isNotEmpty() && typed !in selected && options.none { it.first == typed }) item {
                    Text("Create “$typed”", style = ts(16f, pal.accent),
                        modifier = Modifier.fillMaxWidth().clickable { add(typed) }.padding(horizontal = 4.dp, vertical = 9.dp))
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { finish() }) { Text("Done") }
            }
        }
    }
}

// ---------- settings ----------
@Composable
fun SettingsScreen(app: AppState, onBack: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by app.sync.status.collectAsState()
    var tokenInput by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf(if (app.hasToken) "A token is saved on this phone." else "") }
    var checking by remember { mutableStateOf(false) }
    val fs = app.prefs.fontSize
    val lh = app.prefs.lineHeight

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Box(Modifier.padding(top = 2.dp)) { BarIcon(LineIcons.Back, "Back", onClick = onBack) }
        Text("Settings", style = ts(22f, pal.text, weight = FontWeight.Bold))

        Spacer(Modifier.height(18.dp))
        Text("GitHub token", style = ts(17f, pal.text, weight = FontWeight.Bold))
        Text("Paste a fine-grained token that can write ${GitHub.OWNER}/${GitHub.REPO} (Contents: Read and write). It is stored encrypted on this phone.",
            style = ts(14f, pal.muted))
        Spacer(Modifier.height(8.dp))
        Field(tokenInput, { tokenInput = it }, "github_pat_…", password = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = !checking && tokenInput.isNotBlank(), onClick = {
                val t = tokenInput.trim()
                checking = true
                msg = "Checking…"
                scope.launch {
                    val r = withContext(Dispatchers.IO) { runCatching { GitHub(t).canPush() } }
                    checking = false
                    val err = r.exceptionOrNull()
                    if (err != null) {
                        msg = err.message ?: "Check failed"
                    } else if (r.getOrNull() == true) {
                        TokenStore.save(ctx, t)
                        app.hasToken = true
                        tokenInput = ""
                        msg = "Saved."
                        app.requestSync()
                    } else {
                        msg = "This token cannot write to the repository."
                    }
                }
            }) { Text("Save") }
            TextButton(onClick = { TokenStore.save(ctx, null); app.hasToken = false; msg = "Removed from this phone." }) {
                Text("Remove", color = pal.danger)
            }
            TextButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/personal-access-tokens/new")))
            }) { Text("New token") }
        }
        if (msg.isNotEmpty()) Text(msg, style = ts(14f, pal.muted))

        Spacer(Modifier.height(24.dp))
        Text("Display", style = ts(17f, pal.text, weight = FontWeight.Bold))
        Stepper("Font size", fs.roundToInt().toString(), { app.prefs.setFont(fs - 1) }, { app.prefs.setFont(fs + 1) })
        Stepper("Line height", String.format(Locale.US, "%.1f", lh), { app.prefs.setLine(lh - 0.1f) }, { app.prefs.setLine(lh + 0.1f) })
        Stepper("Side margin", app.prefs.margin.roundToInt().toString(), { app.prefs.changeMargin(app.prefs.margin - 4) }, { app.prefs.changeMargin(app.prefs.margin + 4) })
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Reading menu at bottom", style = ts(16f, pal.text), modifier = Modifier.weight(1f))
            Switch(checked = app.prefs.menuBottom, onCheckedChange = { app.prefs.useMenuBottom(it) })
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Dark mode", style = ts(16f, pal.text), modifier = Modifier.weight(1f))
            Switch(checked = app.prefs.dark, onCheckedChange = { app.prefs.useDark(it) })
        }

        Spacer(Modifier.height(24.dp))
        VoiceSection(app)

        Spacer(Modifier.height(24.dp))
        GeminiKeySection(app)

        Spacer(Modifier.height(24.dp))
        WordListSection(app)

        Spacer(Modifier.height(24.dp))
        Text("Sync", style = ts(17f, pal.text, weight = FontWeight.Bold))
        Text(status.ifEmpty { "—" }, style = ts(14f, pal.muted))
        TextButton(onClick = { app.requestSync() }) { Text("Sync now") }
        Text("Posts are saved on this phone first and sent to GitHub in the background.", style = ts(13f, pal.muted))

        Spacer(Modifier.height(24.dp))
        UpdateSection()
        Spacer(Modifier.height(40.dp))
    }
}

/** Android soon halts the app once the screen is off, and with it a download that runs in the app. */
@Composable
fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
fun VoiceSection(app: AppState) {
    val pal = LocalPalette.current
    val neural = app.reader.neural
    KeepScreenOn(neural.downloading != null)

    Text("Read aloud", style = ts(17f, pal.text, weight = FontWeight.Bold))
    Spacer(Modifier.height(8.dp))
    Chip("Phone voice", !app.reader.usesNeural) { app.prefs.useVoice("") }
    VoiceModel.entries.forEach { model ->
        Spacer(Modifier.height(14.dp))
        Text(model.title, style = ts(14f, pal.muted))
        if (neural.isReady(model)) {
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                model.voices.forEach { v -> Chip(v.label, app.prefs.voice == v.id) { app.prefs.useVoice(v.id) } }
            }
            TextButton(onClick = {
                app.reader.stop()
                if (VoiceModel.of(app.prefs.voice) == model) app.prefs.useVoice("")
                neural.delete(model)
            }) { Text("Delete", color = pal.danger) }
        } else if (neural.downloading == model) {
            Text("Downloading… ${neural.progress}%. Keep this app open.", style = ts(14f, pal.text))
        } else {
            TextButton(enabled = neural.downloading == null, onClick = {
                neural.download(model) { app.prefs.useVoice(model.voices.first().id) }
            }) { Text("Download") }
        }
    }
    if (neural.message.isNotEmpty()) Text(neural.message, style = ts(14f, pal.muted))
    Text("These voices run on this phone; nothing you read is sent anywhere. Pocket TTS: Kyutai and ummjevel, CC BY 4.0. Supertonic 3: Supertone, OpenRAIL-M.",
        style = ts(13f, pal.muted))
}

@Composable
fun GeminiKeySection(app: AppState) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    var input by remember { mutableStateOf("") }

    Text("Dictation", style = ts(17f, pal.text, weight = FontWeight.Bold))
    Text("Recordings are sent to Google Gemini. With a free key, Google may use them to improve its products. The key is stored encrypted on this phone and never synced.",
        style = ts(14f, pal.muted))
    Spacer(Modifier.height(8.dp))
    Field(input, { input = it }, "Gemini API key", password = true)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = input.isNotBlank(), onClick = { app.dictation.saveKey(input.trim()); input = "" }) { Text("Save") }
        TextButton(enabled = app.dictation.hasKey, onClick = { app.dictation.saveKey(null) }) { Text("Remove", color = pal.danger) }
        TextButton(onClick = {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        }) { Text("Get a key") }
    }
    if (app.dictation.hasKey) Text("A key is saved on this phone.", style = ts(14f, pal.muted))
}

/** Names for each work, shared with the Mac app. The chosen list is the one dictation uses. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordListSection(app: AppState) {
    val pal = LocalPalette.current
    val words = app.words
    val current = words.current
    var naming by remember { mutableStateOf<String?>(null) }   // "new" or "rename"
    var name by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    Text("Dictation word lists", style = ts(17f, pal.text, weight = FontWeight.Bold))
    Text("One name per line. To fix a name that is often misheard, add the wrong spellings after “=”.\nExample:  서연우 = 서여누, 서연호",
        style = ts(14f, pal.muted))
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        words.lists.forEach { l -> Chip(l.name, l.id == current.id) { words.select(l.id) } }
    }
    Spacer(Modifier.height(8.dp))
    key(current.id) {
        BasicTextField(
            value = current.text,
            onValueChange = { words.updateCurrent(text = it) },
            textStyle = ts(16f, pal.text, 1.6f),
            cursorBrush = SolidColor(pal.accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 260.dp)
                .clip(RoundedCornerShape(8.dp)).background(pal.panel)
                .border(1.dp, pal.border, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { name = ""; naming = "new" }) { Text("New") }
        TextButton(onClick = { name = current.name; naming = "rename" }) { Text("Rename") }
        TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = pal.danger) }
    }

    if (naming != null) AlertDialog(
        onDismissRequest = { naming = null },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                if (naming == "new") words.add(name.trim()) else words.updateCurrent(name = name.trim())
                naming = null
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = { naming = null }) { Text("Cancel") } },
        title = { Text(if (naming == "new") "New word list" else "Rename word list", style = ts(18f, pal.text, weight = FontWeight.Bold)) },
        text = { Field(name, { name = it }, "Name") },
        containerColor = pal.bg,
    )
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        confirmButton = { TextButton(onClick = { confirmDelete = false; words.removeCurrent() }) { Text("Delete", color = pal.danger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        title = { Text("Delete “${current.name}”?", style = ts(18f, pal.text, weight = FontWeight.Bold)) },
        text = { Text("It is deleted on your other devices too.", style = ts(15f, pal.text)) },
        containerColor = pal.bg,
    )
}

@Composable
fun UpdateSection() {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = remember { Updater.currentVersion(ctx) }
    var msg by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var offer by remember { mutableStateOf<Updater.Release?>(null) }
    var apk by remember { mutableStateOf<java.io.File?>(null) }

    Text("App", style = ts(17f, pal.text, weight = FontWeight.Bold))
    Text("Memo Board $current", style = ts(14f, pal.muted))
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = !working, onClick = {
            working = true
            msg = "Checking…"
            scope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { Updater.latest() } }
                working = false
                r.onSuccess { rel ->
                    if (Updater.isNewer(rel.version, current)) { msg = ""; offer = rel }
                    else msg = "You're up to date."
                }.onFailure { msg = "Update check failed: ${it.message}" }
            }
        }) { Text("Check for Updates") }
        apk?.let { f -> TextButton(onClick = { if (!Updater.install(ctx, f)) msg = "Allow installs from Memo Board, then tap Install again." }) { Text("Install") } }
    }
    if (msg.isNotEmpty()) Text(msg, style = ts(14f, pal.muted))

    offer?.let { rel ->
        AlertDialog(
            onDismissRequest = { offer = null },
            confirmButton = {
                TextButton(onClick = {
                    offer = null
                    working = true
                    msg = "Downloading…"
                    scope.launch {
                        val r = withContext(Dispatchers.IO) {
                            runCatching { Updater.download(ctx, rel) { p -> scope.launch { msg = "Downloading… $p%" } } }
                        }
                        working = false
                        r.onSuccess { f ->
                            apk = f
                            msg = if (Updater.install(ctx, f)) "" else "Allow installs from Memo Board, then tap Install."
                        }.onFailure { msg = "Update failed: ${it.message}" }
                    }
                }) { Text("Update") }
            },
            dismissButton = { TextButton(onClick = { offer = null }) { Text("Later") } },
            title = { Text("Memo Board ${rel.version} is available", style = ts(18f, pal.text, weight = FontWeight.Bold)) },
            text = {
                Text("You have $current." + if (rel.notes.isNotBlank()) "\n\n${rel.notes}" else "",
                    style = ts(15f, pal.text), modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
            },
            containerColor = pal.bg,
        )
    }
}

@Composable
fun Stepper(label: String, value: String, minus: () -> Unit, plus: () -> Unit) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = ts(16f, pal.text), modifier = Modifier.weight(1f))
        TextButton(onClick = minus) { Text("−", fontSize = 20.sp) }
        Text(value, style = ts(16f, pal.text), textAlign = TextAlign.Center, modifier = Modifier.width(48.dp))
        TextButton(onClick = plus) { Text("+", fontSize = 20.sp) }
    }
}
