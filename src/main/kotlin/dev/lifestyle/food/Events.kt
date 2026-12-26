package dev.lifestyle.food

import dev.lifestyle.food.kitchen.Kitchen
import dev.lifestyle.food.shopping.api.Shopping
import java.util.UUID
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/** "Delete with data" from identity-service (ADR-023): every Food and Shopping row of that person. Deleting twice is harmless. */
@Component
class Events(private val shopping: Shopping, private val kitchen: Kitchen, private val json: JsonMapper) {

	@RabbitListener(queues = [DELETIONS])
	@Transactional
	fun deleted(body: ByteArray) {
		val identityId = UUID.fromString(json.readTree(body).required("identityId").asString())
		kitchen.deleteAll(identityId)
		shopping.deleteAll(identityId)
	}

	companion object {
		const val DELETIONS = "food.identity-deleted"
	}
}
