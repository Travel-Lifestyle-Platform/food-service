package dev.lifestyle.food.shopping

import dev.lifestyle.food.NotFound
import dev.lifestyle.food.shopping.api.nameKey
import java.time.Instant
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/** Shopping's tables. Every statement is scoped by `identity_id`: a product id of another person behaves as unknown. */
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
	)

	/** A recorded purchase, as the event tells Finance about it. */
	data class Bought(val purchaseId: UUID, val boughtAt: Instant, val name: String, val nameKey: String, val category: Int?)

	data class Purchase(val productId: UUID, val boughtAt: Instant, val forRecipe: Boolean)

	fun all(identityId: UUID): List<Row> = db.sql(
		"""
		SELECT product_id, name, name_key, on_list, note, for_recipe, snoozed_until, category
		FROM shopping.product WHERE identity_id = ? ORDER BY name_key
		""",
	).param(identityId).query { rs, _ ->
		Row(
			rs.getObject("product_id", UUID::class.java), rs.getString("name"), rs.getString("name_key"),
			rs.getBoolean("on_list"), rs.getString("note"), rs.getBoolean("for_recipe"),
			rs.getTimestamp("snoozed_until")?.toInstant(), rs.getObject("category") as Int?,
		)
	}.list()

	/** The newest purchases per product, newest first: enough for the last 10 intervals even with several ticks on one day. */
	fun recentPurchases(identityId: UUID): List<Purchase> = db.sql(
		"""
		SELECT product_id, bought_at, for_recipe FROM (
			SELECT product_id, bought_at, for_recipe,
				row_number() OVER (PARTITION BY product_id ORDER BY bought_at DESC) AS n
			FROM shopping.purchase WHERE identity_id = ?
		) p WHERE n <= 31 ORDER BY bought_at DESC
		""",
	).param(identityId).query { rs, _ ->
		Purchase(rs.getObject("product_id", UUID::class.java), rs.getTimestamp("bought_at").toInstant(), rs.getBoolean("for_recipe"))
	}.list()

	/** Adds the product, or puts the known one back on the list (one product per name; the latest spelling wins). */
	fun add(identityId: UUID, name: String, note: String?, forRecipe: Boolean): UUID = db.sql(
		"""
		INSERT INTO shopping.product (identity_id, name, name_key, note, for_recipe) VALUES (?, ?, ?, ?, ?)
		ON CONFLICT (identity_id, name_key) DO UPDATE
		SET name = EXCLUDED.name, on_list = true, snoozed_until = NULL, for_recipe = EXCLUDED.for_recipe,
			note = COALESCE(EXCLUDED.note, shopping.product.note)
		RETURNING product_id
		""",
	).params(listOf(identityId, name.trim(), nameKey(name), note, forRecipe)).query(UUID::class.java).single()

	/** Records the purchase and takes the product off the list, in one transaction. */
	@Transactional
	fun bought(identityId: UUID, productId: UUID, at: Instant): Bought {
		val bought = db.sql(
			"""
			WITH p AS (SELECT product_id, identity_id, for_recipe, name, name_key, category FROM shopping.product WHERE product_id = ? AND identity_id = ?),
			ins AS (INSERT INTO shopping.purchase (product_id, identity_id, bought_at, for_recipe)
				SELECT product_id, identity_id, ?, for_recipe FROM p RETURNING purchase_id, bought_at)
			SELECT ins.purchase_id, ins.bought_at, p.name, p.name_key, p.category FROM ins, p
			""",
		).params(productId, identityId, java.sql.Timestamp.from(at))
			.query { rs, _ -> Bought(rs.getObject(1, UUID::class.java), rs.getTimestamp(2).toInstant(), rs.getString(3), rs.getString(4), rs.getObject(5) as Int?) }
			.optional().orElseThrow { NotFound() }
		db.sql("UPDATE shopping.product SET on_list = false, for_recipe = false, snoozed_until = NULL WHERE product_id = ?")
			.param(productId).update()
		return bought
	}

	fun find(identityId: UUID, productId: UUID): Row = all(identityId).firstOrNull { it.id == productId } ?: throw NotFound()

	fun setCategory(identityId: UUID, productId: UUID, category: Int?) {
		val changed = db.sql("UPDATE shopping.product SET category = ? WHERE product_id = ? AND identity_id = ?")
			.params(listOf(category, productId, identityId)).update()
		if (changed == 0) throw NotFound()
	}

	fun remove(identityId: UUID, productId: UUID) = change(
		"UPDATE shopping.product SET on_list = false, for_recipe = false WHERE product_id = ? AND identity_id = ?", productId, identityId,
	)

	fun snooze(identityId: UUID, productId: UUID, until: Instant) = change(
		"UPDATE shopping.product SET snoozed_until = ? WHERE product_id = ? AND identity_id = ?", java.sql.Timestamp.from(until), productId, identityId,
	)

	@Transactional
	fun deleteAll(identityId: UUID) {
		db.sql("DELETE FROM shopping.purchase WHERE identity_id = ?").param(identityId).update()
		db.sql("DELETE FROM shopping.product WHERE identity_id = ?").param(identityId).update()
	}

	fun deleteNudges(identityId: UUID) {
		db.sql("DELETE FROM shopping.nudge_sent WHERE identity_id = ?").param(identityId).update()
	}

	private fun change(sql: String, vararg params: Any) {
		if (db.sql(sql).params(*params).update() == 0) throw NotFound()
	}
}
