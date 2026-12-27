package dev.lifestyle.food.kitchen

import dev.lifestyle.food.shopping.api.Shopping
import dev.lifestyle.food.shopping.api.nameKey
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.springframework.stereotype.Service

/** Food: the fridge and recipes. Knows Shopping only through its api package (ADR-019). */
@Service
class Kitchen(private val recipes: Recipes, private val shopping: Shopping, private val clock: Clock) {

	data class Shelf(val name: String, val level: Fridge.Level, val daysSince: Int, val rhythmDays: Int?)

	data class Needed(val name: String, val amount: String?, val have: Boolean, val onList: Boolean)

	data class Dish(val id: UUID, val name: String, val ingredients: List<Needed>)

	data class Page(val fridge: List<Shelf>, val recipes: List<Dish>)

	private data class Known(val shelf: Shelf?, val onList: Boolean)

	fun page(householdId: UUID): Page {
		val known = known(householdId)
		val dishes = recipes.all(householdId).map { dish(it, known) }
		return Page(known.values.mapNotNull { it.shelf }.sortedWith(compareBy({ it.level }, { it.name.lowercase() })), dishes)
	}

	fun create(householdId: UUID, name: String, ingredients: List<Recipes.Ingredient>): UUID {
		validate(name, ingredients)
		return recipes.create(householdId, name, ingredients)
	}

	fun replace(householdId: UUID, recipeId: UUID, name: String, ingredients: List<Recipes.Ingredient>) {
		validate(name, ingredients)
		recipes.replace(householdId, recipeId, name, ingredients)
	}

	fun delete(householdId: UUID, recipeId: UUID) = recipes.delete(householdId, recipeId)

	/** Puts what is missing and not yet listed on the shopping list; returns how many were added. */
	fun shop(householdId: UUID, addedBy: UUID, recipeId: UUID): Int {
		val missing = dish(recipes.one(householdId, recipeId), known(householdId)).ingredients
			.filter { !it.have && !it.onList }.distinctBy { it.name.lowercase() }.map { it.name }
		shopping.addToList(householdId, addedBy, missing, forRecipe = true)
		return missing.size
	}

	/** Human 2026-12-24: cooking takes each ingredient one level down in the fridge. */
	fun cooked(householdId: UUID, recipeId: UUID) {
		recipes.used(householdId, recipes.one(householdId, recipeId).ingredients.map { nameKey(it.name) }.toSet())
	}

	fun deleteAll(householdId: UUID) = recipes.deleteAll(householdId)

	/** Household `from` joins `into` (ADR-025): recipes and "cooked" marks come along. */
	fun merge(from: UUID, into: UUID) = recipes.merge(from, into)

	private fun dish(recipe: Recipes.Recipe, known: Map<String, Known>) = Dish(recipe.id, recipe.name, recipe.ingredients.map {
		val k = known[nameKey(it.name)]
		Needed(it.name, it.amount, k?.shelf != null && k.shelf.level != Fridge.Level.OUT, k?.onList ?: false)
	})

	private fun known(householdId: UUID): Map<String, Known> {
		val today = LocalDate.now(clock)
		val used = recipes.usedAt(householdId)
		return shopping.stock(householdId).associate { s ->
			val since = s.lastBoughtAt?.let { ChronoUnit.DAYS.between(LocalDate.ofInstant(it, clock.zone), today).toInt() }
			val timesUsed = used[s.nameKey].orEmpty().count { s.lastBoughtAt != null && it.isAfter(s.lastBoughtAt) }
			val level = Fridge.level(s.rhythmDays, since, s.lastBoughtForRecipe, timesUsed)
			s.nameKey to Known(level?.let { Shelf(s.name, it, since!!, s.rhythmDays) }, s.onList)
		}
	}

	private fun validate(name: String, ingredients: List<Recipes.Ingredient>) {
		require(name.trim().length in 1..100) { "A recipe name has 1 to 100 characters." }
		require(ingredients.size in 1..50) { "A recipe has 1 to 50 ingredients." }
		require(ingredients.all { it.name.trim().length in 1..100 }) { "An ingredient name has 1 to 100 characters." }
		require(ingredients.all { (it.amount?.length ?: 0) <= 50 }) { "An amount can be up to 50 characters." }
	}
}
