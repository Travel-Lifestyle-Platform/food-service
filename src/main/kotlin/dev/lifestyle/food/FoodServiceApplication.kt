package dev.lifestyle.food

import java.time.Clock
import java.time.ZoneId
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@EnableScheduling
class FoodServiceApplication {

	// Days are counted in the person's calendar ("bought yesterday"), not in 24-hour blocks.
	@Bean
	fun clock(@Value("\${food.zone}") zone: String): Clock = Clock.system(ZoneId.of(zone))
}

fun main(args: Array<String>) {
	runApplication<FoodServiceApplication>(*args)
}
