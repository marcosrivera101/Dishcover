package app.godishcover.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import app.godishcover.data.ChainDrop
import app.godishcover.data.ChainSites
import app.godishcover.data.FoodArt
import app.godishcover.data.Geo
import app.godishcover.data.LatLng
import app.godishcover.ui.AppViewModel
import app.godishcover.ui.CardRow
import app.godishcover.ui.Dc
import app.godishcover.ui.PrimaryButton
import app.godishcover.ui.Routes
import app.godishcover.ui.SecondaryButton
import app.godishcover.ui.SectionHeader
import app.godishcover.ui.pressable
import app.godishcover.ui.timeAgo

/** Each chain's own color, so a card reads as that chain at a glance (no logos or photos are copied). */
private val CHAIN_COLORS = mapOf(
    "McDonald's" to 0xFFC8102E, "Starbucks" to 0xFF00704A, "Chick-fil-A" to 0xFFDD0031, "Taco Bell" to 0xFF702082,
    "Wendy's" to 0xFFE2203D, "Dunkin'" to 0xFFE8571C, "Burger King" to 0xFFD62300, "Subway" to 0xFF008938,
    "Chipotle" to 0xFF8C1D18, "Domino's" to 0xFF006491, "Sonic" to 0xFF0068B3, "Popeyes" to 0xFFE35205,
    "Panera" to 0xFF4B5B2B, "Pizza Hut" to 0xFFC8102E, "Dairy Queen" to 0xFF0E4D92, "Raising Cane's" to 0xFFC8102E,
    "Arby's" to 0xFFB5121B, "KFC" to 0xFFA3080C, "Jack in the Box" to 0xFFD71920, "Panda Express" to 0xFFC8102E,
    "Whataburger" to 0xFFE87722, "Wingstop" to 0xFF0A5C36, "Little Caesars" to 0xFFE35205, "Papa Johns" to 0xFF0C6B3D,
    "Jersey Mike's" to 0xFF134A8E, "Five Guys" to 0xFFC8102E, "Culver's" to 0xFF005DAA, "Krispy Kreme" to 0xFF00754A,
    "Dutch Bros" to 0xFF0A3C7D, "Shake Shack" to 0xFF1F7A3A, "Del Taco" to 0xFFC8102E, "Carl's Jr." to 0xFFD5001F,
    "White Castle" to 0xFF1A3E8C, "Crumbl" to 0xFFD9447A, "Bojangles" to 0xFFE35205, "Zaxby's" to 0xFFC8102E,
    "Jimmy John's" to 0xFFC8102E, "Firehouse Subs" to 0xFFB5121B, "Tim Hortons" to 0xFFC8102E,
    "Baskin-Robbins" to 0xFFE0218A, "Applebee's" to 0xFFB5121B, "Chili's" to 0xFF1F7A3A, "Olive Garden" to 0xFF5E6B2E,
    "IHOP" to 0xFF0C4DA2, "Denny's" to 0xFFC8102E,
)

private val EXTRA_SITES = mapOf(
    "Dutch Bros" to "dutchbros.com", "Crumbl" to "crumblcookies.com", "Whataburger" to "whataburger.com",
    "Del Taco" to "deltaco.com", "Carl's Jr." to "carlsjr.com", "Panera" to "panerabread.com",
)

private fun chainColor(chain: String) = Color(CHAIN_COLORS[chain] ?: 0xFF7B1E2E)

private fun logoFor(chain: String): String? =
    (EXTRA_SITES[chain] ?: ChainSites.site(chain))?.let { "https://www.google.com/s2/favicons?domain=$it&sz=128" }

private fun kindLabel(k: String) = when (k) {
    "limited" -> "LIMITED TIME"
    "returning" -> "IT'S BACK"
    "deal" -> "DEAL"
    else -> "NEW"
}

private fun whenLine(d: ChainDrop): String {
    val now = System.currentTimeMillis()
    val fmt = java.text.SimpleDateFormat("MMM d", java.util.Locale.US)
    return when {
        d.endsAt > now -> "Until " + fmt.format(java.util.Date(d.endsAt))
        d.startsAt > now -> "Starts " + fmt.format(java.util.Date(d.startsAt))
        else -> "In the news " + timeAgo(d.publishedAt)
    }
}

