package dev.barrikeit.core.security.config;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.security.web.header.writers.ContentSecurityPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * The security headers of an application's answers, besides Spring Security's own:
 *
 * <pre>
 * http.headers(SecurityHeaders.strictExceptSwaggerUi(apiPath + "/public/swagger-ui/**"))
 * </pre>
 */
public final class SecurityHeaders {

  private static final String STRICT = "default-src 'self'";
  private static final String SWAGGER_UI =
      "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:";

  private SecurityHeaders() {
    throw new IllegalStateException("SecurityHeaders class");
  }

  /** Pages can only load what comes from this same application. */
  public static Customizer<HeadersConfigurer<HttpSecurity>> strict() {
    return with(new ContentSecurityPolicyHeaderWriter(STRICT));
  }

  /**
   * The same as {@link #strict}, but Swagger UI can use the inline styles and images that it needs.
   *
   * @param swaggerUi the path of its pages, without the context path, such as {@code
   *     /api/v1/public/swagger-ui/**}
   */
  public static Customizer<HeadersConfigurer<HttpSecurity>> strictExceptSwaggerUi(
      String swaggerUi) {
    RequestMatcher docs = PathPatternRequestMatcher.withDefaults().matcher(swaggerUi);
    HeaderWriter strict = new ContentSecurityPolicyHeaderWriter(STRICT);
    HeaderWriter relaxed = new ContentSecurityPolicyHeaderWriter(SWAGGER_UI);
    return with(
        (request, response) ->
            (docs.matches(request) ? relaxed : strict).writeHeaders(request, response));
  }

  private static Customizer<HeadersConfigurer<HttpSecurity>> with(HeaderWriter contentSecurityPolicy) {
    return headers ->
        headers
            .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
            .addHeaderWriter(contentSecurityPolicy)
            .addHeaderWriter(
                new StaticHeadersWriter("Referrer-Policy", "strict-origin-when-cross-origin"))
            .addHeaderWriter(
                new StaticHeadersWriter(
                    "Permissions-Policy", "camera=(), microphone=(), geolocation=()"))
            .addHeaderWriter(new StaticHeadersWriter("Cross-Origin-Opener-Policy", "same-origin"));
  }
}
