package com.avafli.avaflisdk.ui.v2

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.avafli.avaflisdk.R
import com.avafli.avaflisdk.domain.Milestone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.util.Locale

//
// Design system for the V2 experience — tokens, fonts, and ladder math, ported
// 1:1 from the iOS AvafliV2Theme.swift (Joe's Figma Avafli-High-V2). Everything is
// intentionally HARDCODED to the design except the publisher-configurable
// primary color: publishers can customize ONLY logo, prize image, primary color.
//

// MARK: - Colors (Figma design tokens)

internal object AvafliV2Color {
    /** background/primary — the drawer + tile background ("gunmetal"). */
    val gunmetal = Color(0xFF1D2330)

    /** black (deep charcoal) — header circle buttons. */
    val deepCharcoal = Color(0xFF0B0D12)

    /** Modal panel background. */
    val panel = Color(0xFF141519)

    /** Modal hairline border. */
    val panelBorder = Color(0xFF515151)

    /** Avafli brand blue — the DEFAULT primary when a publisher hasn't set one. */
    val avafliBlue = Color(0xFF268FFF)

    val textPrimary = Color.White
    val textSecondary = Color.White.copy(alpha = 0.75f)
    val textTertiary = Color.White.copy(alpha = 0.6f)
    val foregroundSecondary = Color.White.copy(alpha = 0.5f)
}

/**
 * The publisher's primary color (branding.primaryColor) with the Avafli-blue default.
 * Drives: CTA buttons, streak-tile outlines/glow, accent text, power-up tiles.
 */
internal fun avafliV2Accent(hex: String?): Color {
    if (hex.isNullOrBlank()) return AvafliV2Color.avafliBlue
    var h = hex.trim()
    if (h.startsWith("#")) h = h.substring(1)
    if (h.length != 6) return AvafliV2Color.avafliBlue
    return try {
        Color(0xFF000000 or h.toLong(16))
    } catch (_: Exception) {
        AvafliV2Color.avafliBlue
    }
}

// MARK: - Fonts (Inter + Oswald, bundled in res/font)

internal object AvafliV2Font {
    val interFamily = FontFamily(
        Font(R.font.avafli_inter_regular, FontWeight.Normal),
        Font(R.font.avafli_inter_medium, FontWeight.Medium),
        Font(R.font.avafli_inter_semibold, FontWeight.SemiBold),
        Font(R.font.avafli_inter_bold, FontWeight.Bold),
        Font(R.font.avafli_inter_extrabold, FontWeight.ExtraBold),
        Font(R.font.avafli_inter_black, FontWeight.Black),
    )

    val oswaldFamily = FontFamily(
        Font(R.font.avafli_oswald_medium, FontWeight.Medium),
        Font(R.font.avafli_oswald_bold, FontWeight.Bold),
    )

    fun inter(
        size: TextUnit,
        weight: FontWeight = FontWeight.Normal,
        tracking: TextUnit = TextUnit.Unspecified,
        color: Color = Color.Unspecified,
        textAlign: TextAlign = TextAlign.Unspecified,
        lineHeight: TextUnit = TextUnit.Unspecified,
    ): TextStyle = TextStyle(
        fontFamily = interFamily,
        fontSize = size,
        fontWeight = weight,
        letterSpacing = tracking,
        color = color,
        textAlign = textAlign,
        lineHeight = lineHeight,
    )

    fun oswald(
        size: TextUnit,
        bold: Boolean = false,
        color: Color = Color.Unspecified,
    ): TextStyle = TextStyle(
        fontFamily = oswaldFamily,
        fontSize = size,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        color = color,
    )
}

// MARK: - Number formatting ("1,000" grouping, like iOS .formatted())

internal fun Int.avafliFormatted(): String =
    NumberFormat.getIntegerInstance(Locale.US).format(this.toLong())

// MARK: - Prize text derivation (capture strip / prize card / winner claim)

