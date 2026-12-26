package dev.lifestyle.food.shopping

import dev.lifestyle.food.Outbox
import dev.lifestyle.food.shopping.api.Shopping
import dev.lifestyle.food.shopping.api.Stock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ShoppingService(
	private val products: Products,
	private val prices: Prices,
	private val outbox: Outbox,
	private val clock: Clock,
) : Shopping {

	data class Item(
		val id: UUID,
		val name: String,
		val note: String?,
		val onList: Boolean,
		val rhythmDays: Int?,
		val daysSince: Int?,
		val reason: Rhythm.Reason?,
		val price: Prices.Price?,
	)

	/** The price now, and the categories the name could be, for "this is not what I buy". */
	data class PriceChoice(val name: String, val price: Prices.Price?, val options: List<Prices.Option>, val category: Int?)

	/** The whole Shopping page in one answer: the list, what is due, and everything bought before. */
	data class Page(val list: List<Item>, val suggested: List<Item>, val known: List<Item>)

	fun page(identityId: UUID): Page {
		val now = clock.instant()
		val purchases = products.recentPurchases(identityId)
		val shoppedToday = purchases.firstOrNull()?.let { day(it.boughtAt) == today() } ?: false
		val byProduct = purchases.groupBy { it.productId }
		val own = prices.own(identityId)
		val items = products.all(identityId).map { row ->
			val days = byProduct[row.id].orEmpty().map { day(it.boughtAt) }
			val rhythm = Rhythm.days(days)
			val since = days.maxOrNull()?.let { ChronoUnit.DAYS.between(it, today()).toInt() }
			val snoozed = row.snoozedUntil?.isAfter(now) ?: false
			val reason = if (row.onList || snoozed) null else Rhythm.reason(rhythm, since, shoppedToday)
			Item(row.id, row.name, row.note, row.onList, rhythm, since, reason, own[row.nameKey] ?: prices.generic(row.name, row.category))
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

	/** The purchase and its event for Finance (an estimated expense) in one transaction (ADR-023). */
	@Transactional
	fun bought(identityId: UUID, productId: UUID) {
		val b = products.bought(identityId, productId, clock.instant())
		val price = prices.estimate(identityId, b.nameKey, b.name, b.category)
		outbox.add(
			"shopping", "purchase.recorded", 1, identityId,
			mapOf(
				"purchaseId" to b.purchaseId, "productName" to b.name, "productKey" to b.nameKey, "boughtAt" to b.boughtAt,
				"estimate" to price?.let { mapOf("amount" to it.amount, "currency" to it.currency) },
			),
		)
	}

	fun priceChoice(identityId: UUID, productId: UUID): PriceChoice {
		val row = products.find(identityId, productId)
		return PriceChoice(row.name, prices.estimate(identityId, row.nameKey, row.name, row.category), prices.options(row.name), row.category)
	}

	/** Another category (generic price) or the person's own price; both null = back to the name match. */
	@Transactional
	fun setPrice(identityId: UUID, productId: UUID, category: Int?, amount: java.math.BigDecimal?) {
		val row = products.find(identityId, productId)
		require(amount == null || (amount.signum() >= 0 && amount.stripTrailingZeros().scale() <= 2 && amount < java.math.BigDecimal(100_000))) {
			"A price is a positive number with up to two decimals."
		}
		products.setCategory(identityId, productId, category)
		if (amount != null) prices.setOwn(identityId, row.nameKey, amount, Prices.Source.MINE, clock.instant()) else prices.clearOwn(identityId, row.nameKey)
	}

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

	@Transactional
	override fun deleteAll(identityId: UUID) {
		products.deleteAll(identityId)
		prices.deleteAll(identityId)
		products.deleteNudges(identityId)
	}

	private fun validName(name: String) = require(name.trim().length in 1..100) { "A product name has 1 to 100 characters." }

	private fun day(at: Instant): LocalDate = LocalDate.ofInstant(at, clock.zone)

	private fun today(): LocalDate = LocalDate.now(clock)
}
