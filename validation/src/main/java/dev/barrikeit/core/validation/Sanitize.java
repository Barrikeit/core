package dev.barrikeit.core.validation;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Trims a {@code String} read from JSON, with {@link String#strip()}, before it is validated.
 *
 * <p>It works in any class that Jackson reads, such as the DTO of a request body, and needs no
 * configuration. It has no effect on other types, nor on values that do not come from JSON, such as
 * request parameters.
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@JsonDeserialize(using = SanitizeDeserializer.class)
public @interface Sanitize {
}
