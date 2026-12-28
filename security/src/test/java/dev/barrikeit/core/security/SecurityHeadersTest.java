package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.security.config.SecurityHeaders;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;

class SecurityHeadersTest {

  private static final String STRICT = "default-src 'self'";

  @Test
  void onlyThePagesOfSwaggerUiGetTheRelaxedPolicy() {
    new WebApplicationContextRunner()
        .withUserConfiguration(ExceptSwaggerUi.class)
        .run(
            context -> {
              Filter filter = context.getBean("springSecurityFilterChain", Filter.class);
              for (String path : new String[] {"/swagger-ui", "/swagger-ui/index.html"}) {
                assertHeaders(
                    get(filter, "/api/v1/public" + path),
                    "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:");
              }
              for (String path :
                  new String[] {
                    "/", "/swagger-ui/x", "/api/v1/public/swagger-uix", "/api/v1/public/api-docs"
                  }) {
                assertHeaders(get(filter, path), STRICT);
              }
            });
  }

  @Test
  void strictHasNoExceptions() {
    new WebApplicationContextRunner()
        .withUserConfiguration(Strict.class)
        .run(
            context -> {
              Filter filter = context.getBean("springSecurityFilterChain", Filter.class);
              assertHeaders(get(filter, "/api/v1/public/swagger-ui/index.html"), STRICT);
            });
  }

  private static MockHttpServletResponse get(Filter filter, String path) throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/app" + path);
    request.setContextPath("/app");
    request.setServletPath(path);
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    return response;
  }

  private static void assertHeaders(MockHttpServletResponse response, String policy) {
    assertThat(response.getHeaders("Content-Security-Policy")).containsExactly(policy);
    assertThat(response.getHeaders("Referrer-Policy"))
        .containsExactly("strict-origin-when-cross-origin");
    assertThat(response.getHeaders("Permissions-Policy"))
        .containsExactly("camera=(), microphone=(), geolocation=()");
    assertThat(response.getHeaders("Cross-Origin-Opener-Policy")).containsExactly("same-origin");
    assertThat(response.getHeaders("X-Frame-Options")).containsExactly("SAMEORIGIN");
    assertThat(response.getHeaders("X-Content-Type-Options")).containsExactly("nosniff");
  }

  @EnableWebSecurity
  static class ExceptSwaggerUi {
    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
      return http.headers(SecurityHeaders.strictExceptSwaggerUi("/api/v1/public/swagger-ui/**"))
          .build();
    }
  }

  @EnableWebSecurity
  static class Strict {
    @Bean
    SecurityFilterChain chain(HttpSecurity http) throws Exception {
      return http.headers(SecurityHeaders.strict()).build();
    }
  }
}
