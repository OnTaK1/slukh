package com.ontk.musicstats

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.abs
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

fun clockText(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

enum class Glyph { PLAY, PAUSE, NEXT, PREV }

@Composable
fun TransportButton(glyph: Glyph, filled: Boolean = false, size: Int = 46, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    // непрозрачный цвет: иначе на стыке заливки и обводки видны швы
    val fg = if (filled) cs.onPrimary else lerp(cs.background, cs.onSurface, 0.9f)
    val round = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(round)
            .background(if (filled) cs.primary else cs.onSurface.copy(alpha = 0.08f))
            .then(if (filled) Modifier else Modifier.border(1.dp, cs.onSurface.copy(alpha = 0.12f), round))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size((size * 0.38f).dp)) {
            val w = this.size.width
            val h = this.size.height
            val soft = w * 0.18f // на столько скругляются углы значков
            val e = soft / 2f

            fun triangle(baseX: Float, tipX: Float) {
                val p = Path().apply {
                    moveTo(baseX, e)
                    lineTo(tipX, h / 2f)
                    lineTo(baseX, h - e)
                    close()
                }
                drawPath(p, fg)
                drawPath(p, fg, style = Stroke(width = soft, join = StrokeJoin.Round))
            }

            fun bar(x: Float, width: Float) =
                drawRoundRect(fg, Offset(x, 0f), Size(width, h), CornerRadius(width / 2f))

            when (glyph) {
                Glyph.PLAY -> triangle(w * 0.15f + e, w - e)
                Glyph.PAUSE -> {
                    bar(w * 0.1f, w * 0.28f)
                    bar(w * 0.62f, w * 0.28f)
                }
                Glyph.NEXT -> {
                    triangle(e, w * 0.7f - e)
                    bar(w * 0.8f, w * 0.2f)
                }
                Glyph.PREV -> {
                    triangle(w - e, w * 0.3f + e)
                    bar(0f, w * 0.2f)
                }
            }
        }
    }
}

/** Ползунок с квадратным бегунком и тонкой дорожкой. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SquareSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null
) {
    val cs = MaterialTheme.colorScheme
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        modifier = modifier,
        thumb = {
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(2.dp)).background(cs.primary))
        },
        track = { state ->
            val span = state.valueRange.endInclusive - state.valueRange.start
            val fraction = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
            Box(
                Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(cs.onSurface.copy(alpha = 0.16f))
            ) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(cs.primary))
            }
        }
    )
}

@Composable
fun IconBtn(ico: Ico, tint: Color = MaterialTheme.colorScheme.onSurface, size: Dp = 22.dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon24(ico, tint, size = size) }
}

/** Большая обложка: из тегов файла, а если её нет, плашка в цвет акцента. */
@Composable
fun CoverArt(uri: String, title: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val bitmap by produceState<Bitmap?>(initialValue = PlayerController.cachedCover(uri), key1 = uri) {
        value = if (uri.isEmpty()) null else PlayerController.cover(context, uri, 1000)
    }
    Box(
        modifier = modifier.clip(RoundedCornerShape(18.dp)).background(cs.primary),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            GenreIcon(null, iconSize = 140.dp, tint = cs.onPrimary.copy(alpha = 0.22f))
            Text(
                title.firstOrNull()?.uppercase().orEmpty(),
                color = cs.onPrimary,
                fontWeight = FontWeight.Black,
                style = MaterialTheme.typography.displayLarge
            )
        }
    }
}

/** Маленькая обложка для списков. */
@Composable
fun CoverThumb(uri: String, name: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = if (uri.isEmpty()) null else PlayerController.cover(context, uri, 200)
    }
    Box(
        modifier = modifier.size(size).clip(RoundedCornerShape(10.dp)).background(cs.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                name.firstOrNull()?.uppercase().orEmpty(),
                color = cs.primary,
                fontWeight = FontWeight.Black
            )
        }
    }
}

/** Положение полноэкранного плеера: 0 спрятан внизу, 1 открыт. */
object PlayerSheet {
    var progress by mutableFloatStateOf(0f)
    var dragging by mutableStateOf(false)
    var heightPx = 1f

