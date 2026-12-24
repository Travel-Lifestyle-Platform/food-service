package dev.lifestyle.food

import com.jayway.jsonpath.JsonPath
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Date
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** Real RS256 tokens and a real database; identity-service is a stand-in that answers /me like the real one. */
@SpringBootTest(properties = ["identity.cache=PT0S", "food.internal-key=test-key"])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class)
class FoodApiTest {

	companion object {
		const val ISSUER = "http://auth.test/application/o/platform-web/"
		const val AUDIENCE = "platform-web"
		val KEYS = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
		// identity-service stand-in: subject → identityId; listed subjects get 403 like a blocked person.
		val BLOCKED: MutableSet<String> = ConcurrentHashMap.newKeySet()

		@JvmStatic
		@DynamicPropertySource
		fun fakes(registry: DynamicPropertyRegistry) {
			val jwks = JWKSet(RSAKey.Builder(KEYS.public as RSAPublicKey).keyID("test").build()).toString().toByteArray()
			val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
			server.createContext("/jwks") { it.sendResponseHeaders(200, jwks.size.toLong()); it.responseBody.write(jwks); it.close() }
			server.createContext("/me") { exchange ->
				val subject = SignedJWT.parse(exchange.requestHeaders.getFirst("Authorization").removePrefix("Bearer ")).jwtClaimsSet.subject
				if (subject in BLOCKED) {
					exchange.sendResponseHeaders(403, -1)
				} else {
					val body = """{"identityId":"${UUID.nameUUIDFromBytes(subject.toByteArray())}","status":"ACTIVE"}""".toByteArray()
					exchange.responseHeaders.add("Content-Type", "application/json")
					exchange.sendResponseHeaders(200, body.size.toLong())
					exchange.responseBody.write(body)
				}
				exchange.close()
			}
			server.start()
			val base = "http://127.0.0.1:${server.address.port}"
			registry.add("identity.url") { base }
			registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { "$base/jwks" }
			registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri") { ISSUER }
			registry.add("spring.security.oauth2.resourceserver.jwt.audiences") { AUDIENCE }
		}

		fun token(subject: String): String {
			val claims = JWTClaimsSet.Builder().issuer(ISSUER).audience(AUDIENCE).subject(subject).claim("scope", "openid profile")
				.issueTime(Date()).expirationTime(Date.from(Instant.now().plusSeconds(300))).build()
			return SignedJWT(JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(), claims)
				.apply { sign(RSASSASigner(KEYS.private as RSAPrivateKey)) }.serialize()
		}
	}

	@Autowired
	lateinit var mvc: MockMvc

	@Autowired
	lateinit var db: JdbcClient

	private inner class Person(val subject: String = UUID.randomUUID().toString()) {
		val identityId: UUID = UUID.nameUUIDFromBytes(subject.toByteArray())

		fun call(request: MockHttpServletRequestBuilder): ResultActions =
			mvc.perform(request.header("Authorization", "Bearer ${token(subject)}"))

		fun json(request: MockHttpServletRequestBuilder, body: String) = call(request.contentType(MediaType.APPLICATION_JSON).content(body))

		fun add(name: String, note: String? = null): String {
			val body = if (note == null) """{"name":"$name"}""" else """{"name":"$name","note":"$note"}"""
			return JsonPath.read(json(post("/shopping/items"), body).andExpect(status().isOk).andReturn().response.contentAsString, "$.id")
		}

		fun shopping(): String = call(get("/shopping")).andExpect(status().isOk).andReturn().response.contentAsString

		fun kitchen(): String = call(get("/kitchen")).andExpect(status().isOk).andReturn().response.contentAsString

		/** Purchases in the past, as if bought `daysAgo` days ago. */
		fun boughtDaysAgo(productId: String, vararg daysAgo: Int) = daysAgo.forEach {
			db.sql("INSERT INTO shopping.purchase (product_id, identity_id, bought_at) VALUES (?::uuid, ?, now() - make_interval(days => ?))")
				.params(productId, identityId, it).update()
		}
	}

