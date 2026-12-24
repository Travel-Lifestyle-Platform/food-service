package dev.lifestyle.food.shopping

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How often a product is bought and whether it is due. Pure, so the rules are tested without a clock or a database. */
object Rhythm {

	// Human 2026-12-24: median of the last 10 intervals; it starts with the first interval (2 purchases).
	const val INTERVALS = 10

	enum class Reason { DUE, SOON }

	/** Median days between purchases on different days, or null before the second purchase day. */
	fun days(purchaseDays: Collection<LocalDate>): Int? {
		val days = purchaseDays.distinct().sorted()
		val intervals = days.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b).toInt() }.takeLast(INTERVALS).sorted()
		if (intervals.isEmpty()) return null
		val mid = intervals.size / 2
		// Even count: the mean of the middle two, rounded half up (3 and 4 days → 4).
		return if (intervals.size % 2 == 1) intervals[mid] else (intervals[mid - 1] + intervals[mid] + 1) / 2
	}

	/** Due once the usual gap has passed; "soon" the day before, unless the person already shopped today. */
	fun reason(rhythmDays: Int?, daysSince: Int?, shoppedToday: Boolean): Reason? = when {
		rhythmDays == null || daysSince == null -> null
		daysSince >= rhythmDays -> Reason.DUE
		daysSince == rhythmDays - 1 && !shoppedToday -> Reason.SOON
		else -> null
	}
}
