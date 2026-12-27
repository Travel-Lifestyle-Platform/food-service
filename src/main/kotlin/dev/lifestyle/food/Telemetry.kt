package dev.lifestyle.food

import io.opentelemetry.api.OpenTelemetry
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender
import org.springframework.beans.factory.InitializingBean
import org.springframework.stereotype.Component

/** Spring Boot sets up OTLP log export but installs no Logback appender; this connects the one in logback-spring.xml. */
@Component
class Telemetry(private val openTelemetry: OpenTelemetry) : InitializingBean {
	override fun afterPropertiesSet() = OpenTelemetryAppender.install(openTelemetry)
}
