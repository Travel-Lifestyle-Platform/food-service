package dev.lifestyle.food.shopping

import dev.lifestyle.food.Outbox
import dev.lifestyle.food.household.Households
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/**
 * Shopping's nudge (ADR-022): in the morning, what is due by the household's rhythm, to every member (each with their
 * own quiet hours and topics in notification-service). Suggests, never adds anything. When someone buys, the others'
 * card is replaced by what is still due, or taken away (same key).
 */
@Component
class ShoppingNudges(
	private val db: JdbcClient,
	private val shopping: ShoppingService,
	private val households: Households,
	private val outbox: Outbox,
	private val tx: TransactionTemplate,
	private val clock: Clock,
) {

	@Scheduled(cron = "\${food.nudge-cron:0 30 7 * * *}", zone = "Europe/Sofia")
	fun morning() {
		val today = LocalDate.now(clock).toString()
		for (household in db.sql("SELECT DISTINCT household_id FROM shopping.product").query(UUID::class.java).list().filterNotNull()) {
			val text = text(household) ?: continue
			tx.executeWithoutResult {
				for (member in households.members(household)) {
					val fresh = db.sql("INSERT INTO shopping.nudge_sent (identity_id, kind, period) VALUES (?, 'due', ?) ON CONFLICT DO NOTHING")
						.params(member, today).update()
					if (fresh == 1) send(member, text, today)
				}
			}
		}
	}

	/** After a purchase: whoever got today's card sees only what is still due (or no card at all). */
	fun bought(household: UUID) {
		val today = LocalDate.now(clock).toString()
		val told = households.members(household).filter {
			db.sql("SELECT count(*) FROM shopping.nudge_sent WHERE identity_id = ? AND kind = 'due' AND period = ?").params(it, today)
				.query(Int::class.java).single() > 0
		}
		if (told.isEmpty()) return
		val text = text(household)
		tx.executeWithoutResult { told.forEach { send(it, text, today) } }
	}

	private fun text(household: UUID): String? {
		val due = shopping.page(household).suggested.filter { it.reason == Rhythm.Reason.DUE }.map { it.name }
		if (due.isEmpty()) return null
		return "Time to buy: " + due.take(5).joinToString(", ") + if (due.size > 5) " and ${due.size - 5} more" else ""
	}

	/** `text` null takes the card away. */
	private fun send(recipient: UUID, text: String?, today: String) = outbox.add(
		"shopping", "nudge.ready", 1, recipient,
		mapOf(
			"recipient" to recipient, "text" to text, "topic" to "SHOPPING", "key" to "shopping-due:$today",
			"expiresAt" to clock.instant().plusSeconds(86_400), "url" to "/shopping",
		),
	)
}
