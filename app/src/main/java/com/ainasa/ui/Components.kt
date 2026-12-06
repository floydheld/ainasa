package com.ainasa.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.ainasa.data.Settings
import com.ainasa.domain.ColorPreset
import com.ainasa.domain.ColorRole
import com.ainasa.domain.Themes
import com.ainasa.graph
import com.ainasa.domain.Fmt
import com.ainasa.domain.Mp3
import kotlin.random.Random

/** SPEC §14.1 colours, from a colour preset (§14.1a); [current] is the highlight colour */
data class Palette(
    val bg: Color, val text: Color, val border: Color, val header: Color, val current: Color, val dark: Boolean, val warn: Color,
) {
    /**
     * folder colours are user data. On the dark background a dark colour gets the inverse lightness
     * with the same hue (as the system's forced dark mode does with enasa), at most as light as text.
     */
    fun folder(argb: Int): Color {
        if ((argb ushr 24) == 0) return text
        val c = Color(argb).copy(alpha = 1f).let { if ((argb ushr 24) < 0xff) lerp(bg, it, ((argb ushr 24) / 255f).coerceAtLeast(0.6f)) else it }
        if (!dark) return c
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(c.toArgb(), hsl)
        if (hsl[2] >= 0.5f) return c
        hsl[2] = (1f - hsl[2]).coerceAtMost(0.72f)
        return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
    }
}

fun paletteOf(p: ColorPreset) = Palette(
    Color(p[ColorRole.BG]), Color(p[ColorRole.TEXT]), Color(p[ColorRole.BORDER]), Color(p[ColorRole.HEADER]),
    Color(p[ColorRole.HIGHLIGHT]), Themes.isDark(p[ColorRole.BG]), Color(p[ColorRole.WARN]),
)

val LightPalette = paletteOf(Themes.LIGHT)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** the running player; provided by the activity once the playback service has started */
val LocalCore = staticCompositionLocalOf<com.ainasa.playback.PlayerCore> { error("no player") }

val pal: Palette @Composable get() = LocalPalette.current

/** enasa draws borders and separators 1 px wide (2 dp while pressed) */
val hair: Dp @Composable get() = with(LocalDensity.current) { 1.toDp() }

val AppFont = FontFamily.SansSerif

/** a short window (the Flip's cover screen, split screen): lists show less per row (SPEC §14.5) */
val shortWindow: Boolean @Composable get() = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480

/** the day or night preset (following the system's dark mode) of the colour settings (SPEC §14.1a) */
@Composable
fun AinasaTheme(content: @Composable () -> Unit) {
    val st = LocalContext.current.graph.settings
    val prefs by st.prefs.collectAsState()
    val night = isSystemInDarkTheme()
    val key = listOf(prefs[Settings.K.ColorPresets], prefs[Settings.K.ThemeDay], prefs[Settings.K.ThemeNight], night)
    val p = remember(key) { paletteOf(if (night) st.nightPreset else st.dayPreset) }
    val view = LocalView.current
    SideEffect {
        val w = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.bg.toArgb()))
        androidx.core.view.WindowCompat.getInsetsController(w, view).apply {
            isAppearanceLightStatusBars = !p.dark
            isAppearanceLightNavigationBars = !p.dark
        }
    }
    val dark = p.dark
    val scheme = if (dark) darkColorScheme(background = p.bg, surface = p.bg, onSurface = p.text, onBackground = p.text, primary = p.text, outline = p.border)
    else lightColorScheme(background = p.bg, surface = p.bg, onSurface = p.text, onBackground = p.text, primary = p.text, outline = p.border)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPalette provides p, content = content)
    }
}

// ------------------------------------------------------------------ text

/**
 * text (SPEC §14.1). A single line that does not fit first shrinks (down to 85 % of [size]) and is
 * then cut in the middle with "…", so the start and the end stay visible. [maxLines] > 1 wraps
 * (two lines also shrink first) and cuts the last line at its end.
 */
@Composable
fun Txt(
    text: String, size: TextUnit = 15.sp, color: Color = pal.text, bold: Boolean = false, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start, maxLines: Int = 1, annotated: AnnotatedString? = null, weight: FontWeight? = null,
    shrink: Boolean = maxLines <= 2,
) {
    val style = TextStyle(fontFamily = AppFont, fontWeight = weight ?: if (bold) FontWeight.Bold else FontWeight.Light, fontSize = size, color = color, textAlign = align)
    val auto = if (shrink && size.isSp) TextAutoSize.StepBased((size.value * 0.85f).sp, size, 0.5.sp) else null
    val single = maxLines == 1
    val overflow = if (single) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis
    if (annotated != null) BasicText(annotated, modifier, style, overflow = overflow, softWrap = !single, maxLines = maxLines, autoSize = auto)
    else BasicText(text, modifier, style, overflow = overflow, softWrap = !single, maxLines = maxLines, autoSize = auto)
}

/** a text standing for files of several folders cycles through their colours (SPEC §14.1) */
@Composable
fun ColorTxt(
    text: String, colors: List<Int>, size: TextUnit = 19.sp, bold: Boolean = false, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start, weight: FontWeight? = null,
) {
    val p = pal
    if (colors.size <= 1) {
        Txt(text, size, colors.firstOrNull()?.let { p.folder(it) } ?: p.text, bold, modifier, align, weight = weight)
        return
    }
    val ann = remember(text, colors, p) {
        val r = Random(text.hashCode())
        var i = r.nextInt(colors.size)
        val dir = if (r.nextBoolean()) 1 else -1
        buildAnnotatedString {
            for (ch in text) {
                withStyle(SpanStyle(color = p.folder(colors[i]))) { append(ch) }
                i = ((i + dir) % colors.size + colors.size) % colors.size
            }
        }
    }
    Txt(text, size, p.text, bold, modifier, align, annotated = ann, weight = weight)
}

