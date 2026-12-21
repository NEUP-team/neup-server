package com.neup.server.common.validation

import jakarta.validation.Constraint
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext
import jakarta.validation.Payload
import java.net.URI
import java.net.URISyntaxException
import kotlin.reflect.KClass

@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
@Constraint(validatedBy = [HttpUrlValidator::class])
annotation class HttpUrl(
    val message: String = "http 또는 https 주소여야 합니다.",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = []
)

class HttpUrlValidator : ConstraintValidator<HttpUrl, String> {

    override fun isValid(value: String?, context: ConstraintValidatorContext): Boolean {
        if (value == null) return true
        if (value.any { it.isWhitespace() }) return false
        val uri = parse(value) ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme !in ALLOWED_SCHEMES) return false
        // https://google.com@evil.example 처럼 앞부분만 보고 믿게 만드는 주소를 막습니다.
        if (uri.rawUserInfo != null) return false
        val host = uri.host ?: return false
        return host.isNotBlank()
    }

    private fun parse(value: String): URI? =
        try {
            URI(value)
        } catch (_: URISyntaxException) {
            null
        }

    companion object {
        private val ALLOWED_SCHEMES = setOf("http", "https")
    }
}
