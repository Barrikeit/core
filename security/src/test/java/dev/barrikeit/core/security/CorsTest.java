package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import dev.barrikeit.core.security.config.CorsSupport;
import dev.barrikeit.core.security.config.SecurityConfiguration;
import dev.barrikeit.core.security.config.SecurityExceptionHandler;
import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.config.WebSocketSecurityConfiguration;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

class CorsTest {

  private static final String ALLOWED = "Access-Control-Allow-Origin";
  private static final String OPEN = "/open/11111111-1111-1111-1111-111111111111";

  @Nested
  @SpringBootTest(
      classes = TestApp.class,
      webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = {
        "security.cors.enabled=true",
        "security.cors.allowed.origins=http://one.example, http://two.example",
        "security.cors.allowed.methods=GET, PUT",
        "security.cors.allowed.headers=x-one, x-two"
      })
  class On extends HttpTestBase {

    @Test
    void everyListedOriginIsAllowed() throws Exception {
      for (String origin : new String[] {"http://one.example", "http://two.example"}) {
        var answer = send("GET", OPEN, null, "Origin", origin);
        assertThat(answer.statusCode()).isEqualTo(200);
        assertThat(answer.headers().firstValue(ALLOWED)).hasValue(origin);
        var preflight =
            send(
                "OPTIONS",
                OPEN,
                null,
                "Origin",
                origin,
                "Access-Control-Request-Method",
                "PUT",
                "Access-Control-Request-Headers",
                "x-one, x-two");
        assertThat(preflight.statusCode()).isEqualTo(200);
        assertThat(preflight.headers().firstValue("Access-Control-Allow-Headers"))
            .hasValue("x-one, x-two");
      }
      assertThat(send("GET", OPEN, null, "Origin", "http://three.example").statusCode())
          .isEqualTo(403);
    }
  }

  @Nested
  @SpringBootTest(
      classes = TestApp.class,
      webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
      properties = {
        "security.cors.enabled=false",
        "security.cors.path.pattern=/only/**",
        "security.cors.allowed.origins=http://one.example"
      })
  class Off extends HttpTestBase {

    @Test
    void noOtherOriginIsAllowed() throws Exception {
      var answer = send("GET", OPEN, null, "Origin", "http://one.example");
      assertThat(answer.statusCode()).isEqualTo(403);
      assertThat(answer.headers().firstValue(ALLOWED)).isEmpty();
      assertThat(send("GET", OPEN, null).statusCode()).isEqualTo(200);
      assertThat(send("GET", OPEN, null, "Origin", "http://localhost:" + port).statusCode())
          .isEqualTo(200);
    }
  }

  @Test
  void bothBaseClassesFollowTheSettings() {
    var allowed = new SecurityProperties.CorsProperties.Allowed();
    allowed.setOrigins("http://one.example,http://two.example");
    var cors = new SecurityProperties.CorsProperties();
    cors.setAllowed(allowed);
    SecurityProperties properties = new SecurityProperties();
    properties.setCors(cors);

    for (Boolean enabled : new Boolean[] {true, false, null}) {
      cors.setEnabled(enabled);
      boolean on = Boolean.TRUE.equals(enabled);
      for (CorsConfigurationSource source :
          new CorsConfigurationSource[] {
            new Rest(properties).corsConfigurationSource(),
            new WebSocket(properties).corsConfigurationSource()
          }) {
        CorsConfiguration configuration =
            source.getCorsConfiguration(new MockHttpServletRequest("GET", "/x"));
        assertThat(configuration.checkOrigin("http://one.example") != null).isEqualTo(on);
        assertThat(configuration.checkOrigin("http://two.example") != null).isEqualTo(on);
        assertThat(configuration.checkOrigin("http://three.example")).isNull();
      }
    }
  }

  @Test
  void anApplicationCanAllowCredentialsAndOriginPatterns() {
    var allowed = new SecurityProperties.CorsProperties.Allowed();
    allowed.setOrigins("https://*.example.com , http://localhost:4200,");
    allowed.setMethods("GET, PUT");
    allowed.setHeaders("x-one,x-two");
    var path = new SecurityProperties.CorsProperties.Path();
    path.setPattern("/api/**");
    var cors = new SecurityProperties.CorsProperties();
    cors.setEnabled(true);
    cors.setAllowed(allowed);
    cors.setPath(path);

    CorsConfiguration configuration = configuration(CorsSupport.source(cors, true), "/api/x");

    assertThat(configuration.getAllowCredentials()).isTrue();
    assertThat(configuration.checkOrigin("https://one.example.com"))
        .isEqualTo("https://one.example.com");
    assertThat(configuration.checkOrigin("http://localhost:4200")).isNotNull();
    assertThat(configuration.checkOrigin("https://other.test")).isNull();
    assertThat(configuration.getAllowedMethods()).containsExactly("GET", "PUT");
    assertThat(configuration.getAllowedHeaders()).containsExactly("x-one", "x-two");
    assertThat(configuration(CorsSupport.source(cors, true), "/other")).isNull();
  }

  @Test
  void missingSettingsRefuseEveryOriginInsteadOfFailing() {
    var enabled = new SecurityProperties.CorsProperties();
    enabled.setEnabled(true);
    var withoutOrigins = new SecurityProperties.CorsProperties();
    withoutOrigins.setEnabled(true);
    withoutOrigins.setAllowed(new SecurityProperties.CorsProperties.Allowed());

    for (var cors :
        new SecurityProperties.CorsProperties[] {
          null, new SecurityProperties.CorsProperties(), enabled, withoutOrigins
        }) {
      assertThat(
              configuration(CorsSupport.source(cors, true), "/x").checkOrigin("http://one.example"))
          .isNull();
    }
  }

  private static CorsConfiguration configuration(CorsConfigurationSource source, String path) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
    return ((UrlBasedCorsConfigurationSource) source).getCorsConfiguration(request);
  }

  private static class Rest extends SecurityConfiguration {
    Rest(SecurityProperties properties) {
      super(properties, mock(SecurityExceptionHandler.class), null, null);
    }

    @Override
    protected String[] publicEndpoints() {
      return new String[0];
    }
  }

  private static class WebSocket extends WebSocketSecurityConfiguration {
    WebSocket(SecurityProperties properties) {
      super(properties, mock(SecurityExceptionHandler.class));
    }

    @Override
    protected String apiPath() {
      return "";
    }
  }
}