    // где на экране мини-панель, её миниатюра и большая обложка (для превращения одного в другое)
    var miniRect by mutableStateOf<Rect?>(null)
    var thumbRect by mutableStateOf<Rect?>(null)
    var coverRect by mutableStateOf<Rect?>(null)
    var content: LayoutCoordinates? = null

    /** Обложка сейчас летит между миниатюрой и большим местом. */
    val morphing: Boolean
        get() = progress < 0.999f && thumbRect != null && coverRect != null

    fun drag(dy: Float) {
        // верх плеера идёт точно за пальцем: путь равен расстоянию от мини-панели до верха
        val travel = miniRect?.top ?: heightPx
        progress = (progress - dy / travel.coerceAtLeast(1f)).coerceIn(0f, 1f)
    }

    /** Палец отпущен: быстрый взмах решает сам, иначе смотрим, далеко ли утянули. */
    fun release(velocity: Float) {
        Overlay.playerOpen = when {
            velocity < -800f -> true
            velocity > 800f -> false
            Overlay.playerOpen -> progress > 0.75f
            else -> progress > 0.25f
        }
        dragging = false
    }
}

/** Вертикальное перетаскивание, которое открывает и закрывает плеер. */
@Composable
private fun Modifier.playerDrag(): Modifier = draggable(
    state = rememberDraggableState { PlayerSheet.drag(it) },
    orientation = Orientation.Vertical,
    onDragStarted = { PlayerSheet.dragging = true },
    onDragStopped = { PlayerSheet.release(it) }
)

/** Показывает плеер поверх экрана и плавно доводит его до нужного положения. */
@Composable
fun PlayerSheetHost() {
    LaunchedEffect(Overlay.playerOpen, PlayerSheet.dragging) {
        if (!PlayerSheet.dragging) {
            animate(
                PlayerSheet.progress,
                if (Overlay.playerOpen) 1f else 0f,
                animationSpec = tween(360, easing = FastOutSlowInEasing)
            ) { value, _ -> PlayerSheet.progress = value }
        }
    }
    val shown by remember {
        derivedStateOf { Overlay.playerOpen || PlayerSheet.dragging || PlayerSheet.progress > 0f }
    }
    if (shown) {
        // внешний слой обрезает плеер по растущей карточке, внутренний едет вместе с её верхом
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val from = PlayerSheet.miniRect
                if (from != null) {
                    val p = PlayerSheet.progress
                    val rect = lerp(from, Rect(0f, 0f, size.width, size.height), p)
                    shape = CardOutline(rect, 16.dp.toPx() * (1f - p))
                    clip = true
                    alpha = (p * 5f).coerceIn(0f, 1f)
                }
            }
        ) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val from = PlayerSheet.miniRect
                        val rest = 1f - PlayerSheet.progress
                        translationY = rest * (from?.top ?: size.height)
                    }
                    .onGloballyPositioned { PlayerSheet.content = it }
            ) {
                PlayerScreen { Overlay.playerOpen = false }
            }
        }
        FlyingCover()
    }
}

private class CardOutline(private val rect: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

/** Обложка, которая вырастает из миниатюры мини-панели в большую и обратно. */
@Composable
private fun FlyingCover() {
    val morphing by remember { derivedStateOf { PlayerSheet.morphing } }
    val target = PlayerSheet.coverRect
    if (!morphing || target == null) return
    val density = LocalDensity.current
    val width = with(density) { target.width.toDp() }
    CoverArt(
        PlayerController.currentUri,
        PlayerController.title,
        Modifier
            .size(width)
            .graphicsLayer {
                val from = PlayerSheet.thumbRect ?: return@graphicsLayer
                val p = PlayerSheet.progress
                val rect = lerp(from, target, p)
                val scale = rect.width / target.width.coerceAtLeast(1f)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = rect.left
                translationY = rect.top
                shape = RoundedCornerShape((10f + 8f * p).dp.toPx() / scale.coerceAtLeast(0.01f))
                clip = true
            }
    )
}

/**
 * Пейджер по очереди, синхронный с плеером: долистал пальцем, трек переключился;
 * трек сменился сам или кнопкой, пейджер доехал до него.
 */
@Composable
private fun rememberQueuePager(): PagerState {
    val index = PlayerController.currentIndex
    val pagerState = rememberPagerState(initialPage = index.coerceAtLeast(0)) { PlayerController.queue.size }
    var byUser by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState) {
        pagerState.interactionSource.interactions.collect { if (it is DragInteraction.Start) byUser = true }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && byUser && abs(pagerState.currentPageOffsetFraction) < 0.01f) {
                byUser = false
                val page = pagerState.currentPage
                // на один вперёд идём как кнопкой «следующий»: это правильно работает и во время перехода
                if (page == PlayerController.currentIndex + 1) PlayerController.next()
                else PlayerController.seekToIndex(page)
            }
        }
    }
    LaunchedEffect(index) {
        if (index < 0 || index == pagerState.currentPage) return@LaunchedEffect
        if (!pagerState.isScrollInProgress) byUser = false
        if (abs(index - pagerState.currentPage) > 3) pagerState.scrollToPage(index)
        else pagerState.animateScrollToPage(index, animationSpec = tween(380, easing = FastOutSlowInEasing))
    }
    return pagerState
}

