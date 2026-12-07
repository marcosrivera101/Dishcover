package app.godishcover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrownsTest {
    @Test fun sizesAndCodesDontMatter() {
        val k = Crowns.key("Cheese Pizza")
        assertEquals("cheese pizza", k)
        assertEquals(k, Crowns.key("Large Cheese Pizza 16\""))
        assertEquals(k, Crowns.key("A12. Cheese Pizza (Small)"))
        assertEquals(k, Crowns.key("Pizza, Cheese"))
        assertEquals(k, Crowns.key("Plain Pizza"))
        assertEquals(k, Crowns.key("Cheese Pie", "Pizza Pies"))
    }

    @Test fun toppingUnderPizzaHeading() {
        assertEquals("pepperoni pizza", Crowns.key("Pepperoni", "Specialty Pizzas"))
        assertEquals(Crowns.key("Pepperoni Pizza"), Crowns.key("Pepperoni", "Pizza"))
        assertEquals("Pepperoni pizza", Crowns.label("Pepperoni", "Specialty Pizzas"))
        assertEquals("Cheese pizza", Crowns.label("Large Cheese Pizza 16\""))
    }

    @Test fun differentItemsStayDifferent() {
        assertNotEquals(Crowns.key("Cheese Pizza"), Crowns.key("Pepperoni Pizza"))
        assertNotEquals(Crowns.key("Apple Pie"), Crowns.key("Apple Pizza"))
        assertNotEquals(Crowns.key("Buffalo Wings"), Crowns.key("Garlic Parm Wings"))
    }

    @Test fun mixedHeadingAddsNothing() {
        assertEquals(Crowns.key("Bacon Cheeseburger"), Crowns.key("Bacon Cheeseburger", "Burgers & Sandwiches"))
    }

    @Test fun pluralsAndSynonyms() {
        assertEquals(Crowns.key("Buffalo Wing"), Crowns.key("Buffalo Wings 10pc"))
        assertEquals(Crowns.key("Chocolate Chip Cookie"), Crowns.key("Chocolate Chip Cookies"))
        assertEquals(Crowns.key("Italian Grinder"), Crowns.key("Italian Sub"))
        assertEquals(Crowns.key("Chicken Parmigiana Sub"), Crowns.key("Chicken Parm Hero"))
        assertEquals(Crowns.key("Cheese Burger"), Crowns.key("Cheeseburger"))
        assertEquals("fries", Crowns.key("Large Fries"))
    }

    @Test fun offerWhenAnotherPlaceRatesAsHighOrHigher() {
        val crowned = Dish(id = "d1", placeId = "choice-one", name = "Cheese Pizza")
        val crown = Crown(dishId = crowned.id, placeId = crowned.placeId, key = Crowns.key(crowned))
        val empire = Dish(id = "d2", placeId = "empire", name = "Cheese Pizza")
        assertTrue(Crowns.shouldOffer(empire, 4, crown, 4))
        assertTrue(Crowns.shouldOffer(empire, 5, crown, 4))
        assertFalse(Crowns.shouldOffer(empire, 3, crown, 4))
        // A crowned dish that was never rated counts as 5 stars.
        assertFalse(Crowns.shouldOffer(empire, 4, crown, null))
        assertTrue(Crowns.shouldOffer(empire, 5, crown, null))
        // Not for the same place or the crowned dish itself, and not without a crown.
        assertFalse(Crowns.shouldOffer(crowned, 5, crown, 4))
        assertFalse(Crowns.shouldOffer(empire.copy(placeId = "choice-one"), 5, crown, 4))
        assertFalse(Crowns.shouldOffer(empire, 5, null, null))
    }
}
