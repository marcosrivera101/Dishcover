package app.godishcover.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.godishcover.data.DishView
import app.godishcover.data.FoodArt
import app.godishcover.data.FoodPhotos
import app.godishcover.data.Geo
import app.godishcover.data.average

/*
 * The photo-led pieces of the app's look: food pictures with a soft dark fade for text, cards
 * that scroll sideways, and a quiet segmented switch. Used on Today and the feed.
 */

private val HUES = listOf(0xFF7B1E2E, 0xFF2F4F3F, 0xFF1F3E5C, 0xFF6B4E12, 0xFF4B2A5E, 0xFF7A3418)

/** A food photo filling its box, or a deep color with the food's emoji when there is none. */
@Composable
fun FoodImage(photo: String?, emoji: String, seed: String, modifier: Modifier = Modifier, emojiSize: Int = 44) {
    var failed by remember(photo) { mutableStateOf(false) }
    val hue = Color(HUES[Math.floorMod(seed.hashCode(), HUES.size)])
    Box(
        modifier.background(Brush.linearGradient(listOf(hue, hue.copy(alpha = 0.72f).compositeOver(Color.Black)))),
        contentAlignment = Alignment.Center,
    ) {
        if (photo != null && !failed) {
            coil.compose.AsyncImage(
                model = photo, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onState = { if (it is coil.compose.AsyncImagePainter.State.Error) failed = true },
            )
        } else {
            Text(emoji, fontSize = emojiSize.sp)
        }
    }
}

private fun Color.compositeOver(bg: Color) = Color(
    red = red * alpha + bg.red * (1 - alpha),
    green = green * alpha + bg.green * (1 - alpha),
    blue = blue * alpha + bg.blue * (1 - alpha),
    alpha = 1f,
)

/** A dark fade at the bottom of a photo so white text on it stays readable. */
@Composable
fun BoxScope.BottomFade(strength: Float = 0.8f) {
    Box(
        Modifier.matchParentSize().background(
            Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = strength)),
        ),
    )
}

/** Section heading with an optional "See all" on the right. */
@Composable
fun SectionHeader(title: String, subtitle: String? = null, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Dc.Muted)
        }
        if (action != null) {
            Text(
                action, style = MaterialTheme.typography.labelLarge, color = Dc.Wine,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).pressable(onClick = onAction).padding(6.dp),
            )
        }
    }
}

/** A sideways-scrolling row that lines up with the page's 20dp margins. */
@Composable
fun CardRow(content: LazyListScope.() -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** A segmented switch (Breakfast / Lunch / Dinner). */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(Dc.White).border(1.dp, Dc.Line, CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { o ->
            val on = o == selected
            val bg by animateColorAsState(if (on) Dc.Ink else Color.Transparent, tween(200), label = "seg")
            val fg by animateColorAsState(if (on) Dc.Paper else Dc.Muted, tween(200), label = "segText")
            Box(
                Modifier.weight(1f).heightIn(min = 36.dp).clip(CircleShape).background(bg)
                    .pressable(haptic = true) { onSelect(o) }.padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label(o), style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1) }
        }
    }
}

/** Looks like a search box; opens the Search tab. */
@Composable
fun SearchPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(16.dp)).background(Dc.White)
            .border(1.dp, Dc.Line, RoundedCornerShape(16.dp)).pressable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Dc.Muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Dc.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A mood tile: a photo of that kind of food with its name over it. */
@Composable
fun MoodTile(label: String, photo: String?, emoji: String, onClick: () -> Unit, width: Dp = 112.dp, height: Dp = 140.dp, accent: Boolean = false) {
    Box(
        Modifier.width(width).height(height).clip(RoundedCornerShape(20.dp)).pressable(haptic = true, onClick = onClick),
    ) {
        if (accent) {
            Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Dc.Brand, Color(0xFF2A0A10)))),
                contentAlignment = Alignment.Center,
            ) { Text(emoji, fontSize = 40.sp) }
        } else {
            FoodImage(photo, emoji, label, Modifier.fillMaxSize(), emojiSize = 40)
            BottomFade(0.75f)
        }
        Text(
            label, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
        )
    }
}

/** A big photo card for a top pick: the dish, where, how far, and how it's rated. */
@Composable
fun HeroDishCard(v: DishView, rank: Int, place: app.godishcover.data.Place?, onClick: () -> Unit, width: Dp = 290.dp) {
    val d = v.dish
    Box(Modifier.width(width).height(210.dp).clip(RoundedCornerShape(24.dp)).pressable(onClick = onClick)) {
        FoodImage(FoodPhotos.forDish(d.name), FoodArt.forDish(d.name, d.categories), d.name, Modifier.fillMaxSize(), emojiSize = 72)
        BottomFade(0.85f)
        Text(
            "#$rank", style = MaterialTheme.typography.labelLarge, color = Color.White,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(d.name, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val bits = listOfNotNull(
                d.placeName.takeIf { it.isNotBlank() },
                v.distanceKm?.let { Geo.miles(it) },
                app.godishcover.data.Hours.label(place),
            )
            Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassTag(ratingLine(v))
                if (d.price.isNotBlank()) GlassTag(d.price)
            }
        }
    }
}

/** A smaller photo card for sideways rows (trending, favorites, healthy). */
@Composable
fun DishCard(v: DishView, onClick: () -> Unit, width: Dp = 168.dp) {
    val d = v.dish
    Column(Modifier.width(width).pressable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(124.dp).clip(RoundedCornerShape(18.dp))) {
            FoodImage(FoodPhotos.forDish(d.name), FoodArt.forDish(d.name, d.categories), d.name, Modifier.fillMaxSize(), emojiSize = 48)
            if (d.price.isNotBlank()) {
                Text(
                    d.price, style = MaterialTheme.typography.labelMedium, color = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Text(d.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(d.placeName.takeIf { it.isNotBlank() }, v.distanceKm?.let { Geo.miles(it) }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = Dc.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(ratingLine(v), style = MaterialTheme.typography.labelMedium, color = if (v.myStars != null || d.ratingCount > 0) Dc.Wine else Dc.Muted)
    }
}

fun ratingLine(v: DishView): String = when {
    v.myStars != null -> "You ★ ${v.myStars}" + if (v.dish.ratingCount > 1) " · Everyone " + String.format("%.1f", v.dish.average) else ""
    v.dish.ratingCount > 0 -> "★ " + String.format("%.1f", v.dish.average) + " · ${v.dish.ratingCount} " + if (v.dish.ratingCount == 1) "rating" else "ratings"
    v.wanted -> "On your want-to-try list"
    else -> "New · be the first to rate"
}

@Composable
private fun GlassTag(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}