	@Test
	fun `no token, no access, except health`() {
		mvc.perform(get("/shopping")).andExpect(status().isUnauthorized)
		mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk)
	}

	@Test
	fun `a blocked person is refused`() {
		val p = Person()
		BLOCKED += p.subject
		p.call(get("/shopping")).andExpect(status().isForbidden)
	}

	@Test
	fun `add, buy and add again keeps one product with its last note`() {
		val p = Person()
		val milk = p.add("Milk", "2 litres")
		assertEquals(listOf("Milk"), JsonPath.read<List<String>>(p.shopping(), "$.list[*].name"))

		p.call(post("/shopping/items/$milk/bought")).andExpect(status().isNoContent)
		val afterBuying = p.shopping()
		assertEquals(0, JsonPath.read<List<Any>>(afterBuying, "$.list").size)
		assertEquals(listOf("Milk"), JsonPath.read<List<String>>(afterBuying, "$.known[*].name"))

		assertEquals(milk, p.add(" milk "))
		p.call(get("/shopping")).andExpect(jsonPath("$.list[0].id").value(milk)).andExpect(jsonPath("$.list[0].note").value("2 litres"))
	}

	@Test
	fun `remove takes it off the list without a purchase`() {
		val p = Person()
		val bread = p.add("Bread")
		p.call(post("/shopping/items/$bread/remove")).andExpect(status().isNoContent)
		assertEquals(0, db.sql("SELECT count(*) FROM shopping.purchase WHERE product_id = ?::uuid").param(bread).query(Int::class.java).single())
	}

	@Test
	fun `nobody sees or changes another person's products or recipes`() {
		val alex = Person()
		val sam = Person()
		val milk = alex.add("Milk")
		val recipe = JsonPath.read<String>(alex.json(post("/kitchen/recipes"), """{"name":"Toast","ingredients":[{"name":"Bread"}]}""").andReturn().response.contentAsString, "$.id")

		assertEquals(0, JsonPath.read<List<Any>>(sam.shopping(), "$.list").size)
		assertEquals(0, JsonPath.read<List<Any>>(sam.kitchen(), "$.recipes").size)
		for (action in listOf("bought", "remove", "snooze")) {
			sam.call(post("/shopping/items/$milk/$action")).andExpect(status().isNotFound)
		}
		sam.call(delete("/kitchen/recipes/$recipe")).andExpect(status().isNotFound)
		sam.call(post("/kitchen/recipes/$recipe/cooked")).andExpect(status().isNotFound)
		alex.call(get("/shopping")).andExpect(jsonPath("$.list[0].name").value("Milk"))
	}

	@Test
	fun `a product bought every 7 days is suggested on the 7th day with the reason, and snooze hides it for a day`() {
		val p = Person()
		val eggs = p.add("Eggs")
		p.call(post("/shopping/items/$eggs/remove"))
		p.boughtDaysAgo(eggs, 21, 14, 7)
		p.call(get("/shopping"))
			.andExpect(jsonPath("$.suggested[0].name").value("Eggs"))
			.andExpect(jsonPath("$.suggested[0].reason").value("DUE"))
			.andExpect(jsonPath("$.suggested[0].rhythmDays").value(7))
			.andExpect(jsonPath("$.suggested[0].daysSince").value(7))

		p.call(post("/shopping/items/$eggs/snooze")).andExpect(status().isNoContent)
		p.call(get("/shopping")).andExpect(jsonPath("$.suggested").isEmpty).andExpect(jsonPath("$.known[0].name").value("Eggs"))
	}

	@Test
	fun `recipe shows what is missing, shops it, and cooking takes the fridge down`() {
		val p = Person()
		val eggs = p.add("Eggs")
		p.call(post("/shopping/items/$eggs/remove"))
		p.boughtDaysAgo(eggs, 10, 0) // rhythm 10 days, bought today → plenty
		val recipe = JsonPath.read<String>(
			p.json(post("/kitchen/recipes"), """{"name":"Omelette","ingredients":[{"name":"eggs","amount":"3"},{"name":"Cheese","amount":"50 g"}]}""")
				.andExpect(status().isOk).andReturn().response.contentAsString, "$.id",
		)
		p.call(get("/kitchen"))
			.andExpect(jsonPath("$.fridge[0].name").value("Eggs"))
			.andExpect(jsonPath("$.fridge[0].level").value("PLENTY"))
			.andExpect(jsonPath("$.recipes[0].ingredients[0].have").value(true))
			.andExpect(jsonPath("$.recipes[0].ingredients[1].have").value(false))

		p.call(post("/kitchen/recipes/$recipe/shop")).andExpect(jsonPath("$.added").value(1))
		p.call(get("/shopping")).andExpect(jsonPath("$.list[0].name").value("Cheese"))
		p.call(post("/kitchen/recipes/$recipe/shop")).andExpect(jsonPath("$.added").value(0))

		// Bought for the recipe: at home for 2 days although its rhythm is unknown.
		val cheese = JsonPath.read<String>(p.shopping(), "$.list[0].id")
		p.call(post("/shopping/items/$cheese/bought"))
		p.call(get("/kitchen")).andExpect(jsonPath("$.recipes[0].ingredients[1].have").value(true))

		p.call(post("/kitchen/recipes/$recipe/cooked")).andExpect(status().isNoContent)
		p.call(get("/kitchen"))
			.andExpect(jsonPath("$.fridge[?(@.name == 'Eggs')].level").value("LITTLE"))
			.andExpect(jsonPath("$.fridge[?(@.name == 'Cheese')].level").value("LITTLE"))
	}

	@Test
	fun `bad input is refused with a reason`() {
		val p = Person()
		p.json(post("/shopping/items"), """{"name":"   "}""").andExpect(status().isBadRequest)
		p.json(post("/shopping/items"), """{"name":"${"x".repeat(101)}"}""").andExpect(status().isBadRequest)
		p.json(post("/kitchen/recipes"), """{"name":"Empty","ingredients":[]}""").andExpect(status().isBadRequest)
			.andExpect(jsonPath("$.error").value("A recipe has 1 to 50 ingredients."))
	}

	@Test
	fun `delete with data needs the internal key and removes everything of that person only`() {
		val gone = Person()
		val stays = Person()
		gone.add("Milk")
		stays.add("Milk")
		gone.json(post("/kitchen/recipes"), """{"name":"Toast","ingredients":[{"name":"Bread"}]}""")

		mvc.perform(delete("/internal/identities/${gone.identityId}")).andExpect(status().isForbidden)
		mvc.perform(delete("/internal/identities/${gone.identityId}").header("X-Internal-Key", "wrong")).andExpect(status().isForbidden)
		mvc.perform(delete("/internal/identities/${gone.identityId}").header("X-Internal-Key", "test-key")).andExpect(status().isNoContent)

		assertEquals(0, JsonPath.read<List<Any>>(gone.shopping(), "$.list").size)
		assertEquals(0, JsonPath.read<List<Any>>(gone.kitchen(), "$.recipes").size)
		assertEquals(1, JsonPath.read<List<Any>>(stays.shopping(), "$.list").size)
	}
}