// ------------------------------------------------------------------ buttons

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bttn(
    text: String, modifier: Modifier = Modifier, enabled: Boolean = true, size: TextUnit = 15.sp, color: Color = pal.text,
    bold: Boolean = false, gap: Dp = 2.dp, onLong: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Box(
        modifier
            .padding(gap)
            .border(if (pressed) 2.dp else hair, pal.border)
            .combinedClickable(interactionSource = src, indication = null, enabled = enabled, onLongClick = onLong, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .alpha(if (enabled) 1f else 0.3f),
        contentAlignment = Alignment.Center,
    ) {
        Txt(text, size, color, bold, align = TextAlign.Center, maxLines = 3, weight = if (bold) null else FontWeight.Medium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IconBttn(
    res: Int, modifier: Modifier = Modifier, size: Dp = 48.dp, enabled: Boolean = true, border: Boolean = true,
    iconSize: Dp? = null, gap: Dp = 2.dp, onLong: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Box(
        modifier
            .padding(gap)
            .let { if (border) it.border(if (pressed) 2.dp else hair, pal.border) else it }
            .combinedClickable(interactionSource = src, indication = null, enabled = enabled, onLongClick = onLong, onClick = onClick)
            .height(size)
            .alpha(if (enabled) 1f else 0.2f),
        contentAlignment = Alignment.Center,
    ) {
        val tint = iconTint(res)
        if (iconSize != null) Image(painterResource(res), null, Modifier.size(iconSize), colorFilter = tint)
        else Image(painterResource(res), null, Modifier.size(size * 0.8f).padding(2.dp), colorFilter = tint)
    }
}

/** icons are drawn in the text colour (SPEC §14.1), also the logo (its outline version, `genre`) */
@Composable
fun iconTint(@Suppress("UNUSED_PARAMETER") res: Int): ColorFilter? = ColorFilter.tint(pal.text)

@Composable
fun Icon(res: Int, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Image(painterResource(res), null, modifier.size(size), colorFilter = iconTint(res))
}

@Composable
fun Check(checked: Boolean, color: Color = pal.text, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Checkbox(
        checked, onChange, enabled = enabled,
        colors = CheckboxDefaults.colors(checkedColor = color, uncheckedColor = color, checkmarkColor = pal.bg),
    )
}

@Composable
fun Sep() = HorizontalDivider(thickness = hair, color = pal.border)

@Composable
fun BarRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically, content = content)

// ------------------------------------------------------------------ song row (SPEC §14.5)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    m: Mp3, modifier: Modifier = Modifier, path: String? = null, checked: Boolean? = null, highlight: Boolean = false,
    now: Long = System.currentTimeMillis(), onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val p = pal
    Row(
        modifier
            .fillMaxWidth()
            .background(if (highlight) p.current else Color.Transparent)
            .let { if (onClick != null || onLong != null) it.combinedClickable(onLongClick = onLong) { onClick?.invoke() } else it }
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // short windows (SPEC §14.5): artist and duration, title
        if (compact) Column(Modifier.weight(1f)) {
            Row {
                Txt(m.artist, 15.sp, modifier = Modifier.weight(1f))
                Txt(Fmt.durationStr(m.duration), 15.sp, modifier = Modifier.padding(start = 10.dp))
            }
            Txt(Fmt.trackTitle(m), 15.sp, p.folder(m.color), bold = true)
        } else Column(Modifier.weight(1f)) {
            Row {
                Column(Modifier.weight(1f)) {
                    Txt(Fmt.genreWP(m), 15.sp)
                    Txt(m.artist, 15.sp)
                    Txt(Fmt.trackTitle(m), 15.sp, p.folder(m.color), bold = true)
                    Txt(Fmt.yearAlbum(m), 15.sp)
                }
                Column(Modifier.padding(start = 10.dp).widthIn(max = 180.dp), horizontalAlignment = Alignment.End) {
                    Txt(Fmt.durationStr(m.duration), 15.sp, align = TextAlign.End)
                    Txt(Fmt.ldStr(m.playInfo, now), 15.sp, align = TextAlign.End)
                    Txt(Fmt.pdStr(m.playInfo, now), 15.sp, align = TextAlign.End)
                    Txt(Fmt.pcStr(m.playInfo), 15.sp, align = TextAlign.End)
                }
            }
            if (path != null) Txt(path, 11.sp)
        }
        if (checked != null) Check(checked) { onClick?.invoke() }
    }
}

@Composable
fun SectionHeader(text: String, sub: String? = null, center: Boolean = false, onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null, trailing: @Composable (() -> Unit)? = null) {
    @OptIn(ExperimentalFoundationApi::class)
    Row(
        Modifier
            .fillMaxWidth()
            .background(pal.header)
            .let { if (onClick != null) it.combinedClickable(onLongClick = onLong ?: onClick, onClick = onClick) else it }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start,
    ) {
        Txt(text, 17.sp, bold = true, modifier = if (center) Modifier else Modifier.weight(1f), align = if (center) TextAlign.Center else TextAlign.Start)
        if (sub != null) Txt("  $sub", 14.sp)
        trailing?.invoke()
    }
}
