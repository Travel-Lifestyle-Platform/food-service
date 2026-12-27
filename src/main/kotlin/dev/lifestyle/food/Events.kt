package dev.lifestyle.food

import dev.lifestyle.food.household.Households
import java.util.UUID
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * "Delete with data" from identity-service (ADR-023): the person leaves their household; the household's Food and
 * Shopping rows go with its last member (ADR-025). Deleting twice is harmless.
 */
@Component
class Events(private val households: Households, private val json: JsonMapper) {

	@RabbitListener(queues = [DELETIONS])
	@Transactional
	fun deleted(body: ByteArray) {
		val identityId = UUID.fromString(json.readTree(body).required("identityId").asString())
		households.deleted(identityId)
	}

	companion object {
		const val DELETIONS = "food.identity-deleted"
	}
}
