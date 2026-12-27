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
 * The email (from the token, never stored here) is only for matching household invitations.
 */
@Component
class People(
	@Value("\${identity.url}") url: String,
	@Value("\${identity.cache}") private val ttl: Duration,
	private val clock: Clock,
	builder: RestClient.Builder,
) {
	// The auto-configured builder: the call to identity-service is part of the caller's trace (ADR-026).
	private val http = builder.baseUrl(url).build()
	private val known = ConcurrentHashMap<String, Pair<Me, Instant>>()

	fun identityId(jwt: Jwt): UUID = me(jwt).identityId

	fun me(jwt: Jwt): Me {
		val subject = jwt.subject ?: throw ResponseStatusException(HttpStatus.FORBIDDEN)
		val now = clock.instant()
		known[subject]?.let { (me, until) -> if (now.isBefore(until)) return me }
		val me = try {
			http.get().uri("/me").header("Authorization", "Bearer ${jwt.tokenValue}").retrieve().body(Me::class.java)
		} catch (e: HttpClientErrorException) {
			known.remove(subject)
			throw ResponseStatusException(HttpStatus.FORBIDDEN)
		} ?: throw ResponseStatusException(HttpStatus.FORBIDDEN)
		// shortcut: the cache is only bounded by clearing it; fine for a household, use Caffeine if people ever number thousands.
		if (known.size > 10_000) known.clear()
		known[subject] = me to now.plus(ttl)
		return me
	}

	data class Me(val identityId: UUID, val displayName: String? = null, val email: String? = null)
}
