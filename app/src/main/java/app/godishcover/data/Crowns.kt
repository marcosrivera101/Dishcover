package app.godishcover.data

/**
 * Crowns: each person can crown one place's version of a dish as the best they've had
 * ("best cheese pizza", "best pepperoni pizza"). Dishes at different places count as the same
 * item when their names reduce to the same [key]: sizes, item codes and filler words are dropped,
 * a bare "Pepperoni" under a "Pizzas" heading becomes "pepperoni pizza", and word order is ignored.
 *
 * Stored at crowns/{dishId}_{uid}; each dish keeps a crownCount of everyone's crowns.
 */
data class Crown(
    var userId: String = "",
    var dishId: String = "",
    /** The item the crown is for, from [Crowns.key]. One crown per person per key. */
    var key: String = "",
    /** The item as people read it, e.g. "Cheese pizza". */
    var label: String = "",
    var placeId: String = "",
    var placeName: String = "",
    var dishName: String = "",
    var at: Long = 0,
)

object Crowns {
    /** Menu item codes like "A001 " or "12. " that menus print before the name. */
    private val ITEM_CODE = Regex("""^(?:[A-Za-z]{1,2}\d{1,4}[.):-]?|\d{1,3}[.)])\s+""")
    private val BRACKETS = Regex("""\([^)]*\)|\[[^]]*]""")
    /** Sizes and counts: 16", 12 inch, 10pc, 8 oz, 2 slices. */
    private val MEASURE = Regex("""\b\d+(?:\.\d+)?\s*(?:"|''|inch(?:es)?|in\b|pc|pcs|piece|pieces|oz|ct|count|slices?)""")
    private val NUMBER = Regex("""\b\d+(?:\.\d+)?\b""")

    /** Words that say how much or how it's sold, not what it is. */
    private val FILLER = setOf(
        "small", "medium", "large", "sm", "md", "med", "lg", "lrg", "xl", "xxl", "xlarge", "jumbo", "mini",
        "personal", "regular", "reg", "whole", "half", "slice", "slices", "size", "order", "of", "a", "an", "the",
        "our", "famous", "classic", "original", "homemade", "house", "signature", "traditional", "inch", "pc", "pcs",
        "piece", "pieces", "oz", "w", "with", "and",
    )
    /** Words that stay as they are when singular forms are made. */
    private val KEEP_S = setOf("fries", "nachos", "chips", "greens", "hummus", "asparagus", "swiss", "bus", "plus")
    /** Words whose plural ends in -ies but whose singular ends in -y; other -ies words drop the s (cookies, smoothies). */
    private val Y_WORDS = setOf("curry", "patty", "pastry", "jelly", "party", "philly")
    /** The same thing under another name. */
    private val SAME = mapOf(
        "apizza" to "pizza", "pizzas" to "pizza",
        "grinder" to "sub", "hoagie" to "sub", "hero" to "sub",
        "parmesan" to "parm", "parmigiana" to "parm", "parmigiano" to "parm",
        "hamburger" to "burger",
    )
    /** A menu heading that names the dish, e.g. "Specialty Pizzas" for an item called "Pepperoni". */
    private val HEADING_NOUNS = setOf(
        "pizza", "burger", "taco", "burrito", "sandwich", "sub", "wrap", "salad", "wing", "quesadilla", "calzone",
        "panini", "melt", "bowl", "omelet", "pancake", "waffle", "bagel", "roll", "dumpling", "soup", "shake",
        "smoothie", "donut",
    )

    private fun singular(w: String): String = when {
        w in KEEP_S || w.length <= 3 -> w
        w.endsWith("ies") && w.length > 4 -> (w.dropLast(3) + "y").let { y -> if (y in Y_WORDS || y.endsWith("berry")) y else w.dropLast(1) }
        w.endsWith("oes") -> w.dropLast(2)
        w.endsWith("ches") || w.endsWith("shes") -> w.dropLast(2)
        w.endsWith("ss") || w.endsWith("us") || w.endsWith("is") -> w
        w.endsWith("s") -> w.dropLast(1)
        else -> w
    }

