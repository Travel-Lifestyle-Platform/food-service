package dev.lifestyle.food.shopping

import dev.lifestyle.food.People
import java.util.UUID
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/shopping")
class ShoppingController(private val shopping: ShoppingService, private val people: People) {

	data class NewItem(val name: String, val note: String? = null)

	data class PriceChange(val category: Int? = null, val amount: java.math.BigDecimal? = null)

	@GetMapping
	fun page(@AuthenticationPrincipal jwt: Jwt) = shopping.page(people.identityId(jwt))

	/** Also how a known product goes back on the list: same name, same product. */
	@PostMapping("/items")
	fun add(@AuthenticationPrincipal jwt: Jwt, @RequestBody item: NewItem) = mapOf("id" to shopping.add(people.identityId(jwt), item.name, item.note))

	@PostMapping("/items/{id}/bought")
	fun bought(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		shopping.bought(people.identityId(jwt), id)
		return ResponseEntity.noContent().build()
	}

	@PostMapping("/items/{id}/remove")
	fun remove(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		shopping.remove(people.identityId(jwt), id)
		return ResponseEntity.noContent().build()
	}

	@GetMapping("/items/{id}/price")
	fun price(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = shopping.priceChoice(people.identityId(jwt), id)

	@PutMapping("/items/{id}/price")
	fun setPrice(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody change: PriceChange): ResponseEntity<Void> {
		shopping.setPrice(people.identityId(jwt), id, change.category, change.amount)
		return ResponseEntity.noContent().build()
	}

	@PostMapping("/items/{id}/snooze")
	fun snooze(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		shopping.snooze(people.identityId(jwt), id)
		return ResponseEntity.noContent().build()
	}
}
