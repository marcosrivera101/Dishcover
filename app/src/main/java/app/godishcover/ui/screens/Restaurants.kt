package app.godishcover.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import app.godishcover.data.Categories
import app.godishcover.data.FoodArt
import app.godishcover.data.Geo
import app.godishcover.data.LatLng
import app.godishcover.data.Place
import app.godishcover.ui.AppViewModel
import app.godishcover.ui.Card
import app.godishcover.ui.Chip
import app.godishcover.ui.Dc
import app.godishcover.ui.EmptyState
import app.godishcover.ui.Routes
import app.godishcover.ui.PlacePic
import app.godishcover.ui.Thumb
import app.godishcover.ui.catLabel

/** Restaurant kinds (OpenStreetMap cuisine tags) that always serve a food type. */
private val CUISINE_FOR = mapOf(
    "tacos" to setOf("mexican", "tex-mex", "tex_mex", "tacos", "taco", "latin_american"),
    "burrito" to setOf("mexican", "tex-mex", "tex_mex", "burrito"),
    "sushi" to setOf("sushi"),
    "ramen" to setOf("ramen"),
    "pho" to setOf("vietnamese"),
    "pizza" to setOf("pizza"),
    "burger" to setOf("burger"),
    "wings" to setOf("wings", "chicken_wings"),
    "bbq" to setOf("barbecue", "bbq"),
    "seafood" to setOf("seafood", "fish"),
    "steak" to setOf("steak_house", "steakhouse"),
    "sandwich" to setOf("sandwich", "deli", "subs"),
    "coffee" to setOf("coffee_shop", "coffee"),
    "donuts" to setOf("donut", "donuts"),
    "bagels" to setOf("bagel", "bagels"),
)

/** Restaurant names that give away a food type. */
private val NAME_FOR = mapOf(
    "tacos" to Regex("(?i)\\b(taco|tacos|taqueria|mexican|mexicana|cantina|burrito|tortilleria|mexico)\\b"),
    "burrito" to Regex("(?i)\\b(burrito|burritos|taqueria|mexican|mexicana|cantina|mexico)\\b"),
    "pizza" to Regex("(?i)\\b(pizza|pizzeria|pizzas)\\b"),
    "burger" to Regex("(?i)\\b(burger|burgers)\\b"),
    "sushi" to Regex("(?i)\\bsushi\\b"),
    "wings" to Regex("(?i)\\bwings?\\b"),
)

private enum class PlaceSort(val label: String) { Distance("Closest"), Rating("Top rated"), Menu("Biggest menu"), Name("A to Z") }

