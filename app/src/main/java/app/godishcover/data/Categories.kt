package app.godishcover.data

object Categories {
    /** Fixed category tags (step 1 plan). Stored lowercase, shown capitalized. Grouped for pickers. */
    val DISHES = listOf(
        "burger", "pizza", "tacos", "burrito", "sandwich", "wings", "chicken", "bbq", "steak", "seafood",
        "sushi", "ramen", "noodles", "pho", "dumplings", "rice bowl", "salad", "soup", "pasta", "hot dogs",
        "breakfast", "bagels", "fries and sides",
    )
    val CUISINES = listOf(
        "american", "italian", "mexican", "chinese", "japanese", "korean", "thai", "vietnamese", "indian",
        "mediterranean", "middle eastern", "greek", "caribbean", "jamaican", "puerto rican", "latin",
        "soul food", "cajun", "african", "brazilian", "peruvian", "french", "halal", "vegan",
    )
    val SWEETS_DRINKS = listOf(
        "dessert", "bakery", "donuts", "ice cream", "coffee", "bubble tea", "smoothies and juice",
    )
    val ALL = DISHES + CUISINES + SWEETS_DRINKS + "other"
    val INTERVIEW = ALL - "other"
    val GROUPS = listOf("Dishes" to DISHES, "Cuisines" to CUISINES, "Sweets and drinks" to SWEETS_DRINKS)

    val ALLERGIES = listOf(
        "Peanuts", "Tree nuts", "Shellfish", "Fish", "Milk", "Eggs", "Wheat / gluten", "Soy", "Sesame",
        "Mustard", "Corn", "Coconut", "Celery", "Sulfites", "Lupin", "Mollusks", "Red meat", "Pork",
        "Nightshades", "Garlic", "Onion", "Strawberries", "Avocado", "Kiwi", "Mushrooms", "Chocolate",
    )
    val WANT_TO_TRY = listOf(
        "Ramen", "Birria tacos", "Pho", "Shawarma", "Poke", "Bao", "Empanadas", "Pierogi", "Dim sum",
        "Mofongo", "Omakase", "Bibimbap", "Jerk chicken", "Oxtail", "Curry goat", "Pad thai", "Tikka masala",
        "Biryani", "Korean fried chicken", "Hot pot", "Banh mi", "Falafel", "Gyro", "Arepas", "Pupusas",
        "Ceviche", "Lomo saltado", "Picanha", "Brisket", "Crawfish", "Lobster roll", "Chicken and waffles",
        "Mac and cheese", "Xiao long bao", "Takoyaki", "Tonkatsu", "Udon", "Katsu curry", "Jollof rice",
        "Injera", "Cannoli", "Tiramisu", "Churros", "Mochi", "Bubble tea", "Acai bowl", "Crepes",
        "Pastelillos", "Cubano", "Philly cheesesteak", "Nashville hot chicken", "Smash burger",
        "Neapolitan pizza", "New Haven apizza", "Steamed cheeseburger",
    )

    /**
     * Cravings narrower than a category, found by dish name (the menu only tags these "breakfast").
     * Key to (label, pattern, photo name in web/dishes).
     */
    val DISH_MOODS: Map<String, Triple<String, Regex, String>> = mapOf(
        "breakfast sandwich" to Triple("Breakfast sandwich", Regex("(?i)(bacon|sausage|ham|steak|pork roll|taylor ham),? (,? )?egg|egg (and|&|n) cheese|breakfast sandwich|egg sandwich|mcmuffin|mcgriddle|croissan'?wich|biscuit (sandwich|with)|bagel (with|w/) egg|breakfast (bagel|biscuit|croissant)"), "bacon-egg-cheese"),
        "omelets" to Triple("Omelets", Regex("(?i)omelet|omelette|frittata|scramble"), "omelet"),
        "pancakes" to Triple("Pancakes", Regex("(?i)pancake|hotcake|flapjack"), "pancakes"),
        "waffles" to Triple("Waffles", Regex("(?i)waffle"), "waffle"),
        "french toast" to Triple("French toast", Regex("(?i)french toast"), "french-toast"),
        "breakfast burrito" to Triple("Breakfast burrito", Regex("(?i)breakfast (burrito|crunchwrap|quesadilla|taco|wrap)|wake[- ]up wrap|egg (burrito|wrap)"), "breakfast-burrito"),
        "breakfast platter" to Triple("Breakfast platters", Regex("(?i)platter|grand slam|\\bslam\\b|big breakfast|combo|eggs? (any style|your way)|two eggs|three eggs|2 eggs|3 eggs|eggs (with|&|and)|steak (and|&) eggs|benedict|country breakfast|hungry man|lumberjack"), "hash-browns"),
    )

    private val SPECIAL = mapOf("bbq" to "BBQ", "pho" to "Pho", "puerto rican" to "Puerto Rican", "middle eastern" to "Middle Eastern")
    fun label(cat: String): String = SPECIAL[cat] ?: DISH_MOODS[cat]?.first ?: cat.replaceFirstChar { it.uppercase() }

    /** The category to load from the server for a mood (a dish mood loads its whole category). */
    fun baseCategory(mood: String): String = if (mood in DISH_MOODS) "breakfast" else mood

    /** Cravings order: real food first, then sweets and drinks. */
    fun foodFirst(moods: List<String>): List<String> = moods.sortedBy { if (it in SWEETS_DRINKS) 1 else 0 }

    /** Diet tags a dish can carry. "healthy" powers Healthy picks. */
    val TAGS = listOf("healthy", "vegetarian", "vegan", "gluten-free", "spicy")
    const val HEALTHY = "healthy"

    enum class Meal(val label: String, val greeting: String, val hint: String) {
        Breakfast("Breakfast", "Good morning", "breakfast and coffee"),
        Lunch("Lunch", "Good afternoon", "quick lunch picks"),
        Dinner("Dinner", "Good evening", "what people order for dinner"),
    }

    /** Breakfast before 11:00, lunch until 15:00, dinner after. */
    fun mealFor(hour: Int): Meal = when {
        hour < 11 -> Meal.Breakfast
        hour < 15 -> Meal.Lunch
        else -> Meal.Dinner
    }

    /** Mood chips for the home screen, before "More". Empty string means "Surprise me". */
    fun moodsFor(meal: Meal): List<String> {
        val list = when (meal) {
            Meal.Breakfast -> listOf(
                "breakfast sandwich", "omelets", "pancakes", "waffles", "french toast", "breakfast burrito",
                "breakfast platter", "bagels", "breakfast", "bakery", "donuts", "coffee", "smoothies and juice",
            )
            // Lunch and dinner share one list (they're one choice in the app).
            Meal.Lunch, Meal.Dinner -> listOf(
                "burger", "pizza", "tacos", "sandwich", "wings", "chicken", "sushi", "pasta", "salad", "rice bowl",
                "steak", "bbq", "seafood", "ramen", "pho", "soup", "chinese", "caribbean",
            )
        }
        return list + ""
    }

    fun defaultMood(meal: Meal): String = when (meal) {
        Meal.Breakfast -> "breakfast sandwich"
        Meal.Lunch -> "sandwich"
        Meal.Dinner -> "burger"
    }
}
