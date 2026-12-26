package dev.lifestyle.food.shopping

import java.time.Instant
import java.util.UUID
import org.springframework.amqp.rabbit.annotation.RabbitListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * `finance.receipt.confirmed.v1` (ADR-023): the person confirmed a receipt; its matched lines become their own prices.
 * Only EUR receipts teach prices (shopping at home); a late or repeated event never overwrites a newer price.
 */
@Component
class ShoppingEvents(private val prices: Prices, private val json: JsonMapper) {

	@RabbitListener(queues = [RECEIPTS])
	@Transactional
	fun receiptConfirmed(body: ByteArray) {
		val event = json.readTree(body)
		val identityId = UUID.fromString(event.required("identityId").asString())
		val data = event.required("data")
		if (data.path("currency").asString("EUR") != "EUR") return
		val at = Instant.parse(data.required("purchasedAt").asString())
		for (line in data.path("lines")) {
			val key = line.path("productKey").asString("")
			val amount = line.path("amount").decimalValue()
			if (key.isNotBlank() && amount.signum() >= 0) prices.setOwn(identityId, key, amount, Prices.Source.RECEIPT, at)
		}
	}

	companion object {
		const val RECEIPTS = "food.receipt-confirmed"
	}
}