/**
 * Shared prize-derived copy rules (mirrors iOS AvafliV2PrizeText): cash prizes
 * read "$1,000.00 CASH PRIZE"; other prizes read "Win a {Description}" with an
 * optional value line that is suppressed when the description already states
 * the amount.
 */
internal object AvafliV2PrizeText {
    fun isCash(description: String): Boolean =
        description.isEmpty() || description.lowercase().contains("cash")

    /**
     * "a" vs "an", keyed off the LEADING token: "$500 Amazon…" reads
     * "a five-hundred…", so any non-letter start takes "a"; only a leading
     * vowel sound takes "an". No article ("") when the description is a COUNT
     * ("5,000 Gems" → "Win 5,000 Gems") or already carries one ("A Trip…").
     */
    fun article(description: String): String {
        val trimmed = description.trim()
        val firstWord = trimmed.split(Regex("\\s+")).firstOrNull() ?: ""
        if (firstWord.lowercase() in setOf("a", "an", "the")) return ""
        if (Regex("^[0-9][0-9,.]*\\+?$").matches(firstWord)) return ""
        val first = trimmed.firstOrNull() ?: return "a"
        if (!first.isLetter()) return "a"
        return if ("AEIOU".contains(first.uppercaseChar())) "an" else "a"
    }

    /**
     * The prize's name with any leading "Win " stripped ("Win a Trip to
     * Italy" → "a Trip to Italy"), so copy that supplies its own verb or
     * article never reads "Win Win …" or "You've won: Win …".
     */
    fun prizeName(description: String): String =
        description.trim().replace(Regex("^[Ww][Ii][Nn]\\s+"), "").trim()

    /** "Win a PlayStation 5" / "Win an iPhone" / "Win 5,000 Gems". */
    fun winText(description: String): String {
        val name = prizeName(description)
        val a = article(name)
        return if (a.isEmpty()) "Win $name" else "Win $a $name"
    }

    /**
     * The winner splash headline ("You've won: …"): cash → "$1,000.00 CASH
     * PRIZE"; other → "A Trip to Italy" / "An iPhone 16" / "15,000 GEMS" (no
     * article for a count or when the name already carries one).
     */
    fun wonHeadline(description: String, value: Int): String {
        if (isCash(description)) return "$${value.avafliFormatted()}.00 CASH PRIZE"
        val name = prizeName(description)
        val a = article(name)
        if (a.isNotEmpty()) return "${a.replaceFirstChar { it.uppercaseChar() }} $name"
        // A name carrying its own article ("a Trip to Italy", after the "Win "
        // strip) starts the headline, so that word is capitalised; a count
        // ("15,000 GEMS") keeps its casing.
        val firstWord = name.split(Regex("\\s+")).firstOrNull() ?: ""
        return if (firstWord.lowercase() in setOf("a", "an", "the")) {
            firstWord.replaceFirstChar { it.uppercaseChar() } + name.substring(firstWord.length)
        } else {
            name
        }
    }

    /**
     * The prize as it reads mid-sentence in "I just won {this} in {app}!":
     * cash → "$1,000.00 in cash"; other → "a $500 Amazon Gift Card" /
     * "an iPhone 16" / "15,000 GEMS"; a name that starts with A/An/The has
     * that word lowercased.
     */
    fun wonShareText(description: String, value: Int): String {
        if (isCash(description)) return "$${value.avafliFormatted()}.00 in cash"
        val name = prizeName(description)
        val a = article(name)
        if (a.isNotEmpty()) return "$a $name"
        val firstWord = name.split(Regex("\\s+")).firstOrNull() ?: ""
        return if (firstWord.lowercase() in setOf("a", "an", "the")) {
            firstWord.lowercase() + name.substring(firstWord.length)
        } else {
            name
        }
    }

    /**
     * Whether the "$X.00 VALUE!" line should render (redundant when the prize
     * name already states the amount, e.g. "$500 Amazon Gift Card").
     */
    fun showsValueLine(description: String, value: Int): Boolean =
        value > 0 &&
            !description.contains("$${value.avafliFormatted()}") &&
            !description.contains("$$value")

