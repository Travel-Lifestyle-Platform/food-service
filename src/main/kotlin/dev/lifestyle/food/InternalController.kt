package dev.lifestyle.food

import dev.lifestyle.food.kitchen.Kitchen
import dev.lifestyle.food.shopping.api.Shopping
import java.security.MessageDigest
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

/** Only identity-service calls this ("Delete with data"); NetworkPolicy limits who can reach it, the key proves who it is. */
@RestController
class InternalController(
	@Value("\${food.internal-key}") private val key: String,
	private val shopping: Shopping,
	private val kitchen: Kitchen,
) {

	@DeleteMapping("/internal/identities/{id}")
	fun delete(@PathVariable id: UUID, @RequestHeader("X-Internal-Key", required = false) given: String?): ResponseEntity<Void> {
		if (key.isBlank() || given == null || !MessageDigest.isEqual(key.toByteArray(), given.toByteArray())) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build()
		}
		kitchen.deleteAll(id)
		shopping.deleteAll(id)
		return ResponseEntity.noContent().build()
	}
}