/** Every restaurant near you, with food-type filters, sorting, favorites and search. */
@Composable
fun RestaurantsScreen(vm: AppViewModel, nav: NavHostController) {
    val places by vm.places.collectAsState()
    val dishes by vm.dishes.collectAsState()
    val loc by vm.location.collectAsState()
    val profile by vm.profile.collectAsState()
    var cat by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(PlaceSort.Distance.name) }
    var favOnly by rememberSaveable { mutableStateOf(false) }
    var openOnly by rememberSaveable { mutableStateOf(false) }
    var menuOnly by rememberSaveable { mutableStateOf(false) }
    var showMap by rememberSaveable { mutableStateOf(false) }
    val saved = profile?.savedPlaces.orEmpty().toSet()

    // What each place serves: its dish categories plus its cuisine, and its dish names for search.
    val byPlace = remember(dishes) { dishes.groupBy { it.placeId } }
    fun dist(p: Place) = loc?.let { Geo.distanceKm(it, LatLng(p.lat, p.lng)) }
    fun rating(p: Place) = if (p.ratingCount > 0) p.ratingSum.toDouble() / p.ratingCount else 0.0
    // A place counts for a food type when it's that kind of restaurant, or when that food is a real part
    // of its menu (a fifth of it, at least 3 dishes), not when one item mentions it (Taco Bell's Mexican Pizza).
    fun serves(p: Place, c: String): Boolean {
        val kinds = p.cuisine.lowercase().split(';', ',').map { it.trim() }
        if (kinds.any { it == c || it.replace(' ', '_') == c.replace(' ', '_') }) return true
        // A dish implies the kinds of restaurant that serve it: every Mexican place counts for Tacos.
        if (kinds.any { it in (CUISINE_FOR[c] ?: emptySet()) }) return true
        // Many places have no cuisine tag yet, so the name counts too ("Taqueria El Sol", "Mexican Grill").
        NAME_FOR[c]?.let { if (it.containsMatchIn(p.name)) return true }
        val ds = byPlace[p.id].orEmpty()
        val n = ds.count { c in it.categories }
        // Five or more of it is a real offering even on a long menu.
        return n >= 5 || (n >= 3 && n * 5 >= ds.size)
    }

    val shown = places.asSequence()
        .filter { !openOnly || app.godishcover.data.Hours.isOpen(it) == true }
        .filter { !favOnly || it.id in saved }
        .filter { !menuOnly || byPlace[it.id].orEmpty().isNotEmpty() || it.dishCount > 0 }
        .filter { cat.isEmpty() || serves(it, cat) }
        .toList()
        .let { list ->
            when (PlaceSort.valueOf(sort)) {
                PlaceSort.Distance -> list.sortedBy { dist(it) ?: Double.MAX_VALUE }
                PlaceSort.Rating -> list.sortedWith(compareByDescending<Place> { rating(it) }.thenByDescending { it.ratingCount }.thenBy { dist(it) ?: Double.MAX_VALUE })
                PlaceSort.Menu -> list.sortedWith(compareByDescending<Place> { maxOf(byPlace[it.id]?.size ?: 0, it.dishCount.toInt()) }.thenBy { dist(it) ?: Double.MAX_VALUE })
                PlaceSort.Name -> list.sortedBy { it.name.lowercase() }
            }
        }

    Column(Modifier.fillMaxSize()) {
        // Chip rows scroll edge to edge (padding inside the row), so chips aren't cut off at the margin.
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Restaurants near you", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { nav.navigate(Routes.add()) }) {
                    Icon(Icons.Filled.Add, contentDescription = null, tint = Dc.Wine)
                    Spacer(Modifier.width(4.dp))
                    Text("Add menu", color = Dc.Wine)
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                // Open now comes first; it filters both the list and the map.
                item { Chip("Open now", openOnly, onClick = { openOnly = !openOnly }) }
                item { Chip(if (showMap) "List" else "Map", showMap, onClick = { showMap = !showMap }) }
                items(PlaceSort.entries) { s -> Chip(s.label, sort == s.name, onClick = { sort = s.name }) }
                item { Chip("Favorites", favOnly, onClick = { favOnly = !favOnly }) }
                item { Chip("Has a menu", menuOnly, onClick = { menuOnly = !menuOnly }) }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                item { Chip("All food", cat.isEmpty(), onClick = { cat = "" }) }
                items(Categories.ALL - "other") { c -> Chip(catLabel(c), c == cat, onClick = { cat = if (cat == c) "" else c }) }
            }
        }
        if (showMap) {
            RestaurantMap(shown, loc, vm.placesSource.available) { nav.navigate(Routes.place(it.id)) }
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text("${shown.size} restaurants", style = MaterialTheme.typography.bodySmall, color = Dc.Muted) }
            items(shown, key = { it.id }) { p ->
                RestaurantRow(
                    p, dist(p), rating(p), maxOf(byPlace[p.id]?.size ?: 0, p.dishCount.toInt()), p.id in saved,
                    FoodArt.forPlace(p.cuisine, byPlace[p.id].orEmpty().flatMap { it.categories }),
                    onSave = { vm.toggleSaved(p.id) },
                ) { nav.navigate(Routes.place(p.id)) }
            }
            if (shown.isEmpty()) {
                item {
                    if (favOnly && saved.isEmpty()) EmptyState("No favorites yet", "Tap the heart on any restaurant to keep it here.")
                    else EmptyState("No restaurants match", "Try another food type, or add the place yourself.", "Add a menu") { nav.navigate(Routes.add()) }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun RestaurantRow(p: Place, km: Double?, stars: Double, dishCount: Int, saved: Boolean, art: String, onSave: () -> Unit, onClick: () -> Unit) {
    Card(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlacePic(p, 44, emoji = art)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MaterialTheme.typography.titleMedium)
                val food = p.cuisine.split(';', ',').map { it.trim().replace('_', ' ').removeSuffix(" shop") }.filter { it.isNotEmpty() }.distinct().take(2).joinToString(", ") { catLabel(it) }
                val bits = listOfNotNull(
                    km?.let { Geo.miles(it) },
                    if (p.ratingCount > 0) "★ %.1f (%d)".format(stars, p.ratingCount) else null,
                    if (dishCount > 0) "$dishCount dishes" else "No menu yet",
                    food.ifEmpty { null },
                )
                Text(bits.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Dc.Muted)
            }
            IconButton(onClick = onSave) {
                Icon(
                    if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = if (saved) "Remove from favorites" else "Add to favorites",
                    tint = if (saved) Dc.Wine else Dc.Muted,
                )
            }
        }
    }
}

