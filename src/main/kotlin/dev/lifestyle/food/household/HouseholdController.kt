package dev.lifestyle.food.household

import dev.lifestyle.food.People
import java.util.UUID
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/household")
class HouseholdController(private val households: Households, private val people: People) {

	data class Invite(val email: String)

	@GetMapping
	fun page(@AuthenticationPrincipal jwt: Jwt) = households.page(people.me(jwt))

	/** 202 whatever the address: "invitation sent" never tells whether that person exists. */
	@PostMapping("/invites")
	fun invite(@AuthenticationPrincipal jwt: Jwt, @RequestBody body: Invite): ResponseEntity<Void> {
		households.invite(people.me(jwt), body.email)
		return ResponseEntity.accepted().build()
	}

	@DeleteMapping("/invites/{id}")
	fun cancel(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		households.cancel(people.me(jwt), id)
		return ResponseEntity.noContent().build()
	}

	@PostMapping("/invites/{id}/accept")
	fun accept(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		households.accept(people.me(jwt), id)
		return ResponseEntity.noContent().build()
	}

	@PostMapping("/invites/{id}/decline")
	fun decline(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		households.decline(people.me(jwt), id)
		return ResponseEntity.noContent().build()
	}

	@PostMapping("/leave")
	fun leave(@AuthenticationPrincipal jwt: Jwt): ResponseEntity<Void> {
		households.leave(people.me(jwt))
		return ResponseEntity.noContent().build()
	}
}