/** "New at the chains": the top of Today. Hidden until there is something to show. */
@Composable
fun ChainDropsSection(vm: AppViewModel, nav: NavHostController, drops: List<ChainDrop>) {
    if (drops.isEmpty()) return
    var open by remember { mutableStateOf<ChainDrop?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader("New at the chains", "Limited-time items and new lineups, updated all day")
        CardRow {
            items(drops, key = { it.id }) { d -> DropCard(d) { open = d } }
        }
    }
    open?.let { d -> DropSheet(vm, nav, d) { open = null } }
}

@Composable
private fun DropCard(d: ChainDrop, onClick: () -> Unit) {
    val c = chainColor(d.chain)
    Box(
        Modifier.width(300.dp).height(220.dp).clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(c, c.darken(0.55f))))
            .pressable(onClick = onClick),
    ) {
        // A big, faded picture of the kind of food in the corner.
        Text(
            FoodArt.forDish(d.title, listOf(d.category)), fontSize = 120.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 0.dp).alpha(0.22f).rotate(-12f),
        )
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChainLogo(d.chain, 30)
                Spacer(Modifier.width(8.dp))
                Text(d.chain, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                KindBadge(d.kind)
            }
            Spacer(Modifier.weight(1f))
            Text(d.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (d.summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(d.summary, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            Text(whenLine(d), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
        }
    }
}

@Composable
private fun KindBadge(kind: String) {
    val (bg, fg) = when (kind) {
        "limited" -> Color(0xFFF2C14E) to Color(0xFF2A1E00)
        "returning" -> Color.White to Color(0xFF121212)
        "deal" -> Color(0xFF9BE3B8) to Color(0xFF0B2A18)
        else -> Color.White to Color(0xFF121212)
    }
    Text(
        kindLabel(kind), style = MaterialTheme.typography.labelSmall, color = fg,
        modifier = Modifier.clip(CircleShape).background(bg).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

@Composable
private fun ChainLogo(chain: String, size: Int) {
    val logo = logoFor(chain)
    Box(Modifier.size(size.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
        if (logo != null) {
            coil.compose.AsyncImage(
                model = logo, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.size((size * 0.66f).dp),
            )
        } else {
            Text(chain.take(1), style = MaterialTheme.typography.titleSmall, color = Color(0xFF121212))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropSheet(vm: AppViewModel, nav: NavHostController, d: ChainDrop, onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    val ctx = LocalContext.current
    val here = vm.location.value
    // The nearest place of that chain the app knows about.
    val key = d.chain.lowercase().replace(Regex("[^a-z0-9]"), "")
    val nearest = remember(d.id) {
        vm.places.value.filter { it.name.lowercase().replace(Regex("[^a-z0-9]"), "").startsWith(key.take(8)) }
            .minByOrNull { p -> here?.let { Geo.distanceKm(it, LatLng(p.lat, p.lng)) } ?: 0.0 }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Dc.Paper) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ChainLogo(d.chain, 40)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(d.chain, style = MaterialTheme.typography.titleMedium)
                    Text(whenLine(d), style = MaterialTheme.typography.bodySmall, color = Dc.Muted)
                }
                KindBadge(d.kind)
            }
            Text(d.title, style = MaterialTheme.typography.headlineMedium)
            if (d.summary.isNotBlank()) Text(d.summary, style = MaterialTheme.typography.bodyLarge)
            Text(
                "From ${d.source.ifBlank { "the news" }}. Availability can differ by location.",
                style = MaterialTheme.typography.bodySmall, color = Dc.Muted,
            )
            if (nearest != null) {
                val dist = here?.let { Geo.miles(Geo.distanceKm(it, LatLng(nearest.lat, nearest.lng))) }
                PrimaryButton("Nearest ${d.chain}" + (dist?.let { " · $it" } ?: ""), onClick = {
                    onDismiss(); nav.navigate(Routes.place(nearest.id))
                })
            } else {
                PrimaryButton("Find a ${d.chain} near me", onClick = {
                    runCatching {
                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(d.chain))))
                    }
                })
            }
            if (d.url.startsWith("https://")) {
                SecondaryButton("Read the story", onClick = { runCatching { uri.openUri(d.url) } }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private fun Color.darken(t: Float) = Color(red = red * (1 - t), green = green * (1 - t), blue = blue * (1 - t), alpha = 1f)