/** Панель плеера над нижним меню. Видна на всех вкладках, пока играет трек из библиотеки. */
@Composable
fun MiniBar(onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val thumbPx = with(LocalDensity.current) { 42.dp.toPx() }
    DisposableEffect(Unit) {
        onDispose {
            PlayerSheet.miniRect = null
            PlayerSheet.thumbRect = null
        }
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .onGloballyPositioned { PlayerSheet.miniRect = it.boundsInRoot() }
            .clip(RoundedCornerShape(16.dp))
            .playerDrag()
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline)
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val pagerState = rememberQueuePager()
            HorizontalPager(
                state = pagerState,
                pageSpacing = 16.dp,
                modifier = Modifier.weight(1f).onGloballyPositioned {
                    val r = it.boundsInRoot()
                    val top = r.center.y - thumbPx / 2f
                    PlayerSheet.thumbRect = Rect(r.left, top, r.left + thumbPx, top + thumbPx)
                }
            ) { page ->
                val item = PlayerController.queue.getOrNull(page)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CoverThumb(item?.uri.orEmpty(), item?.title.orEmpty(), 42.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            item?.title.orEmpty().ifEmpty { "Без названия" },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            item?.artist.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            TransportButton(Glyph.PREV, size = 40) { PlayerController.previous() }
            TransportButton(if (PlayerController.isPlaying) Glyph.PAUSE else Glyph.PLAY, filled = true, size = 42) {
                PlayerController.toggle()
            }
            TransportButton(Glyph.NEXT, size = 40) { PlayerController.next() }
        }
    }
}

/** Свайп по странице: вправо предыдущий трек, влево следующий. */
private fun Modifier.swipeTracks(): Modifier = pointerInput(Unit) {
    var total = 0f
    detectHorizontalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = {
            if (total > 140f) PlayerController.previous() else if (total < -140f) PlayerController.next()
        },
        onHorizontalDrag = { _, dx -> total += dx }
    )
}

@Composable
private fun Segment(ico: Ico, label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) cs.primary else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = if (selected) 12.dp else 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon24(ico, if (selected) cs.onPrimary else cs.onSurface, size = 18.dp)
        if (selected) {
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = cs.onPrimary,
                maxLines = 1
            )
        }
    }
}

private fun sharePlaying(context: Context) {
    val text = "${PlayerController.artist} — ${PlayerController.title}"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Поделиться"))
}

/**
 * Полноэкранный плеер. Сверху три режима: обложка, текст, переходы.
 * Очередь открывается кнопкой слева внизу, свайп по обложке переключает треки.
 */
