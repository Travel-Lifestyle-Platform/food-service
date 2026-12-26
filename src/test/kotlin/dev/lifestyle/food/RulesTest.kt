package dev.lifestyle.food

import dev.lifestyle.food.kitchen.Fridge
import dev.lifestyle.food.kitchen.Fridge.Level.LITTLE
import dev.lifestyle.food.kitchen.Fridge.Level.OUT
import dev.lifestyle.food.kitchen.Fridge.Level.PLENTY
import dev.lifestyle.food.shopping.Rhythm
import dev.lifestyle.food.shopping.Rhythm.Reason.DUE
import dev.lifestyle.food.shopping.Rhythm.Reason.SOON
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RulesTest {

	private val day0: LocalDate = LocalDate.parse("2027-01-01")

	private fun days(vararg offsets: Long) = offsets.map { day0.plusDays(it) }

	@Test
	fun `rhythm starts with the second purchase day and ignores ticks on the same day`() {
		assertNull(Rhythm.days(days()))
		assertNull(Rhythm.days(days(0, 0)))
		assertEquals(4, Rhythm.days(days(0, 4)))
		assertEquals(4, Rhythm.days(days(0, 0, 4, 4)))
	}

	@Test
	fun `rhythm is the median, so one long holiday does not change it`() {
		assertEquals(7, Rhythm.days(days(0, 7, 14, 40, 47)))
		// 3 and 4 days: mean of the middle two, rounded half up.
		assertEquals(4, Rhythm.days(days(0, 3, 7)))
	}

	@Test
	fun `rhythm uses only the last 10 intervals`() {
		// 10 old gaps of 2 days, then 10 gaps of 9 days.
		val old = (0..10).map { it * 2L }
		val recent = (1..10).map { 20 + it * 9L }
		assertEquals(9, Rhythm.days(days(*(old + recent).toLongArray())))
	}

	@Test
	fun `due on the usual day, soon the day before unless already shopped today`() {
		assertEquals(DUE, Rhythm.reason(7, 7, false))
		assertEquals(DUE, Rhythm.reason(7, 9, true))
		assertEquals(SOON, Rhythm.reason(7, 6, false))
		assertNull(Rhythm.reason(7, 6, true))
		assertNull(Rhythm.reason(7, 3, false))
		assertNull(Rhythm.reason(null, 30, false))
	}

	@Test
	fun `fridge follows the eggs example from the Food page`() {
		// Eggs every 4 days: day 1 plenty, day 3 a little left, day 4 out.
		assertEquals(PLENTY, Fridge.level(4, 1, false, 0))
		assertEquals(LITTLE, Fridge.level(4, 2, false, 0))
		assertEquals(LITTLE, Fridge.level(4, 3, false, 0))
		assertEquals(OUT, Fridge.level(4, 4, false, 0))
	}

	@Test
	fun `nothing in the fridge before the rhythm is known, except products bought for a recipe for 2 days`() {
		assertNull(Fridge.level(null, 0, false, 0))
		assertNull(Fridge.level(4, null, false, 0))
		assertEquals(PLENTY, Fridge.level(null, 2, true, 0))
		assertNull(Fridge.level(null, 3, true, 0))
	}

	@Test
	fun `each cooked takes one level down, never below out`() {
		assertEquals(LITTLE, Fridge.level(10, 1, false, 1))
		assertEquals(OUT, Fridge.level(10, 1, false, 2))
		assertEquals(OUT, Fridge.level(10, 1, false, 5))
	}

	@Test
	fun `kolkostruva day file becomes medians per category and a word index`() {
		val s = dev.lifestyle.food.shopping.Kolkostruva.summarize(PRICES_ZIP.inputStream())
		assertEquals(java.math.BigDecimal("3.20"), s.medians[7])
		assertEquals(java.math.BigDecimal("2.29"), s.medians[3])
		assertEquals(7, s.words["яйца"]?.first()?.first)
		assertEquals(listOf(3, 20), s.words["мляко"]?.map { it.first }) // two milks before one chocolate, both offered
		assert(s.samples.getValue(7).contains("яйца"))
	}
}
