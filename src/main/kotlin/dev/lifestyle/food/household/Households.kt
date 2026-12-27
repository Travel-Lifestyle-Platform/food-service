package dev.lifestyle.food.household

import dev.lifestyle.food.NotFound
import dev.lifestyle.food.People
import dev.lifestyle.food.kitchen.Kitchen
import dev.lifestyle.food.shopping.api.Shopping
import java.time.Clock
import java.time.Duration
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * Who shares a kitchen (ADR-025). Everyone is in exactly one household; the first one has the person's own id.
 * Joining merges the person's list, fridge and recipes into the household they join, when nobody else is left behind.
 */
@Service
class Households(private val db: JdbcClient, private val shopping: Shopping, private val kitchen: Kitchen, private val clock: Clock) {

	data class Member(val identityId: UUID, val name: String?, val you: Boolean)

	data class Sent(val id: UUID, val email: String)

	data class Received(val id: UUID, val from: List<String>)

	data class Page(val members: List<Member>, val invited: List<Sent>, val invitations: List<Received>)

	/** The caller's household, created on first sight; the remembered name is refreshed for "added by". */
	@Transactional
	fun of(me: People.Me): UUID {
		val name = me.displayName?.take(100)
		db.sql("UPDATE household.member SET display_name = COALESCE(?, display_name) WHERE identity_id = ? RETURNING household_id")
			.params(listOf(name, me.identityId)).query(UUID::class.java).optional().orElse(null)?.let { return it }
		db.sql("INSERT INTO household.household (household_id) VALUES (?) ON CONFLICT DO NOTHING").param(me.identityId).update()
		db.sql("INSERT INTO household.member (identity_id, household_id, display_name) VALUES (?, ?, ?) ON CONFLICT DO NOTHING")
			.params(listOf(me.identityId, me.identityId, name)).update()
		return db.sql("SELECT household_id FROM household.member WHERE identity_id = ?").param(me.identityId).query(UUID::class.java).single()
	}

	/** For events: the household a person is in now, if they ever used Shopping or Food. */
	fun householdOf(identityId: UUID): UUID? =
		db.sql("SELECT household_id FROM household.member WHERE identity_id = ?").param(identityId).query(UUID::class.java).optional().orElse(null)

	/** Names of the members, for "added by" / "bought by"; empty for a household of one (nothing to tell apart). */
	fun names(householdId: UUID): Map<UUID, String> {
		val rows = db.sql("SELECT identity_id, display_name FROM household.member WHERE household_id = ?").param(householdId)
			.query { rs, _ -> rs.getObject(1, UUID::class.java) to (rs.getString(2) ?: "someone") }.list()
		return if (rows.size < 2) emptyMap() else rows.toMap()
	}

	fun members(householdId: UUID): List<UUID> =
		db.sql("SELECT identity_id FROM household.member WHERE household_id = ?").param(householdId).query(UUID::class.java).list().filterNotNull()

	fun page(me: People.Me): Page {
		val household = of(me)
		val members = db.sql("SELECT identity_id, display_name FROM household.member WHERE household_id = ? ORDER BY joined_at").param(household)
			.query { rs, _ -> rs.getObject(1, UUID::class.java).let { Member(it, rs.getString(2), it == me.identityId) } }.list()
		val invited = db.sql("SELECT invite_id, email FROM household.invite WHERE household_id = ? AND expires_at > now() ORDER BY email").param(household)
			.query { rs, _ -> Sent(rs.getObject(1, UUID::class.java), rs.getString(2)) }.list()
		val invitations = me.email?.let { email ->
			db.sql(
				"""
				SELECT i.invite_id, array_remove(array_agg(m.display_name ORDER BY m.joined_at), NULL) AS names
				FROM household.invite i JOIN household.member m USING (household_id)
				WHERE i.email = ? AND i.expires_at > now() AND i.household_id <> ? GROUP BY i.invite_id
				""",
			).params(email, household)
				.query { rs, _ -> Received(rs.getObject(1, UUID::class.java), (rs.getArray(2).array as Array<*>).map { it.toString() }) }.list()
		}.orEmpty()
		return Page(members, invited, invitations)
	}

	/** Always the same answer, whether or not anyone has that address (nothing is revealed about other people). */
	fun invite(me: People.Me, email: String) {
		val address = email.trim().lowercase()
		require(address.length in 3..254 && EMAIL.matches(address)) { "That does not look like an email address." }
		if (address == me.email) return
		db.sql(
			"""
			INSERT INTO household.invite (household_id, email, invited_by, expires_at) VALUES (?, ?, ?, ?)
			ON CONFLICT (household_id, email) DO UPDATE SET invited_by = EXCLUDED.invited_by, expires_at = EXCLUDED.expires_at
			""",
		).params(of(me), address, me.identityId, java.sql.Timestamp.from(clock.instant().plus(INVITE_TTL))).update()
	}

	/** Any member may take back an invitation of their household. */
	fun cancel(me: People.Me, inviteId: UUID) {
		if (db.sql("DELETE FROM household.invite WHERE invite_id = ? AND household_id = ?").params(inviteId, of(me)).update() == 0) throw NotFound()
	}

	fun decline(me: People.Me, inviteId: UUID) {
		val email = me.email ?: throw NotFound()
		if (db.sql("DELETE FROM household.invite WHERE invite_id = ? AND email = ?").params(inviteId, email).update() == 0) throw NotFound()
	}

	/**
	 * Joins the inviting household. Alone, the person's list, fridge and recipes come along and the old household is
	 * gone; otherwise they stay with the people the person leaves behind.
	 */
	@Transactional
	fun accept(me: People.Me, inviteId: UUID) {
		val email = me.email ?: throw NotFound()
		val into = db.sql("DELETE FROM household.invite WHERE invite_id = ? AND email = ? AND expires_at > now() RETURNING household_id")
			.params(inviteId, email).query(UUID::class.java).optional().orElseThrow { NotFound() }
		val from = of(me)
		if (from == into) return
		db.sql("UPDATE household.member SET household_id = ?, joined_at = now() WHERE identity_id = ?").params(into, me.identityId).update()
		if (members(from).isEmpty()) {
			shopping.merge(from, into)
			kitchen.merge(from, into)
			db.sql("DELETE FROM household.household WHERE household_id = ?").param(from).update()
		}
	}

	/** Leaving: what the person added stays; they start again in a new household of their own. */
	@Transactional
	fun leave(me: People.Me) {
		val from = of(me)
		require(members(from).size > 1) { "You are the only one in this household." }
		val fresh = db.sql("INSERT INTO household.household (household_id) VALUES (uuidv7()) RETURNING household_id").query(UUID::class.java).single()
		db.sql("UPDATE household.member SET household_id = ?, joined_at = now() WHERE identity_id = ?").params(fresh, me.identityId).update()
	}

	/** "Delete with data": the person leaves; the last one out takes the household's data with them. */
	@Transactional
	fun deleted(identityId: UUID) {
		val household = db.sql("DELETE FROM household.member WHERE identity_id = ? RETURNING household_id").param(identityId)
			.query(UUID::class.java).optional().orElse(null)
		db.sql("DELETE FROM household.invite WHERE invited_by = ?").param(identityId).update()
		shopping.forget(identityId)
		if (household != null && members(household).isEmpty()) {
			kitchen.deleteAll(household)
			shopping.deleteAll(household)
			db.sql("DELETE FROM household.household WHERE household_id = ?").param(household).update()
		}
	}

	companion object {
		val INVITE_TTL: Duration = Duration.ofDays(14)
		private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
	}
}