    /**
     * The Day-1 capture strip headline: cash → "$1,000.00 CASH PRIZE";
     * other → "Win a $500 Amazon Gift Card". (The winner splash uses
     * [wonHeadline]; the share line uses [wonShareText].)
     */
    fun stripHeadline(description: String, value: Int): String =
        if (isCash(description)) {
            "$${value.avafliFormatted()}.00 CASH PRIZE"
        } else {
            winText(description)
        }
}

// MARK: - Ladder math (mirrors the backend exactly)

internal object AvafliV2Ladder {
    /**
     * Explicit ladder values cover days 1..ladder.size; beyond that the daily
     * increment is the bonusEntries of the LATEST passed milestone (the
     * "+25 EVERY DAY!" accelerators). No milestones → flat at the ladder top.
     */
    fun entries(day: Int, ladder: List<Int>, milestones: List<Milestone>?): Int {
        if (ladder.isEmpty()) return 10
        if (day <= ladder.size) return ladder[(day - 1).coerceAtLeast(0)]
        val ms = (milestones ?: emptyList()).sortedBy { it.day }
        var value = ladder[ladder.size - 1]
        for (d in (ladder.size + 1)..day) {
            var rate = 0
            for (m in ms) {
                if (m.day < d) rate = m.bonusEntries
            }
            value += rate
        }
        return value
    }
}

// MARK: - Remote images (logo / prize art / avatars) — dependency-free loader

private val avafliImageCache = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
        size > 12
}

/** Already-decoded bitmap for [url], or null when it has never been loaded. */
internal fun avafliCachedImage(url: String): ImageBitmap? =
    synchronized(avafliImageCache) { avafliImageCache[url] }

/**
 * Fetches + decodes [url] off the main thread into the shared LRU cache.
 * Returns null on any failure (callers render their fallback). A cache hit
 * returns without touching the network, so this is safe to call repeatedly.
 */
internal suspend fun avafliLoadRemoteImage(url: String): ImageBitmap? {
    avafliCachedImage(url)?.let { return it }
    return withContext(Dispatchers.IO) {
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = true
            connection.inputStream.use { stream ->
                android.graphics.BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }?.also { bitmap ->
                synchronized(avafliImageCache) { avafliImageCache[url] = bitmap }
            }
        } catch (_: Exception) {
            null
        }
    }
}

/**
 * Load outcome for a remote image, so a display site can tell "still loading"
 * (dark placeholder) apart from "broken" (bundled fallback) — and whether the
 * bytes were already warm, which decides fade vs. no fade.
 */
internal data class AvafliV2RemoteImageState(
    val bitmap: ImageBitmap? = null,
    val failed: Boolean = false,
    /**
     * True when [bitmap] was already decoded at the first composition (the
     * warm path — [AvafliV2ImageWarmer] normally gets there first), so it paints
     * with the rest of its container instead of fading in.
     */
    val wasWarm: Boolean = false,
)

/**
 * Loads a remote bitmap off the main thread with a tiny in-memory LRU cache,
 * reporting loading / loaded / failed so callers can place a placeholder and a
 * fallback correctly.
 */
@Composable
internal fun rememberAvafliRemoteImageState(url: String?): AvafliV2RemoteImageState {
    val state by produceState(
        initialValue = url?.let { cached ->
            avafliCachedImage(cached)?.let { AvafliV2RemoteImageState(it, wasWarm = true) }
        } ?: AvafliV2RemoteImageState(),
        key1 = url,
    ) {
        if (url.isNullOrBlank()) {
            value = AvafliV2RemoteImageState()
            return@produceState
        }
        if (value.bitmap != null) return@produceState
        val bitmap = avafliLoadRemoteImage(url)
        value = AvafliV2RemoteImageState(bitmap = bitmap, failed = bitmap == null)
    }
    return state
}

/**
 * Loads a remote bitmap off the main thread with a tiny in-memory LRU cache.
 * Returns null while loading / on failure (callers render their fallback).
 */
