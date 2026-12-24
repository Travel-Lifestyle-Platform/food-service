package dev.lifestyle.food

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.config.Customizer
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtClaimValidator
import org.springframework.security.web.SecurityFilterChain

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	// The service checks the JWT itself even behind the gateway; /internal is guarded by its own key (InternalController).
	@Bean
	fun security(http: HttpSecurity): SecurityFilterChain = http
		.authorizeHttpRequests {
			it.requestMatchers("/actuator/health/**", "/internal/**").permitAll().anyRequest().authenticated()
		}
		.oauth2ResourceServer { it.jwt(Customizer.withDefaults()) }
		.sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
		.csrf { it.ignoringRequestMatchers("/internal/**") }
		.build()

	// Authentik signs ID tokens with the same key, issuer and audience; only access tokens carry `scope`.
	@Bean
	fun accessTokensOnly(): OAuth2TokenValidator<Jwt> = JwtClaimValidator<Any>("scope") { it != null }
}
