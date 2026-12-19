package app.godishcover.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.testTag

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import app.godishcover.data.Categories
import app.godishcover.data.Geo
import app.godishcover.ui.AllergyNote
import app.godishcover.ui.AppViewModel
import app.godishcover.ui.Chip
import app.godishcover.ui.ChipFlow
import app.godishcover.ui.Dc
import app.godishcover.ui.DishRow
import app.godishcover.ui.Finding
import app.godishcover.ui.DishTags
import app.godishcover.ui.EmptyState
import app.godishcover.ui.Note
import app.godishcover.ui.PrimaryButton
import app.godishcover.ui.Routes
import app.godishcover.ui.SectionTitle
import app.godishcover.ui.TopBar
import app.godishcover.ui.Wordmark
import app.godishcover.ui.SecondaryButton
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import app.godishcover.ui.Tag
import app.godishcover.ui.TagKind
import app.godishcover.data.average
import app.godishcover.ui.Card
import app.godishcover.ui.catLabel
import app.godishcover.ui.CardRow
import app.godishcover.ui.DishCard
import app.godishcover.ui.HeroDishCard
import app.godishcover.ui.MoodTile
import app.godishcover.ui.SearchPill
import app.godishcover.ui.SectionHeader
import app.godishcover.ui.Segmented
import app.godishcover.ui.pressable
import androidx.compose.foundation.lazy.itemsIndexed

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: AppViewModel, nav: NavHostController) {
    // Collected so the screen updates when data arrives.
    val profile by vm.profile.collectAsState()
    val dishes by vm.dishes.collectAsState()
    val loadingNearby by vm.loadingNearby.collectAsState()
    val ratings by vm.myRatings.collectAsState()
    val loc by vm.location.collectAsState()
    val real by vm.usingRealLocation.collectAsState()
    val meal by vm.meal.collectAsState()
    var allFoods by rememberSaveable { mutableStateOf(false) }
    val name = profile?.publicName.orEmpty().substringBefore(' ')
    val placesNow by vm.places.collectAsState()
    val settings by vm.settings.collectAsState()

    // Ranking thousands of dishes is done off the main thread, and only when the data changes,
    // so Today scrolls and responds to taps smoothly.
    val lists by androidx.compose.runtime.produceState<HomeLists?>(null, dishes, ratings, loc, placesNow, profile, settings.radiusMi, settings.healthyFirst, meal) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            var open = true
            var picks = vm.suggestions(null).mapNotNull { s -> s.dishes.firstOrNull()?.let { it to s.place } }.take(8)
            if (picks.isEmpty()) {
                // Late at night nothing is open: still show the best picks, for later.
                open = false
                val ranked = vm.ranked(null).filter { app.godishcover.data.Suggest.fitsMeal(it.dish, meal, null) }
                picks = app.godishcover.data.Suggest.places(ranked, vm.placeMap(), maxPlaces = 8)
                    .mapNotNull { s -> s.dishes.firstOrNull()?.let { it to s.place } }
            }
            HomeLists(picks, open, vm.trending().take(10), vm.topRated(), vm.wantToTry(), vm.healthyPicks().take(10))
        }
    }
    val go: (String) -> Unit = { id -> nav.navigate(Routes.dish(id)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // Header
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Wordmark(26.dp)
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.clip(CircleShape).background(Dc.White).border(1.dp, Dc.Line, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null, tint = Dc.Wine, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (real) "Near you" else "Hartford, CT", style = MaterialTheme.typography.labelMedium, color = Dc.Ink)
                }
            }
        }

        // What's new at the big chains, current on its own. It sits right after Top picks (Marcos, Dec 2026),
        // so the meal question leads straight into the cravings and picks it belongs to.
        val drops by vm.drops.collectAsState()

        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(
                    meal.greeting + if (name.isNotBlank()) ", $name" else "",
                    style = MaterialTheme.typography.bodyLarge, color = Dc.Muted,
                )
                Text("What's for ${meal.label.lowercase()}?", style = MaterialTheme.typography.displaySmall)
            }
            // Two choices: Breakfast, or Lunch & dinner (Marcos, Dec 2026). Lunch & dinner still means lunch or
            // dinner by the clock underneath, so the heading reads "What's for lunch?" or "What's for dinner?".
            val laterMeal = Categories.mealFor(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
                .let { if (it == Categories.Meal.Breakfast) Categories.Meal.Lunch else it }
            Segmented(
                listOf(Categories.Meal.Breakfast, laterMeal),
                if (meal == Categories.Meal.Breakfast) Categories.Meal.Breakfast else laterMeal,
                { if (it == Categories.Meal.Breakfast) "Breakfast" else "Lunch & dinner" },
                { vm.meal.value = it },
                Modifier.fillMaxWidth(),
            )
            SearchPill("Search a dish, a craving or a place", onClick = {
                nav.navigate(Routes.search()) { launchSingleTop = true }
            })
        }

        // Cravings: one tap goes straight to places for it.
        // Your liked foods lead, but only ones that fit the meal (no Puerto Rican at breakfast).
        // Real food comes first, sweets and drinks at the end.
        val mealMoods = Categories.moodsFor(meal).filter { it.isNotEmpty() }
        val likes = profile?.likes.orEmpty().filter {
            it in Categories.ALL && it != "other" && it !in Categories.SWEETS_DRINKS &&
                (meal != Categories.Meal.Breakfast || it in mealMoods)
        }
        val moods = Categories.foodFirst((likes.take(3) + mealMoods).distinct())
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionHeader("Craving something?", "Tap one for the best places open now", "All foods") { allFoods = true }
            CardRow {
                item(key = "surprise") {
                    MoodTile("Surprise me", null, "✦", onClick = { nav.navigate(Routes.suggest(null)) }, accent = true)
                }
                items(moods, key = { it }) { m ->
                    MoodTile(catLabel(m), app.godishcover.data.FoodPhotos.forCategory(m), app.godishcover.data.FoodArt.forDish("", listOf(m)), onClick = { nav.navigate(Routes.suggest(m)) })
                }
            }
        }

        val l = lists
        if (l == null || (dishes.isEmpty() && loadingNearby)) {
            Finding("Finding dishes near you…")
            ChainDropsSection(vm, nav, drops)
        } else if (dishes.isEmpty()) {
            Box(Modifier.padding(horizontal = 20.dp)) {
                EmptyState(
                    "No menus near you yet",
                    "Menus come from the people who use the app. Snap a menu at a place you love and it shows up here for everyone.",
                    "Add a menu",
                ) { nav.navigate(Routes.add()) }
            }
            ChainDropsSection(vm, nav, drops)
        } else {
            if (l.picks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(
                        "Top picks for ${meal.label.lowercase()}",
                        if (l.picksOpen) "Open now, ranked by your ratings and everyone else's"
                        else "Nothing near you is open right now. The best for later:",
                    )
                    CardRow {
                        itemsIndexed(l.picks, key = { _, p -> p.first.dish.id }) { i, (v, place) ->
                            HeroDishCard(v, i + 1, place, onClick = { place?.let { nav.navigate(Routes.place(it.id)) } ?: go(v.dish.id) })
                        }
                    }
                }
            }
            ChainDropsSection(vm, nav, drops)
            DishShelf("Your favorites nearby", "Dishes you gave 4 stars or more", l.top, go)
            DishShelf("On your want-to-try list", null, l.want, go)
            DishShelf("Trending near you", "Rated the most in the last two weeks", l.trending, go)
            DishShelf("Light and healthy", "Tagged healthy by the people who added them", l.healthy, go, action = "See all") {
                nav.navigate(Routes.search(healthy = true))
            }
            if (l.top.isEmpty()) {
                Text(
                    "Rate a few dishes and your favorites show up here.",
                    style = MaterialTheme.typography.bodyMedium, color = Dc.Muted,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
        }

        // Share a bite
        Row(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Dc.WineTint)
                .pressable(onClick = { nav.navigate(Routes.post()) }).padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Ate something good?", style = MaterialTheme.typography.titleMedium, color = Dc.WineDark)
                Text("Share a bite with a photo and help people nearby decide.", style = MaterialTheme.typography.bodySmall, color = Dc.Muted)
            }
            Text("→", style = MaterialTheme.typography.headlineSmall, color = Dc.WineDark)
        }
        Spacer(Modifier.height(4.dp))
    }

    if (allFoods) {
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { allFoods = false },
            containerColor = Dc.Paper,
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Every kind of food", style = MaterialTheme.typography.headlineSmall)
                Categories.GROUPS.forEach { (title, cats) ->
                    Text(title, style = MaterialTheme.typography.labelLarge, color = Dc.Muted)
                    ChipFlow {
                        cats.forEach { m ->
                            Chip(catLabel(m), on = false, onClick = { allFoods = false; nav.navigate(Routes.suggest(m)) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DishShelf(
    title: String, subtitle: String?, list: List<app.godishcover.data.DishView>, go: (String) -> Unit,
    action: String? = null, onAction: () -> Unit = {},
) {
    if (list.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title, subtitle, action, onAction)
        CardRow {
            items(list, key = { it.dish.id }) { v -> DishCard(v, onClick = { go(v.dish.id) }) }
        }
    }
}

@Composable
fun SuggestionsScreen(vm: AppViewModel, nav: NavHostController, category: String?) {
    val dishes by vm.dishes.collectAsState()
    val ratings by vm.myRatings.collectAsState()
    val loc by vm.location.collectAsState()
    val profile by vm.profile.collectAsState()
    val placesNow by vm.places.collectAsState()
    val settings by vm.settings.collectAsState()
    val meal by vm.meal.collectAsState()
    val loadingNearby by vm.loadingNearby.collectAsState()
    val loadingCat by vm.loadingCategory.collectAsState()
    LaunchedEffect(category) { vm.loadCategory(category) }
    val ranked by androidx.compose.runtime.produceState<List<app.godishcover.data.PlaceSuggestion>?>(null, dishes, ratings, loc, profile, placesNow, settings, meal, category) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { vm.suggestions(category) }
    }
    val list = ranked.orEmpty()
    Column(Modifier.fillMaxSize()) {
        TopBar("Suggestions", onBack = { nav.popBackStack() })
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val what = if (category == null) "Something good" else catLabel(category)
            Text("$what for ${meal.label.lowercase()}", style = MaterialTheme.typography.headlineMedium)
            if (ranked == null || (list.isEmpty() && (loadingNearby || loadingCat != null))) {
                Finding("Finding ${if (category == null) "dishes" else catLabel(category).lowercase()} near you…")
            } else if (list.isEmpty() && vm.lastAllClosed) {
                EmptyState(
                    "Nothing open near you right now",
                    "Every place near you with ${if (category == null) "a menu" else catLabel(category).lowercase()} is closed at the moment. Try another meal or check back later.",
                    "Browse restaurants",
                ) { nav.navigate(Routes.PLACES) }
            } else if (list.isEmpty()) {
                EmptyState(
                    "No ${if (category == null) "" else catLabel(category).lowercase() + " "}dishes near you yet",
                    "Menus come from the people who use the app. Snap a menu at a place you love and it shows up here for everyone.",
                    "Add a menu",
                ) { nav.navigate(Routes.add()) }
            } else {
                Note("${list.size} open ${if (list.size == 1) "place" else "places"} near you, best first: your stars, then everyone's, then distance.")
                list.forEachIndexed { i, s ->
                    Card(Modifier.testTag("suggestion"), onClick = { s.place?.let { nav.navigate(Routes.place(it.id)) } }) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(30.dp).clip(CircleShape).background(Dc.Ink),
                                    contentAlignment = Alignment.Center,
                                ) { Text("${i + 1}", style = MaterialTheme.typography.titleSmall, color = Dc.White) }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(s.placeName, style = MaterialTheme.typography.titleMedium)
                                    val hours = app.godishcover.data.Hours.label(s.place)
                                    Note(listOfNotNull(s.distanceKm?.let { Geo.miles(it) }, hours ?: "Hours not known yet").joinToString(" · "))
                                }
                            }
                            s.dishes.forEach { v ->
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Dc.Paper).padding(10.dp)) {
                                    Row {
                                        Text(v.dish.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        Text(v.dish.price, style = MaterialTheme.typography.bodySmall, color = Dc.Muted)
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    DishTags(v)
                                }
                            }
                        }
                    }
                }
                AllergyNote()
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private class HomeLists(
    val picks: List<Pair<app.godishcover.data.DishView, app.godishcover.data.Place?>>,
    val picksOpen: Boolean,
    val trending: List<app.godishcover.data.DishView>,
    val top: List<app.godishcover.data.DishView>,
    val want: List<app.godishcover.data.DishView>,
    val healthy: List<app.godishcover.data.DishView>,
)
