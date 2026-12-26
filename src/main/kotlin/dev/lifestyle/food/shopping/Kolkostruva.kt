package dev.lifestyle.food.shopping

import java.io.InputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Clock
import java.time.LocalDate
import java.util.zip.ZipInputStream
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.client.RestClient

/**
 * Generic prices from kolkostruva.bg open data (one zip a day, ~60 CSV files, one per store chain). Streamed once a
 * night; only the median retail price per category and a word → category index are kept (ADR-020: one generic price
 * per product, no store selection).
 */
@Component
class Kolkostruva(
	@Value("\${food.prices-url}") private val urlTemplate: String,
	private val jdbc: JdbcTemplate,
	private val tx: TransactionTemplate,
	private val clock: Clock,
) {
	private val log = LoggerFactory.getLogger(javaClass)
	private val http = RestClient.create()

	/** What one day's files say: median per category, a typical product name, and where each word belongs. */
	/** `words`: each word's categories with how often it appears in them, most frequent first (up to 3). */
	data class Summary(val medians: Map<Int, BigDecimal>, val samples: Map<Int, String>, val words: Map<String, List<Pair<Int, Int>>>)

	@EventListener(ApplicationReadyEvent::class)
	fun fillWhenEmpty() {
		// Either table empty (first start, or a migration rebuilt the word index): read the day's file again.
		if (jdbc.queryForObject("SELECT least((SELECT count(*) FROM shopping.generic_price), (SELECT count(*) FROM shopping.generic_word))", Int::class.java) == 0) {
			// 20 MB download and a few seconds of parsing: never in the way of the start-up.
			Thread.ofVirtual().name("kolkostruva").start { refresh() }
		}
	}

	@Scheduled(cron = "0 30 3 * * *", zone = "Europe/Sofia")
	fun refresh() {
		val today = LocalDate.now(clock)
		// The day's file appears after midnight; fall back a few days when the site is late or down.
		for (back in 0L..3L) {
			val day = today.minusDays(back)
			try {
				val summary = http.get().uri(urlTemplate.replace("{date}", day.toString()))
					.exchange { _, response ->
						if (!response.statusCode.is2xxSuccessful) null else summarize(response.body)
					}
				if (summary != null && summary.medians.isNotEmpty()) {
					save(day, summary)
					return
				}
			} catch (e: Exception) {
				log.warn("kolkostruva {} not read: {}", day, e.toString())
			}
		}
		log.warn("kolkostruva: no file in the last 4 days; yesterday's prices stay")
	}

	private fun save(day: LocalDate, s: Summary) = tx.executeWithoutResult {
		jdbc.update("DELETE FROM shopping.generic_price")
		jdbc.update("DELETE FROM shopping.generic_word")
		jdbc.batchUpdate(
			"INSERT INTO shopping.generic_price (category, median, sample, day) VALUES (?, ?, ?, ?)",
			s.medians.map { (category, median) -> arrayOf<Any>(category, median, s.samples.getValue(category), day) },
		)
		jdbc.batchUpdate(
			"INSERT INTO shopping.generic_word (word, category, hits) VALUES (?, ?, ?)",
			s.words.flatMap { (word, best) -> best.map { arrayOf<Any>(word, it.first, it.second) } },
		)
		log.info("kolkostruva {}: {} categories, {} words", day, s.medians.size, s.words.size)
	}

	companion object {
		// "<settlement>","<store>","<product>","<code>","<category>","<price>","<promo price>" — the store name may hold
		// unescaped quotes, so the line is read from its end.
		private val TAIL = Regex(""","([^"]*)","(\d+)","([\d.,]*)","([\d.,]*)"\s*$""")

		fun words(name: String): List<String> = name.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 3 }

		/** Reads the zip as a stream; memory grows with the number of price rows (doubles), not with the file size. */
		fun summarize(zip: InputStream): Summary {
			val prices = HashMap<Int, DoubleList>()
			val names = HashMap<Pair<String, Int>, Int>()
			// File names in the zip are not UTF-8 and are not used; a single-byte charset never fails on them.
			ZipInputStream(zip, Charsets.ISO_8859_1).use { entries ->
				while (entries.nextEntry != null) {
					val reader = entries.bufferedReader(Charsets.UTF_8)
					var first = true
					while (true) {
						val line = reader.readLine() ?: break
						if (first) { first = false; continue }
						val tail = TAIL.find(line) ?: continue
						val price = tail.groupValues[3].replace(',', '.').toDoubleOrNull() ?: continue
						if (price <= 0.0) continue
						val category = tail.groupValues[2].toInt()
						val name = line.substring(0, tail.range.first).substringAfterLast("\",\"").trim('"', ' ').lowercase()
						prices.getOrPut(category) { DoubleList() }.add(price)
						if (name.isNotEmpty()) names.merge(name to category, 1, Int::plus)
					}
				}
			}
			val medians = prices.mapValues { (_, list) -> BigDecimal(list.median()).setScale(2, RoundingMode.HALF_EVEN) }
			val samples = names.entries.groupBy({ it.key.second }) { it }.mapValues { (_, e) -> e.maxBy { it.value }.key.first }
			val wordCounts = HashMap<String, HashMap<Int, Int>>()
			for ((key, count) in names) {
				for (word in words(key.first).distinct()) wordCounts.getOrPut(word) { HashMap() }.merge(key.second, count, Int::plus)
			}
			val words = wordCounts.mapValues { (_, byCategory) ->
				byCategory.entries.filter { it.key in medians }.sortedByDescending { it.value }.take(3).map { it.toPair() }
			}.filterValues { it.isNotEmpty() }
			return Summary(medians, samples.filterKeys { it in medians }, words)
		}
	}

	/** A growable list of doubles, without boxing a million prices. */
	class DoubleList {
		private var values = DoubleArray(1024)
		private var size = 0

		fun add(v: Double) {
			if (size == values.size) values = values.copyOf(size * 2)
			values[size++] = v
		}

		fun median(): Double {
			val sorted = values.copyOf(size).also { it.sort() }
			return if (size % 2 == 1) sorted[size / 2] else (sorted[size / 2 - 1] + sorted[size / 2]) / 2
		}
	}
}
