package dev.lifestyle.food.shopping

import dev.lifestyle.food.shopping.api.Shopping
import dev.lifestyle.food.shopping.api.Stock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.springframework.stereotype.Service

@Service
class ShoppingService(private val products: Products, private val clock: Clock) : Shopping {

	data class Item(
		val id: UUID,
		val name: String,
		val note: String?,
		val onList: Boolean,
		val rhythmDays: Int?,
		val daysSince: Int?,
		val reason: Rhythm.Reason?,
	)

	/** The whole Shopping page in one answer: the list, what is due, and everything bought before. */
	data class Page(val list: List<Item>, val suggested: List<Item>, val known: List<Item>)

	fun page(identityId: UUID): Page {
		val now = clock.instant()
		val purchases = products.recentPurchases(identityId)
		val shoppedToday = purchases.firstOrNull()?.let { day(it.boughtAt) == today() } ?: false
		val byProduct = purchases.groupBy { it.productId }
		val items = products.all(identityId).map { row ->
			val days = byProduct[row.id].orEmpty().map { day(it.boughtAt) }
			val rhythm = Rhythm.days(days)
			val since = days.maxOrNull()?.let { ChronoUnit.DAYS.between(it, today()).toInt() }
			val snoozed = row.snoozedUntil?.isAfter(now) ?: false
			val reason = if (row.onList || snoozed) null else Rhythm.reason(rhythm, since, shoppedToday)
			Item(row.id, row.name, row.note, row.onList, rhythm, since, reason)
		}
		val (list, rest) = items.partition { it.onList }
		val (suggested, known) = rest.partition { it.reason != null }
		return Page(list, suggested.sortedWith(compareBy({ it.reason }, { -(it.daysSince!! - it.rhythmDays!!) })), known)
	}

	fun add(identityId: UUID, name: String, note: String?): UUID {
		validName(name)
		require(note == null || note.length <= 200) { "A note can be up to 200 characters." }
		return products.add(identityId, name, note?.trim()?.ifEmpty { null }, forRecipe = false)
	}

	fun bought(identityId: UUID, productId: UUID) = products.bought(identityId, productId, clock.instant())

	fun remove(identityId: UUID, productId: UUID) = products.remove(identityId, productId)

	fun snooze(identityId: UUID, productId: UUID) = products.snooze(identityId, productId, clock.instant().plus(Duration.ofDays(1)))

	override fun stock(identityId: UUID): List<Stock> {
		val byProduct = products.recentPurchases(identityId).groupBy { it.productId }
		return products.all(identityId).map { row ->
			val purchases = byProduct[row.id].orEmpty()
			Stock(
				row.name, row.nameKey, row.onList, purchases.firstOrNull()?.boughtAt,
				purchases.firstOrNull()?.forRecipe ?: false, Rhythm.days(purchases.map { day(it.boughtAt) }),
			)
		}
	}

	override fun addToList(identityId: UUID, names: List<String>, forRecipe: Boolean) {
		names.forEach { validName(it); products.add(identityId, it, null, forRecipe) }
	}

	override fun deleteAll(identityId: UUID) = products.deleteAll(identityId)

	private fun validName(name: String) = require(name.trim().length in 1..100) { "A product name has 1 to 100 characters." }

	private fun day(at: Instant): LocalDate = LocalDate.ofInstant(at, clock.zone)

	private fun today(): LocalDate = LocalDate.now(clock)
}
