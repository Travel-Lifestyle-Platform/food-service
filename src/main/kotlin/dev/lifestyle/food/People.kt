package dev.lifestyle.food

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import org.springframework.web.server.ResponseStatusException

/**
 * Who is calling, as a Platform Identity: asked from identity-service `/me` with the caller's own token and remembered
 * briefly. identity-service answers 403 for blocked or deleted people, so they are refused here too within [ttl].
 */
@Component
class People(
	@Value("\${identity.url}") url: String,
	@Value("\${identity.cache}") private val ttl: Duration,
	private val clock: Clock,
) {
	private val http = RestClient.create(url)
	private val known = ConcurrentHashMap<String, Pair<UUID, Instant>>()

	fun identityId(jwt: Jwt): UUID {
		val subject = jwt.subject ?: throw ResponseStatusException(HttpStatus.FORBIDDEN)
		val now = clock.instant()
		known[subject]?.let { (id, until) -> if (now.isBefore(until)) return id }
		val me = try {
			http.get().uri("/me").header("Authorization", "Bearer ${jwt.tokenValue}").retrieve().body(Me::class.java)
		} catch (e: HttpClientErrorException) {
			known.remove(subject)
			throw ResponseStatusException(HttpStatus.FORBIDDEN)
		} ?: throw ResponseStatusException(HttpStatus.FORBIDDEN)
		// shortcut: the cache is only bounded by clearing it; fine for a household, use Caffeine if people ever number thousands.
		if (known.size > 10_000) known.clear()
		known[subject] = me.identityId to now.plus(ttl)
		return me.identityId
	}

	private data class Me(val identityId: UUID)
}
