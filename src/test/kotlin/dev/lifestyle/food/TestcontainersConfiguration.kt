package dev.lifestyle.food

import dev.lifestyle.food.shopping.ShoppingEvents
import org.springframework.amqp.core.BindingBuilder
import org.springframework.amqp.core.Declarables
import org.springframework.amqp.core.Queue
import org.springframework.amqp.core.QueueBuilder
import org.springframework.amqp.core.TopicExchange
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.rabbitmq.RabbitMQContainer
import org.testcontainers.utility.DockerImageName

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	fun postgresContainer() = PostgreSQLContainer(DockerImageName.parse("postgres:19"))

	@Bean
	@ServiceConnection
	fun rabbitContainer() = RabbitMQContainer(DockerImageName.parse("rabbitmq:4.4.2-management-alpine"))

	/** The shape of the broker definitions in platform-infrastructure; tests start with an empty broker. */
	@Bean
	fun topology(): Declarables {
		val shopping = TopicExchange("shopping")
		val finance = TopicExchange("finance")
		val identity = TopicExchange("identity")
		val receipts = consumer(ShoppingEvents.RECEIPTS)
		val deletions = consumer(Events.DELETIONS)
		val seen = Queue(SEEN)
		return Declarables(
			shopping, finance, identity, receipts, deletions, seen,
			BindingBuilder.bind(receipts).to(finance).with("receipt.confirmed.v1"),
			BindingBuilder.bind(deletions).to(identity).with("identity.deleted.v1"),
			BindingBuilder.bind(seen).to(shopping).with("#"),
		)
	}

	private fun consumer(name: String) = QueueBuilder.durable(name).quorum().deliveryLimit(3).build()

	companion object {
		/** Sees everything food-service publishes. */
		const val SEEN = "test.shopping-events"
	}
}
