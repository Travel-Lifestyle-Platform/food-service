package dev.lifestyle.food

import java.time.Clock
import java.util.UUID
import org.slf4j.LoggerFactory
import org.springframework.amqp.core.MessageBuilder
import org.springframework.amqp.core.MessageDeliveryMode
import org.springframework.amqp.core.MessageProperties
import org.springframework.amqp.rabbit.connection.ConnectionBlockedEvent
import org.springframework.amqp.rabbit.connection.ConnectionUnblockedEvent
import org.springframework.amqp.rabbit.core.RabbitTemplate
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * Transactional outbox (ADR-023): the event is written with the change that caused it, then sent with confirms and
 * deleted. A crash in between sends it again; consumers are idempotent. Same shape as finance-service's Outbox.
 */
@Component
class Outbox(private val db: JdbcClient, private val rabbit: RabbitTemplate, private val json: JsonMapper, private val clock: Clock) {

	private val log = LoggerFactory.getLogger(javaClass)

	// A broker under a resource alarm blocks publishers without an error; sending then would hang this thread.
	@Volatile
	private var blocked = false

	@EventListener
	fun blocked(event: ConnectionBlockedEvent) {
		blocked = true
		log.warn("broker blocks publishing: {}", event.reason)
	}

	@EventListener
	fun unblocked(event: ConnectionUnblockedEvent) {
		blocked = false
		log.info("broker accepts publishing again")
	}

	/** `type` "purchase.recorded", version 1 → routing key "purchase.recorded.v1" on `exchange`. */
	@Transactional(propagation = Propagation.MANDATORY)
	fun add(exchange: String, type: String, version: Int, identityId: UUID, data: Any) {
		val eventId = db.sql("SELECT uuidv7()").query(UUID::class.java).single()
		val envelope = linkedMapOf(
			"eventId" to eventId, "type" to type, "version" to version, "occurredAt" to clock.instant(),
			"identityId" to identityId, "data" to data,
		)
		db.sql("INSERT INTO shopping.outbox (event_id, exchange, routing_key, body) VALUES (?, ?, ?, ?)")
			.params(eventId, exchange, "$type.v$version", json.writeValueAsString(envelope)).update()
	}

	@Scheduled(fixedDelayString = "\${food.outbox-delay}")
	fun publish() {
		if (blocked) return
		val pending = db.sql("SELECT event_id, exchange, routing_key, body FROM shopping.outbox ORDER BY created_at LIMIT 100")
			.query { rs, _ -> listOf(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)) }.list()
		for ((id, exchange, key, body) in pending) {
			try {
				rabbit.invoke { ops ->
					ops.send(
						exchange, key,
						MessageBuilder.withBody(body.toByteArray()).setContentType(MessageProperties.CONTENT_TYPE_JSON)
							.setMessageId(id).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build(),
					)
					ops.waitForConfirmsOrDie(5_000)
				}
			} catch (e: Exception) {
				// Broker down or refusing: the row stays and the next run tries again.
				log.warn("event {} not sent yet: {}", key, e.toString())
				return
			}
			db.sql("DELETE FROM shopping.outbox WHERE event_id = ?::uuid").param(id).update()
		}
	}
}
