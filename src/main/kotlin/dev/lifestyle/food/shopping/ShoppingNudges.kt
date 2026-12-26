package dev.lifestyle.food.shopping

import dev.lifestyle.food.Outbox
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate

/** Shopping's nudge (ADR-022): in the morning, what is due by the person's own rhythm. Suggests, never adds anything. */
@Component
class ShoppingNudges(
	private val db: JdbcClient,
	private val shopping: ShoppingService,
	private val outbox: Outbox,
	private val tx: TransactionTemplate,
	private val clock: Clock,
) {

	@Scheduled(cron = "\${food.nudge-cron:0 30 7 * * *}", zone = "Europe/Sofia")
	fun morning() {
		val today = LocalDate.now(clock).toString()
		for (identityId in db.sql("SELECT DISTINCT identity_id FROM shopping.product").query(UUID::class.java).list().filterNotNull()) {
			val due = shopping.page(identityId).suggested.filter { it.reason == Rhythm.Reason.DUE }.map { it.name }
			if (due.isEmpty()) continue
			val text = "Time to buy: " + due.take(5).joinToString(", ") + if (due.size > 5) " and ${due.size - 5} more" else ""
			tx.executeWithoutResult {
				val fresh = db.sql("INSERT INTO shopping.nudge_sent (identity_id, kind, period) VALUES (?, 'due', ?) ON CONFLICT DO NOTHING")
					.params(identityId, today).update()
				if (fresh == 1) {
					outbox.add(
						"shopping", "nudge.ready", 1, identityId,
						mapOf(
							"recipient" to identityId, "text" to text, "topic" to "SHOPPING",
							"expiresAt" to clock.instant().plusSeconds(86_400), "url" to "/shopping",
						),
					)
				}
			}
		}
	}
}