    /** Lowercase words of [text] with codes, brackets, sizes and numbers removed. */
    private fun words(text: String): List<String> {
        var t = text.trim().replace(ITEM_CODE, "").lowercase()
        t = t.replace(BRACKETS, " ").replace("&", " and ").replace(MEASURE, " ").replace(NUMBER, " ")
        t = t.replace(Regex("[’']"), "").replace(Regex("[^a-z]+"), " ")
        return t.split(' ').filter { it.isNotBlank() }
    }

    private fun normalize(w: String, pizzaContext: Boolean): String {
        val s = singular(SAME[w] ?: w)
        val m = SAME[s] ?: s
        return if (pizzaContext && (m == "pie")) "pizza" else m
    }

    /** The one dish a menu heading names ("Specialty Pizzas" -> pizza), or null for mixed headings like "Burgers & Subs". */
    private fun headNoun(headWords: List<String>, pizzaSection: Boolean): String? =
        headWords.map { normalize(it, pizzaSection) }.filter { it in HEADING_NOUNS }.distinct().singleOrNull()

    /**
     * The item a dish is, for matching crowns across places. Two dishes with the same key are the
     * same item. [section] is the menu heading the dish sits under, used when the name alone is
     * just a topping ("Pepperoni" under "Pizzas").
     */
    fun key(name: String, section: String = ""): String {
        val headWords = words(section)
        val pizzaSection = headWords.any { it == "pizza" || it == "pizzas" || it == "pie" || it == "pies" || it == "apizza" }
        val raw = words(name)
        val pizzaContext = pizzaSection || raw.any { it == "pizza" || it == "apizza" }
        var ws = raw.map { normalize(it, pizzaContext) }.filter { it !in FILLER }
        // "Cheese burger" and "cheeseburger" are one thing.
        ws = ws.joinToString(" ").replace("cheese burger", "cheeseburger").split(' ').filter { it.isNotBlank() }
        // A plain pizza is a cheese pizza.
        if ("pizza" in ws && "plain" in ws) ws = ws.map { if (it == "plain") "cheese" else it }
        if (ws.isEmpty()) return raw.joinToString(" ").ifBlank { name.trim().lowercase() }
        // "Pepperoni" under "Specialty Pizzas" is a pepperoni pizza.
        val headNoun = headNoun(headWords, pizzaSection)
        if (headNoun != null && ws.none { it == headNoun || it.endsWith(headNoun) }) ws = ws + headNoun
        return ws.distinct().sorted().joinToString(" ")
    }

    fun key(d: Dish): String = key(d.name, d.section)

    /** How the item reads in a sentence, e.g. "Cheese pizza", taken from the dish's own name. */
    fun label(name: String, section: String = ""): String {
        val headWords = words(section)
        val pizzaSection = headWords.any { it == "pizza" || it == "pizzas" || it == "pie" || it == "pies" }
        var ws = words(name).filter { it !in FILLER }
        if (ws.isEmpty()) ws = words(name)
        val headNoun = headNoun(headWords, pizzaSection)
        val norm = ws.map { normalize(it, pizzaSection || "pizza" in ws) }
        if (headNoun != null && norm.none { it == headNoun || it.endsWith(headNoun) }) ws = ws + headNoun
        val text = ws.joinToString(" ").ifBlank { name.trim() }
        return text.replaceFirstChar { it.uppercase() }
    }

    fun label(d: Dish): String = label(d.name, d.section)

    /**
     * Whether rating [dish] with [stars] should offer to move the person's crown there:
     * they crowned the same item at another place, and rated this one as high or higher than that one.
     * A crowned dish they never rated counts as 5 stars, since they called it the best.
     */
    fun shouldOffer(dish: Dish, stars: Int, crown: Crown?, crownedStars: Int?): Boolean =
        crown != null && crown.dishId != dish.id && crown.placeId != dish.placeId &&
            stars >= (crownedStars ?: 5)
}
