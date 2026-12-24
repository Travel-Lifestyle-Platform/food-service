package dev.lifestyle.food.shopping.api

import java.time.Instant
import java.util.UUID

/** All that Food may know about Shopping (ADR-019): a later shopping-service would offer the same over HTTP. */
interface Shopping {

	/** Every product the person has bought or listed, with what was learned about it. */
	fun stock(identityId: UUID): List<Stock>

	/** Puts these products on the list; `forRecipe` makes them count as at home for a short while once bought. */
	fun addToList(identityId: UUID, names: List<String>, forRecipe: Boolean)

	fun deleteAll(identityId: UUID)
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
