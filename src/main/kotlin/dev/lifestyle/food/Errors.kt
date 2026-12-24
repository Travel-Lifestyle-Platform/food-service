package dev.lifestyle.food

import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

/** Thrown when an id does not exist for this person; another person's id looks exactly like a missing one. */
class NotFound : RuntimeException()

@RestControllerAdvice
class Errors {

	// Input checks use require(); the message is ours and safe to show.
	@ExceptionHandler(IllegalArgumentException::class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	fun badInput(e: IllegalArgumentException) = mapOf("error" to e.message)

	@ExceptionHandler(NotFound::class)
	@ResponseStatus(HttpStatus.NOT_FOUND)
	fun notFound() {
	}
}
