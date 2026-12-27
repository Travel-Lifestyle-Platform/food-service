package dev.lifestyle.food.kitchen

import dev.lifestyle.food.People
import dev.lifestyle.food.household.Households
import java.util.UUID
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/kitchen")
class KitchenController(private val kitchen: Kitchen, private val people: People, private val households: Households) {

	data class RecipeBody(val name: String, val ingredients: List<Recipes.Ingredient>)

	@GetMapping
	fun page(@AuthenticationPrincipal jwt: Jwt) = kitchen.page(household(jwt))

	@PostMapping("/recipes")
	fun create(@AuthenticationPrincipal jwt: Jwt, @RequestBody body: RecipeBody) =
		mapOf("id" to kitchen.create(household(jwt), body.name, body.ingredients))

	@PutMapping("/recipes/{id}")
	fun replace(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID, @RequestBody body: RecipeBody): ResponseEntity<Void> {
		kitchen.replace(household(jwt), id, body.name, body.ingredients)
		return ResponseEntity.noContent().build()
	}

	@DeleteMapping("/recipes/{id}")
	fun delete(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		kitchen.delete(household(jwt), id)
		return ResponseEntity.noContent().build()
	}

	@PostMapping("/recipes/{id}/shop")
	fun shop(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = mapOf("added" to kitchen.shop(household(jwt), people.identityId(jwt), id))

	@PostMapping("/recipes/{id}/cooked")
	fun cooked(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID): ResponseEntity<Void> {
		kitchen.cooked(household(jwt), id)
		return ResponseEntity.noContent().build()
	}

	private fun household(jwt: Jwt) = households.of(people.me(jwt))
}