@Composable
fun PlayerScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val db = remember { StatsDb.get(context) }
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 обложка, 1 текст, 2 переходы
    var queueOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var eqOpen by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    var seekValue by remember { mutableFloatStateOf(0f) }
    var favTick by remember { mutableIntStateOf(0) }

    BackHandler { onClose() }
    LaunchedEffect(Unit) { PlayerController.connect(context) }
    LaunchedEffect(PlayerController.currentUri, mode) {
        while (true) {
            if (!seeking) position = PlayerController.positionMs()
            delay(if (mode == 1) 150L else 400L)
        }
    }

    val duration = PlayerController.durationMs
    val range = maxOf(1f, duration.toFloat())
    val queue = PlayerController.queue
    val current = queue.getOrNull(PlayerController.currentIndex)
    val next = queue.getOrNull(PlayerController.currentIndex + 1)
    val isFav = remember(current?.key, favTick) { current?.key?.let { it.isNotEmpty() && db.isFavorite(it) } ?: false }

    if (queueOpen) {
        QueueSheet(onDismiss = { queueOpen = false }, onTransitions = {
            queueOpen = false
            mode = 2
        })
    }
    if (eqOpen) EqualizerDialog { eqOpen = false }
    if (settingsOpen) {
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("Настройки плеера") },
            text = { Column(modifier = Modifier.verticalScroll(rememberScrollState())) { PlaybackSettingsContent() } },
            confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("Готово") } }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.playerDrag(),
        color = cs.background,
        contentColor = cs.onBackground
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBtn(Ico.CHEVRON_DOWN, onClick = onClose)
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, cs.outline, RoundedCornerShape(50))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Segment(Ico.IMAGE, "Обложка", mode == 0) { mode = 0 }
                    Segment(Ico.TEXT, "Текст", mode == 1) { mode = 1 }
                    Segment(Ico.SLIDERS, "Переходы", mode == 2) { mode = 2 }
                }
                Spacer(modifier = Modifier.weight(1f))
                IconBtn(Ico.GEAR) { settingsOpen = true }
            }

            if (!PlayerController.hasMedia) {
                Spacer(modifier = Modifier.height(40.dp))
                Text("Ничего не играет. Выбери трек на вкладке «Музыка».", color = cs.onSurfaceVariant)
                return@Column
            }

            if (mode == 2) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) { TransitionEditor(current, next) }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TransportButton(Glyph.PREV, size = 46) { PlayerController.previous() }
                    Spacer(modifier = Modifier.width(12.dp))
                    TransportButton(
                        if (PlayerController.isPlaying) Glyph.PAUSE else Glyph.PLAY, filled = true, size = 54
                    ) { PlayerController.toggle() }
                    Spacer(modifier = Modifier.width(12.dp))
                    TransportButton(Glyph.NEXT, size = 46) { PlayerController.next() }
                }
            } else {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (mode == 0) {
                        CoverPager(queue)
                    } else {
                        LyricsPane(current, position)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().swipeTracks(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedContent(
                        targetState = Triple(
                            PlayerController.currentIndex, PlayerController.title, PlayerController.artist
                        ),
                        contentKey = { it.first },
                        transitionSpec = {
                            val dir = if (targetState.first >= initialState.first) 1 else -1
                            (slideInHorizontally(tween(300)) { dir * it / 3 } + fadeIn(tween(300))) togetherWith
                                    (slideOutHorizontally(tween(300)) { -dir * it / 3 } + fadeOut(tween(180)))
                        },
                        modifier = Modifier.weight(1f).clipToBounds(),
                        label = "track"
                    ) { (_, trackTitle, trackArtist) ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                trackTitle.ifEmpty { "Без названия" },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                trackArtist,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable {
                                val c = current
                                if (c != null && c.key.isNotEmpty()) {
                                    if (isFav) db.removeFavorite(c.key)
                                    else db.addFavorite(c.key, c.artist, c.title, context.packageName)
                                    favTick++
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon24(
                            Ico.HEART,
                            if (isFav) cs.primary else cs.onSurfaceVariant,
                            size = 28.dp,
                            filled = isFav,
                            hole = cs.background
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        clockText(if (seeking) seekValue.toLong() else position),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                    SquareSlider(
                        value = (if (seeking) seekValue else position.toFloat()).coerceIn(0f, range),
                        onValueChange = {
                            seeking = true
                            seekValue = it
                        },
                        onValueChangeFinished = {
                            PlayerController.seekTo(seekValue.toLong())
                            position = seekValue.toLong()
                            seeking = false
                        },
                        valueRange = 0f..range,
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                    )
                    Text(
                        clockText(duration),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconBtn(
                        Ico.SHUFFLE,
                        tint = if (PlayerController.shuffled) cs.primary else cs.onSurface,
                        size = 26.dp
                    ) { PlayerController.shuffleRest() }
                    TransportButton(Glyph.PREV, size = 52) { PlayerController.previous() }
                    TransportButton(
                        if (PlayerController.isPlaying) Glyph.PAUSE else Glyph.PLAY, filled = true, size = 68
                    ) { PlayerController.toggle() }
                    TransportButton(Glyph.NEXT, size = 52) { PlayerController.next() }
                    Box(contentAlignment = Alignment.Center) {
                        val repeatOn = PlayerController.repeatMode != Player.REPEAT_MODE_OFF
                        IconBtn(Ico.REPEAT, tint = if (repeatOn) cs.primary else cs.onSurface, size = 26.dp) {
                            PlayerController.cycleRepeat()
                        }
                        if (PlayerController.repeatMode == Player.REPEAT_MODE_ONE) {
                            Text("1", fontSize = 9.sp, fontWeight = FontWeight.Black, color = cs.primary)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { queueOpen = true }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon24(Ico.QUEUE, cs.onSurface, size = 22.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        MonoLabel("очередь · ${queue.size}")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { eqOpen = true }) { Text("Эквалайзер") }
                        IconBtn(Ico.SHARE) { sharePlaying(context) }
                        IconBtn(Ico.SLIDERS, tint = cs.primary) { mode = 2 }
                    }
                }
            }
        }
    }
}

/** Обложки очереди: листаются пальцем, а кнопки и автопереход прокручивают их сами. */
@Composable
private fun CoverPager(queue: List<QueueItem>) {
    val pagerState = rememberQueuePager()

    BoxWithConstraints(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth * 0.86f, maxHeight)
        DisposableEffect(Unit) { onDispose { PlayerSheet.coverRect = null } }
        Box(
            Modifier.size(side).onGloballyPositioned { place ->
                PlayerSheet.content?.takeIf { it.isAttached }?.let {
                    PlayerSheet.coverRect = it.localBoundingBoxOf(place, clipBounds = false)
                }
            }
        )
        HorizontalPager(
            state = pagerState,
            pageSize = PageSize.Fixed(side),
            contentPadding = PaddingValues(horizontal = (maxWidth - side) / 2),
            pageSpacing = 12.dp,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxWidth().height(side)
                .graphicsLayer { alpha = if (PlayerSheet.morphing) 0f else 1f }
        ) { page ->
            val item = queue.getOrNull(page)
            CoverArt(
                item?.uri.orEmpty(),
                item?.title.orEmpty(),
                Modifier.size(side).graphicsLayer {
                    val offset = abs(
                        pagerState.currentPage - page + pagerState.currentPageOffsetFraction
                    ).coerceIn(0f, 1f)
                    scaleX = 1f - 0.14f * offset
                    scaleY = scaleX
                    alpha = 1f - 0.55f * offset
                }
            )
        }
    }
}

/** Шторка «Очередь»: что играет дальше, перейти к треку, убрать, настройка переходов. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(onDismiss: () -> Unit, onTransitions: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val queue = PlayerController.queue
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = cs.surface) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Очередь",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.weight(1f)
                )
                IconBtn(Ico.SHUFFLE, tint = if (PlayerController.shuffled) cs.primary else cs.onSurface) {
                    PlayerController.shuffleRest()
                }
                Box(modifier = Modifier.width(1.dp).height(22.dp).background(cs.outline))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onTransitions)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon24(Ico.SLIDERS, cs.onSurface, size = 20.dp)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Настройка переходов", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(modifier = Modifier.heightIn(max = 480.dp)) {
                itemsIndexed(queue, key = { _, q -> "${q.index}|${q.uri}" }) { i, q ->
                    val isCurrent = i == PlayerController.currentIndex
                    // в очереди показываем только уже посчитанное, чтобы не анализировать весь список
                    val db = StatsDb.get(LocalContext.current)
                    val known = remember(q.key) { db.analysisFor(q.key)?.label }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { PlayerController.jumpTo(i) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                            if (isCurrent) Icon24(Ico.BARS, cs.primary, size = 18.dp)
                        }
                        CoverThumb(q.uri, q.title, 50.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                q.title,
                                fontWeight = if (isCurrent) FontWeight.Black else FontWeight.SemiBold,
                                color = if (isCurrent) cs.primary else cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                listOfNotNull(q.artist, known).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!isCurrent) IconBtn(Ico.CLOSE, tint = cs.onSurfaceVariant, size = 18.dp) {
                            PlayerController.removeAt(i)
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun TrackCard(item: QueueItem, caption: String, actionLabel: String? = null, onAction: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val analysis = rememberAnalysis(item.key, item.uri)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline)
    ) {
        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverThumb(item.uri, item.title, 46.dp)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                MonoLabel(caption)
                Text(item.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    item.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    analysis?.label ?: "BPM и тональность…",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary
                )
            }
            if (actionLabel != null) {
                TextButton(onClick = onAction) { Text(actionLabel) }
            } else {
                Text(
                    clockText(item.durationMs),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

/** Выбор следующего трека (пары) для настройки перехода. */
@Composable
fun PairPicker(onDone: () -> Unit) {
    val context = LocalContext.current
    val db = remember { StatsDb.get(context) }
    var query by remember { mutableStateOf("") }
    val queue = PlayerController.queue
    val cur = PlayerController.currentIndex
    val results = remember(query) {
        if (query.isBlank()) emptyList() else db.libraryTracks(query, LibrarySort.ARTIST, 30)
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Следующий трек") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Поиск в библиотеке") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (query.isBlank()) {
                    MonoLabel("из очереди")
                    queue.filter { it.index != cur }.take(40).forEach { q ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    PlayerController.moveToNext(q.index)
                                    onDone()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverThumb(q.uri, q.title, 40.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(q.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(q.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    results.forEach { t ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    PlayerController.playNext(context, t)
                                    onDone()
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverThumb(t.uri, t.title, 40.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(t.artists, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDone) { Text("Закрыть") } }
    )
}

/** Текст песни: из базы (найденный в интернете или вставленный вручную). */
@Composable
private fun LyricsPane(current: QueueItem?, positionMs: Long) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val db = remember { StatsDb.get(context) }
    val scope = rememberCoroutineScope()
    val key = current?.key.orEmpty()
    var tick by remember { mutableIntStateOf(0) }
    var status by remember(key) { mutableStateOf<String?>(null) }
    var pasteDialog by remember { mutableStateOf(false) }
    var pasted by remember { mutableStateOf("") }
    val data = remember(key, tick) { if (key.isEmpty()) null else db.lyricsFor(key) }

    if (current == null || key.isEmpty()) {
        Text("Для этого трека нет данных.", color = cs.onSurfaceVariant)
        return
    }

    if (pasteDialog) {
        AlertDialog(
            onDismissRequest = { pasteDialog = false },
            title = { Text("Текст песни") },
            text = {
                OutlinedTextField(
                    value = pasted,
                    onValueChange = { pasted = it },
                    label = { Text("Вставь текст (можно с метками [мм:сс.xx])") },
                    modifier = Modifier.fillMaxWidth().height(260.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (pasted.isNotBlank()) {
                        db.saveLyrics(key, Lyrics.fromPasted(pasted), "manual")
                        tick++
                    }
                    pasteDialog = false
                    pasted = ""
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { pasteDialog = false }) { Text("Отмена") } }
        )
    }

    if (data == null) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text("Текста пока нет.", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Slukh может поискать текст в открытой базе lrclib.net. При поиске туда уходят " +
                        "имя исполнителя, название и длительность трека. Или вставь текст сам.",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    status = "Ищу…"
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            Lyrics.fetchOnline(
                                current.artist.substringBefore(','), current.title, "", current.durationMs / 1000
                            )
                        }
                        if (res != null) {
                            db.saveLyrics(key, res, "lrclib")
                            tick++
                        } else {
                            status = "Не нашёл текст."
                        }
                    }
                }, shape = PillShape) { Text("Найти онлайн") }
                OutlinedButton(onClick = { pasteDialog = true }, shape = PillShape) { Text("Вставить свой") }
            }
            status?.let {
                Spacer(modifier = Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
        return
    }

    val lines = remember(data) { if (data.synced != null) Lyrics.parseLrc(data.synced) else emptyList() }
    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (lines.isNotEmpty()) {
                SyncedLyrics(lines, positionMs)
            } else {
                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Text(data.plain.orEmpty(), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        Row {
            TextButton(onClick = { pasteDialog = true }) { Text("Заменить") }
            TextButton(onClick = {
                db.deleteLyrics(key)
                tick++
            }) { Text("Удалить") }
        }
    }
}

/** Синхронный текст: активная строка держится по центру, нажатие на строку перематывает к ней. */
@Composable
private fun SyncedLyrics(lines: List<LyricLine>, positionMs: Long) {
    val cs = MaterialTheme.colorScheme
    val state = remember(lines) { LazyListState() }
    var held by remember(lines) { mutableStateOf(false) } // пользователь листает сам
    val currentLine = lines.indexOfLast { it.timeMs <= positionMs + 250 }

    LaunchedEffect(state) {
        state.interactionSource.interactions.collectLatest {
            if (it is DragInteraction.Start) {
                held = true
            } else if (it is DragInteraction.Stop || it is DragInteraction.Cancel) {
                delay(3000)
                held = false
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val half = maxHeight / 2
        LaunchedEffect(state, currentLine, held, half) {
            if (held || currentLine < 0) return@LaunchedEffect
            fun find() = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == currentLine }
            var item = find()
            if (item == null) {
                state.scrollToItem(currentLine)
                withFrameNanos { }
                item = find()
            }
            val found = item ?: return@LaunchedEffect
            val info = state.layoutInfo
            val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
            state.animateScrollBy(
                (found.offset + found.size / 2 - viewportCenter).toFloat(),
                tween(520, easing = FastOutSlowInEasing)
            )
        }

        LazyColumn(
            state = state,
            contentPadding = PaddingValues(vertical = half),
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(lines) { i, line ->
                val active = i == currentLine
                val scale by animateFloatAsState(if (active) 1f else 0.9f, tween(320), label = "scale")
                val fade by animateFloatAsState(if (active) 1f else 0.45f, tween(320), label = "fade")
                val color by animateColorAsState(
                    if (active) cs.primary else cs.onSurface, tween(320), label = "color"
                )
                Text(
                    line.text.ifEmpty { " " },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = color,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            held = false
                            PlayerController.seekTo(line.timeMs)
                        }
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            scaleX = scale
                            scaleY = scale
                            alpha = fade
                        }
                        .padding(vertical = 8.dp)
                )
            }
        }
    }
}

/** Содержимое настроек переходов: используется и в Настройках, и в окне настроек плеера. */
@Composable
fun PlaybackSettingsContent() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val seconds = listOf(3, 6, 9, 12)
    var eqOpen by remember { mutableStateOf(false) }
    if (eqOpen) EqualizerDialog { eqOpen = false }
    Column {
        OutlinedButton(onClick = { eqOpen = true }, shape = PillShape) { Text("Эквалайзер") }
        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = AppSettings.crossfadeEnabled,
                onCheckedChange = { AppSettings.setCrossfadeEnabled(context, it) }
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text("Плавный переход", modifier = Modifier.weight(1f))
        }
        if (AppSettings.crossfadeEnabled) {
            Spacer(modifier = Modifier.height(10.dp))
            MonoLabel("длительность")
            Spacer(modifier = Modifier.height(6.dp))
            Pills(seconds.map { "$it с" }, seconds.indexOf(AppSettings.crossfadeSec).coerceAtLeast(0)) {
                AppSettings.setCrossfadeSec(context, seconds[it])
            }
            Spacer(modifier = Modifier.height(10.dp))
            MonoLabel("тип")
            Spacer(modifier = Modifier.height(6.dp))
            Pills(
                TransitionCurve.entries.take(3).map { it.label },
                AppSettings.crossfadeCurve.coerceIn(0, 2)
            ) { AppSettings.setCrossfadeCurve(context, it) }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "Свой переход для двух конкретных треков: открой плеер, режим «Переходы» сверху. " +
                    "Можно начать переход с любого места трека и выбрать, с какого места стартует следующий.",
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant
        )
    }
}

/** Панель настроек: переходы между треками. */
@Composable
fun PlaybackSettingsPanel() {
    Panel {
        MonoLabel("переходы между треками")
        Spacer(modifier = Modifier.height(10.dp))
        PlaybackSettingsContent()
    }
}