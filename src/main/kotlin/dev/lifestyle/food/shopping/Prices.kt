package dev.lifestyle.food.shopping

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

/**
 * What a product probably costs: the person's own price (last receipt, or typed in) wins; otherwise the generic
 * kolkostruva.bg median of the category the name matches (or the category the person picked). Always orientational.
 */
@Repository
class Prices(private val db: JdbcClient) {

	enum class Source { RECEIPT, MINE, GENERIC }

	data class Price(val amount: BigDecimal, val currency: String, val source: Source)

	/** A category the name could belong to, shown by a typical product of it ("ЯЙЦА М 10БР · 3.20"). */
	data class Option(val category: Int, val sample: String, val median: BigDecimal)

	fun own(householdId: UUID): Map<String, Price> = db.sql("SELECT name_key, amount, currency, source FROM shopping.price WHERE household_id = ?")
		.param(householdId)
		.query { rs, _ -> rs.getString(1) to Price(rs.getBigDecimal(2), rs.getString(3), Source.valueOf(rs.getString(4))) }
		.list().toMap()

	fun estimate(householdId: UUID, nameKey: String, name: String, category: Int?): Price? =
		own(householdId)[nameKey] ?: generic(name, category)

	fun generic(name: String, category: Int?): Price? {
		val chosen = category ?: options(name).firstOrNull()?.category ?: return null
		return db.sql("SELECT median FROM shopping.generic_price WHERE category = ?").param(chosen)
			.query(BigDecimal::class.java).optional().map { Price(it, "EUR", Source.GENERIC) }.orElse(null)
	}

	/**
	 * Up to three categories, best first. The day's names are Bulgarian, so common English names are translated first
	 * ("milk" → "мляко"); whole words count before word beginnings ("milk" must not find "Milka" chocolate).
	 */
	fun options(name: String): List<Option> {
		val words = Kolkostruva.words(name).map { ENGLISH[it] ?: it }.distinct()
		if (words.isEmpty()) return emptyList()
		val exact = match("w.word = ANY (?)", words.toTypedArray())
		if (exact.isNotEmpty()) return exact
		val prefixes = words.filter { it.length >= 4 }.map { it.replace("%", "").replace("_", "") + "%" }
		return if (prefixes.isEmpty()) emptyList() else match("w.word LIKE ANY (?)", prefixes.toTypedArray())
	}

	private fun match(condition: String, words: Array<String>): List<Option> = db.sql(
		"""
		SELECT w.category, p.sample, p.median FROM shopping.generic_word w JOIN shopping.generic_price p USING (category)
		WHERE $condition GROUP BY w.category, p.sample, p.median ORDER BY sum(w.hits) DESC LIMIT 3
		""",
	).param(words).query { rs, _ -> Option(rs.getInt(1), rs.getString(2), rs.getBigDecimal(3)) }.list()

	companion object {
		// shortcut: a small hand-made list of everyday products; extend it when a common English name finds nothing.
		val ENGLISH = mapOf(
			"milk" to "мляко", "egg" to "яйца", "eggs" to "яйца", "bread" to "хляб", "cheese" to "сирене", "butter" to "масло",
			"yogurt" to "кисело", "yoghurt" to "кисело", "chicken" to "пиле", "meat" to "месо", "pork" to "свинско", "beef" to "телешко",
			"mince" to "кайма", "sausage" to "наденица", "sausages" to "наденица", "ham" to "шунка", "apple" to "ябълки",
			"apples" to "ябълки", "banana" to "банани", "bananas" to "банани", "tomato" to "домати", "tomatoes" to "домати",
			"cucumber" to "краставици", "cucumbers" to "краставици", "potato" to "картофи", "potatoes" to "картофи", "onion" to "лук",
			"onions" to "лук", "carrot" to "моркови", "carrots" to "моркови", "lemon" to "лимони", "lemons" to "лимони",
			"orange" to "портокали", "oranges" to "портокали", "rice" to "ориз", "pasta" to "макарони", "flour" to "брашно",
			"sugar" to "захар", "salt" to "сол", "oil" to "олио", "water" to "вода", "juice" to "сок", "coffee" to "кафе", "tea" to "чай",
			"beer" to "бира", "wine" to "вино", "chocolate" to "шоколад", "beans" to "боб", "lentils" to "леща", "fish" to "риба",
		)
	}

	fun setOwn(householdId: UUID, nameKey: String, amount: BigDecimal, source: Source, at: Instant) {
		// A receipt from before the last price does not overwrite it (events can arrive late or twice).
		db.sql(
			"""
			INSERT INTO shopping.price (household_id, name_key, amount, currency, source, at) VALUES (?, ?, ?, 'EUR', ?, ?)
			ON CONFLICT (household_id, name_key) DO UPDATE SET amount = EXCLUDED.amount, source = EXCLUDED.source, at = EXCLUDED.at
			WHERE shopping.price.at <= EXCLUDED.at
			""",
		).params(householdId, nameKey, amount, source.name, java.sql.Timestamp.from(at)).update()
	}

	fun clearOwn(householdId: UUID, nameKey: String) {
		db.sql("DELETE FROM shopping.price WHERE household_id = ? AND name_key = ?").params(householdId, nameKey).update()
	}

	fun deleteAll(householdId: UUID) {
		db.sql("DELETE FROM shopping.price WHERE household_id = ?").param(householdId).update()
	}
}
