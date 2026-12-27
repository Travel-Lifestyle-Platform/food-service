package dev.lifestyle.food.shopping

import dev.lifestyle.food.NotFound
import dev.lifestyle.food.shopping.api.nameKey
import java.time.Instant
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/** Shopping's tables. Every statement is scoped by `household_id` (ADR-025): a product id of another household behaves as unknown. */
@Repository
class Products(private val db: JdbcClient) {

	data class Row(
		val id: UUID,
		val name: String,
		val nameKey: String,
		val onList: Boolean,
		val note: String?,
		val forRecipe: Boolean,
		val snoozedUntil: Instant?,
		val category: Int?,
		val addedBy: UUID?,
	)

	/** A recorded purchase, as the event tells Finance about it. */
	data class Bought(val purchaseId: UUID, val boughtAt: Instant, val name: String, val nameKey: String, val category: Int?)

	data class Purchase(val productId: UUID, val boughtAt: Instant, val forRecipe: Boolean, val boughtBy: UUID)

	fun all(householdId: UUID): List<Row> = db.sql(
		"""
		SELECT product_id, name, name_key, on_list, note, for_recipe, snoozed_until, category, added_by
		FROM shopping.product WHERE household_id = ? ORDER BY name_key
		""",
	).param(householdId).query { rs, _ ->
		Row(
			rs.getObject("product_id", UUID::class.java), rs.getString("name"), rs.getString("name_key"),
			rs.getBoolean("on_list"), rs.getString("note"), rs.getBoolean("for_recipe"),
			rs.getTimestamp("snoozed_until")?.toInstant(), rs.getObject("category") as Int?, rs.getObject("added_by", UUID::class.java),
		)
	}.list()

	/**
	 * The newest purchases per product by anyone in the household, newest first: enough for the last 10 intervals even
	 * with several ticks on one day. The rhythm learns from every member.
	 */
	fun recentPurchases(householdId: UUID): List<Purchase> = db.sql(
		"""
		SELECT product_id, bought_at, for_recipe, identity_id FROM (
			SELECT u.product_id, u.bought_at, u.for_recipe, u.identity_id,
				row_number() OVER (PARTITION BY u.product_id ORDER BY u.bought_at DESC) AS n
			FROM shopping.purchase u JOIN shopping.product p USING (product_id) WHERE p.household_id = ?
		) p WHERE n <= 31 ORDER BY bought_at DESC
		""",
	).param(householdId).query { rs, _ ->
		Purchase(
			rs.getObject("product_id", UUID::class.java), rs.getTimestamp("bought_at").toInstant(), rs.getBoolean("for_recipe"),
			rs.getObject("identity_id", UUID::class.java),
		)
	}.list()

	/** Adds the product, or puts the known one back on the list (one product per name; the latest spelling wins). */
	fun add(householdId: UUID, addedBy: UUID, name: String, note: String?, forRecipe: Boolean): UUID = db.sql(
		"""
		INSERT INTO shopping.product (household_id, name, name_key, note, for_recipe, added_by) VALUES (?, ?, ?, ?, ?, ?)
		ON CONFLICT (household_id, name_key) DO UPDATE
		SET name = EXCLUDED.name, on_list = true, snoozed_until = NULL, for_recipe = EXCLUDED.for_recipe,
			note = COALESCE(EXCLUDED.note, shopping.product.note), added_by = EXCLUDED.added_by
		RETURNING product_id
		""",
	).params(listOf(householdId, name.trim(), nameKey(name), note, forRecipe, addedBy)).query(UUID::class.java).single()