@Composable
internal fun rememberAvafliRemoteImage(url: String?): ImageBitmap? =
    rememberAvafliRemoteImageState(url).bitmap

// MARK: - Remote-image prewarming (publisher prize art + logo)

/** Fade-in for a remote image whose bytes arrive after its container painted. */
internal const val Avafli_IMAGE_FADE_MS = 200

/**
 * Decodes the publisher's remote art into the shared image cache ahead of the
 * drawer opening, so the prize card paints its art on its FIRST frame instead
 * of popping in a beat after everything else.
 *
 * This is the remote-image sibling of [AvafliV2GifAssets.prewarm]: the SDK
 * learns `prizeImageUrl` / `branding.logoUrl` at registration and on every
 * giveaway refresh, long before the experience is presented, which is exactly
 * the moment to pay the download. Fire-and-forget — a failure just means the
 * display site loads it normally.
 */
internal object AvafliV2ImageWarmer {

    /** URLs already warmed (or in flight) — a repeated refresh is a no-op. */
    private val warmed = mutableSetOf<String>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The decode step, injectable so tests can exercise the warm-once /
     * retry-after-failure bookkeeping without a network or an Android
     * `BitmapFactory`. Returns true when the URL is now cached.
     */
    internal var fetcher: suspend (String) -> Boolean = { avafliLoadRemoteImage(it) != null }

    /**
     * Kicks off a decode for [url] unless it is already warm or in flight.
     * Returns the launched job (null when nothing was started) so callers —
     * tests, mostly — can await it; production call sites ignore it.
     */
    fun prewarm(url: String?): Job? {
        if (url.isNullOrBlank()) return null
        synchronized(warmed) { if (!warmed.add(url)) return null }
        return scope.launch {
            val ok = try {
                fetcher(url)
            } catch (_: Throwable) {
                false
            }
            // Drop it again on failure so the next refresh can retry.
            if (!ok) synchronized(warmed) { warmed.remove(url) }
        }
    }

    internal fun isWarmed(url: String): Boolean = synchronized(warmed) { warmed.contains(url) }

    internal fun resetForTesting() {
        synchronized(warmed) { warmed.clear() }
        fetcher = { avafliLoadRemoteImage(it) != null }
    }
}

// MARK: - Auto-shrinking text (SwiftUI minimumScaleFactor equivalent)

/**
 * Single-style text that scales its font down (to [minScale]) until it fits,
 * mirroring SwiftUI's `lineLimit + minimumScaleFactor` behavior used across V2.
 */
@Composable
internal fun AvafliAutoSizeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    minScale: Float = 0.5f,
    textAlign: TextAlign? = null,
) = AvafliAutoSizeText(AnnotatedString(text), style, modifier, maxLines, minScale, textAlign)

/**
 * [AnnotatedString] variant — used where a span carries its own color (the
 * capture title's brand-colored "EARN.", 2.9.3). Same shrink behavior.
 */
@Composable
internal fun AvafliAutoSizeText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    minScale: Float = 0.5f,
    textAlign: TextAlign? = null,
) {
    var scale by remember(text, style) { mutableStateOf(1f) }
    var ready by remember(text, style) { mutableStateOf(false) }
    androidx.compose.material3.Text(
        text = text,
        modifier = modifier.drawWithContent { if (ready) drawContent() },
        style = style.copy(
            fontSize = style.fontSize * scale,
            letterSpacing = if (style.letterSpacing != TextUnit.Unspecified) {
                style.letterSpacing * scale
            } else {
                style.letterSpacing
            },
        ),
        maxLines = maxLines,
        softWrap = maxLines > 1,
        overflow = TextOverflow.Clip,
        textAlign = textAlign ?: style.textAlign,
        onTextLayout = { result ->
            if (result.hasVisualOverflow && scale > minScale) {
                scale = (scale - 0.05f).coerceAtLeast(minScale)
            } else {
                ready = true
            }
        }
    )
}
