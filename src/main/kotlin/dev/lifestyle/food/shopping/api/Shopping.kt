package dev.lifestyle.food.shopping.api

import java.time.Instant
import java.util.UUID

/** All that Food may know about Shopping (ADR-019): a later shopping-service would offer the same over HTTP. */
interface Shopping {

	/** Every product the household has bought or listed, with what was learned about it. */
	fun stock(householdId: UUID): List<Stock>

	/** Puts these products on the list; `forRecipe` makes them count as at home for a short while once bought. */
	fun addToList(householdId: UUID, addedBy: UUID, names: List<String>, forRecipe: Boolean)

	fun deleteAll(householdId: UUID)

	/** Household `from` joins `into` (ADR-025): same names become one product, purchases kept. */
	fun merge(from: UUID, into: UUID)

	/** A person is deleted: what is only about them (nudges sent, "added by"); the household's list stays. */
	fun forget(identityId: UUID)
}

data class Stock(
	val name: String,
	val nameKey: String,
	val onList: Boolean,
	val lastBoughtAt: Instant?,
	val lastBoughtForRecipe: Boolean,
	val rhythmDays: Int?,
)

/** The same product however it is typed: "Milk ", "milk" and "MILK" are one product. */
fun nameKey(name: String): String = name.trim().lowercase()