	/** Records the purchase and takes the product off the list, in one transaction. */
	@Transactional
	fun bought(householdId: UUID, buyer: UUID, productId: UUID, at: Instant): Bought {
		val bought = db.sql(
			"""
			WITH p AS (SELECT product_id, for_recipe, name, name_key, category FROM shopping.product WHERE product_id = ? AND household_id = ?),
			ins AS (INSERT INTO shopping.purchase (product_id, identity_id, bought_at, for_recipe)
				SELECT product_id, ?, ?, for_recipe FROM p RETURNING purchase_id, bought_at)
			SELECT ins.purchase_id, ins.bought_at, p.name, p.name_key, p.category FROM ins, p
			""",
		).params(productId, householdId, buyer, java.sql.Timestamp.from(at))
			.query { rs, _ -> Bought(rs.getObject(1, UUID::class.java), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getString(4), rs.getObject(5) as Int?) }
			.optional().orElseThrow { NotFound() }
		db.sql("UPDATE shopping.product SET on_list = false, for_recipe = false, snoozed_until = NULL WHERE product_id = ?")
			.param(productId).update()
		return bought
	}

	fun find(householdId: UUID, productId: UUID): Row = all(householdId).firstOrNull { it.id == productId } ?: throw NotFound()

	fun setCategory(householdId: UUID, productId: UUID, category: Int?) {
		val changed = db.sql("UPDATE shopping.product SET category = ? WHERE product_id = ? AND household_id = ?")
			.params(listOf(category, productId, householdId)).update()
		if (changed == 0) throw NotFound()
	}

	fun remove(householdId: UUID, productId: UUID) = change(
		"UPDATE shopping.product SET on_list = false, for_recipe = false WHERE product_id = ? AND household_id = ?", productId, householdId,
	)

	fun snooze(householdId: UUID, productId: UUID, until: Instant) = change(
		"UPDATE shopping.product SET snoozed_until = ? WHERE product_id = ? AND household_id = ?", java.sql.Timestamp.from(until), productId, householdId,
	)

	/** Purchases go with their products (ON DELETE CASCADE). */
	fun deleteAll(householdId: UUID) {
		db.sql("DELETE FROM shopping.product WHERE household_id = ?").param(householdId).update()
	}

	fun forgetAdder(identityId: UUID) {
		db.sql("UPDATE shopping.product SET added_by = NULL WHERE added_by = ?").param(identityId).update()
	}

	/** The nudges sent to this person. */
	fun deleteNudges(identityId: UUID) {
		db.sql("DELETE FROM shopping.nudge_sent WHERE identity_id = ?").param(identityId).update()
	}

	/**
	 * Merges household `from` into `into` (ADR-025): same product name = one product, purchases kept; the listed flag,
	 * note and recipe mark carry over. Typed prices move unless `into` has its own for that name.
	 */
	@Transactional
	fun merge(from: UUID, into: UUID) {
		db.sql(
			"""
			WITH pairs AS (
				SELECT f.product_id AS old_id, t.product_id AS new_id, f.on_list, f.note, f.for_recipe
				FROM shopping.product f JOIN shopping.product t ON t.name_key = f.name_key AND t.household_id = ?
				WHERE f.household_id = ?
			), moved AS (
				UPDATE shopping.purchase u SET product_id = pairs.new_id FROM pairs WHERE u.product_id = pairs.old_id
			)
			UPDATE shopping.product t SET on_list = t.on_list OR pairs.on_list, note = COALESCE(t.note, pairs.note),
				for_recipe = t.for_recipe OR pairs.for_recipe
			FROM pairs WHERE t.product_id = pairs.new_id
			""",
		).params(into, from).update()
		db.sql("DELETE FROM shopping.product f WHERE household_id = ? AND EXISTS (SELECT 1 FROM shopping.product t WHERE t.household_id = ? AND t.name_key = f.name_key)")
			.params(from, into).update()
		db.sql("UPDATE shopping.product SET household_id = ? WHERE household_id = ?").params(into, from).update()
		db.sql("DELETE FROM shopping.price f WHERE household_id = ? AND EXISTS (SELECT 1 FROM shopping.price t WHERE t.household_id = ? AND t.name_key = f.name_key)")
			.params(from, into).update()
		db.sql("UPDATE shopping.price SET household_id = ? WHERE household_id = ?").params(into, from).update()
	}

	private fun change(sql: String, vararg params: Any) {
		if (db.sql(sql).params(*params).update() == 0) throw NotFound()
	}
}
