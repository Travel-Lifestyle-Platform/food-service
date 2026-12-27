package dev.lifestyle.food.kitchen

import dev.lifestyle.food.NotFound
import dev.lifestyle.food.shopping.api.nameKey
import java.time.Instant
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/** Food's tables; every statement is scoped by `household_id`, like Shopping's. */
@Repository
class Recipes(private val db: JdbcClient) {

	data class Ingredient(val name: String, val amount: String? = null)

	data class Recipe(val id: UUID, val name: String, val ingredients: List<Ingredient>)

	fun all(householdId: UUID): List<Recipe> {
		val rows = db.sql(
			"""
			SELECT r.recipe_id, r.name AS recipe, i.name, i.amount
			FROM kitchen.recipe r LEFT JOIN kitchen.ingredient i USING (recipe_id)
			WHERE r.household_id = ? ORDER BY r.created_at DESC, i.position
			""",
		).param(householdId).query { rs, _ ->
			Triple(rs.getObject("recipe_id", UUID::class.java), rs.getString("recipe"), rs.getString("name")?.let { Ingredient(it, rs.getString("amount")) })
		}.list()
		return rows.groupBy { it.first }.map { (id, r) -> Recipe(id, r.first().second, r.mapNotNull { it.third }) }
	}

	fun one(householdId: UUID, recipeId: UUID): Recipe = all(householdId).find { it.id == recipeId } ?: throw NotFound()

	@Transactional
	fun create(householdId: UUID, name: String, ingredients: List<Ingredient>): UUID {
		val id = db.sql("INSERT INTO kitchen.recipe (household_id, name) VALUES (?, ?) RETURNING recipe_id")
			.params(householdId, name.trim()).query(UUID::class.java).single()
		insertIngredients(id, ingredients)
		return id
	}

	@Transactional
	fun replace(householdId: UUID, recipeId: UUID, name: String, ingredients: List<Ingredient>) {
		if (db.sql("UPDATE kitchen.recipe SET name = ? WHERE recipe_id = ? AND household_id = ?").params(name.trim(), recipeId, householdId).update() == 0) {
			throw NotFound()
		}
		db.sql("DELETE FROM kitchen.ingredient WHERE recipe_id = ?").param(recipeId).update()
		insertIngredients(recipeId, ingredients)
	}

	fun delete(householdId: UUID, recipeId: UUID) {
		if (db.sql("DELETE FROM kitchen.recipe WHERE recipe_id = ? AND household_id = ?").params(recipeId, householdId).update() == 0) throw NotFound()
	}

	fun used(householdId: UUID, nameKeys: Set<String>) {
		nameKeys.forEach { db.sql("INSERT INTO kitchen.used (household_id, name_key) VALUES (?, ?)").params(householdId, it).update() }
	}

	/** When each product was marked as used (cooked), per name key. */
	fun usedAt(householdId: UUID): Map<String, List<Instant>> = db.sql("SELECT name_key, used_at FROM kitchen.used WHERE household_id = ?")
		.param(householdId).query { rs, _ -> rs.getString("name_key") to rs.getTimestamp("used_at").toInstant() }.list()
		.groupBy({ it.first }, { it.second })

	@Transactional
	fun deleteAll(householdId: UUID) {
		db.sql("DELETE FROM kitchen.used WHERE household_id = ?").param(householdId).update()
		db.sql("DELETE FROM kitchen.recipe WHERE household_id = ?").param(householdId).update()
	}

	@Transactional
	fun merge(from: UUID, into: UUID) {
		db.sql("UPDATE kitchen.recipe SET household_id = ? WHERE household_id = ?").params(into, from).update()
		db.sql("UPDATE kitchen.used SET household_id = ? WHERE household_id = ?").params(into, from).update()
	}

	private fun insertIngredients(recipeId: UUID, ingredients: List<Ingredient>) {
		ingredients.forEachIndexed { i, it ->
			db.sql("INSERT INTO kitchen.ingredient (recipe_id, position, name, name_key, amount) VALUES (?, ?, ?, ?, ?)")
				.params(listOf(recipeId, i, it.name.trim(), nameKey(it.name), it.amount?.trim()?.ifEmpty { null })).update()
		}
	}
}