/** Pins for the restaurants in the current filter; tapping a pin's label opens the place. */
@Composable
private fun RestaurantMap(shown: List<Place>, loc: LatLng?, hasKey: Boolean, onOpen: (Place) -> Unit) {
    if (!hasKey) {
        Box(Modifier.fillMaxSize().padding(20.dp)) { app.godishcover.ui.Note("The map turns on once the Maps key is added.") }
        return
    }
    val center = loc ?: shown.firstOrNull()?.let { LatLng(it.lat, it.lng) } ?: LatLng(41.7658, -72.6734)
    val camera = com.google.maps.android.compose.rememberCameraPositionState {
        position = com.google.android.gms.maps.model.CameraPosition.fromLatLngZoom(
            com.google.android.gms.maps.model.LatLng(center.lat, center.lng), 13f,
        )
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val canLocate = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    com.google.maps.android.compose.GoogleMap(
        modifier = Modifier.fillMaxSize(),
        cameraPositionState = camera,
        // The blue "you are here" dot, and Google's locate-me button that zooms back to you.
        properties = com.google.maps.android.compose.MapProperties(isMyLocationEnabled = canLocate),
        uiSettings = com.google.maps.android.compose.MapUiSettings(
            mapToolbarEnabled = false, myLocationButtonEnabled = canLocate,
        ),
    ) {
        // Small wine dots instead of the big red teardrops, so a busy area stays readable.
        val pin = remember { smallPin(density) }
        for (p in shown.take(300)) {
            com.google.maps.android.compose.Marker(
                state = com.google.maps.android.compose.rememberMarkerState(
                    key = p.id, position = com.google.android.gms.maps.model.LatLng(p.lat, p.lng),
                ),
                icon = pin,
                anchor = androidx.compose.ui.geometry.Offset(0.5f, 0.5f),
                title = p.name,
                snippet = "Tap to open",
                onInfoWindowClick = { onOpen(p) },
            )
        }
    }
}

/** A small round map pin: a wine dot with a white ring, about 14dp across. */
private fun smallPin(density: Float): com.google.android.gms.maps.model.BitmapDescriptor {
    val size = (14 * density).toInt().coerceAtLeast(12)
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val r = size / 2f
    paint.color = android.graphics.Color.WHITE
    c.drawCircle(r, r, r, paint)
    paint.color = android.graphics.Color.parseColor("#7B1E2E")
    c.drawCircle(r, r, r - 2.5f * density, paint)
    return com.google.android.gms.maps.model.BitmapDescriptorFactory.fromBitmap(bmp)
}
