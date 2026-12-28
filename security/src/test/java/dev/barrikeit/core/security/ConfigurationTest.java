package dev.barrikeit.core.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import dev.barrikeit.core.security.config.SecurityAutoConfiguration;
import dev.barrikeit.core.security.config.SecurityExceptionHandler;
import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.config.WebSocketSecurityConfiguration;
import dev.barrikeit.core.security.filter.RateLimitingFilter;
import dev.barrikeit.core.security.rest.AuthController;
import dev.barrikeit.core.security.service.AuthService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class ConfigurationTest {

  @Test
  void anApplicationsOwnControllerReplacesTheDefault() {
    new WebApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(SecurityAutoConfiguration.class))
        .withUserConfiguration(OwnController.class)
        .withPropertyValues(
            "security.jwt.issuer=test",
            "security.jwt.secret=a-secret-with-at-least-32-characters",
            "security.jwt.expiration=60",
            "security.jwt.expiration-refresh=60")
        .run(
            context -> {
              assertThat(context).hasSingleBean(AuthController.class);
              assertThat(context.getBean(AuthController.class)).isExactlyInstanceOf(Own.class);
              assertThat(context).doesNotHaveBean("authControllerMapping");
            });
  }

  /** If a scan found it, it would clash with the application's own. */
  @Test
  void componentScansDoNotFindTheDefaultController() {
    var scanner = new ClassPathScanningCandidateComponentProvider(true);
    assertThat(scanner.findCandidateComponents(SecurityAutoConfiguration.class.getPackageName()))
        .noneMatch(found -> found.getBeanClassName().contains("AuthController"));
  }

  @Test
  void webSocketApplicationsDoNotAcceptPasswordsOverHttp() {
    new WebApplicationContextRunner()
        .withUserConfiguration(WebSocketApp.class)
        .run(
            context ->
                assertThat(context.getBean(SecurityFilterChain.class).getFilters())
                    .isNotEmpty()
                    .noneMatch(BasicAuthenticationFilter.class::isInstance));
  }

  @Test
  void addressesThatStoppedCallingAreForgotten() throws Exception {
    var limiter = new RateLimitingFilter(true, 1, 60_000, 1, List.of("/auth/login"));
    for (int i = 0; i < 50; i++) login(limiter, "1.1.1." + i);
    Thread.sleep(50); // refills one token per millisecond
    ReflectionTestUtils.setField(
        limiter, "nextCleanup", new java.util.concurrent.atomic.AtomicLong(System.nanoTime()));
    login(limiter, "2.2.2.2");
    assertThat((Map<?, ?>) ReflectionTestUtils.getField(limiter, "buckets")).hasSize(1);
  }

  @Test
  void theRateLimitIsOnUnlessItIsTurnedOff() throws Exception {
    SecurityProperties properties = new SecurityProperties();
    var limiter = new TestApp.Security(properties, null, null, null).rateLimitingFilter();
    for (int i = 0; i < 5; i++) assertThat(login(limiter, "1.1.1.1")).isEqualTo(200);
    assertThat(login(limiter, "1.1.1.1")).isEqualTo(429);

    var off = new SecurityProperties.RateLimitProperties();
    off.setEnabled(false);
    properties.setRateLimit(off);
    limiter = new TestApp.Security(properties, null, null, null).rateLimitingFilter();
    for (int i = 0; i < 6; i++) assertThat(login(limiter, "1.1.1.1")).isEqualTo(200);
  }

  private static int login(RateLimitingFilter limiter, String address) throws Exception {
    var request = new MockHttpServletRequest("POST", "/auth/login");
    request.setRemoteAddr(address);
    var response = new MockHttpServletResponse();
    limiter.doFilter(request, response, new MockFilterChain());
    return response.getStatus();
  }

  static class Own extends AuthController {
    Own(AuthService service) {
      super(service);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class OwnController {
    @Bean
    AuthService authService() {
      return mock(AuthService.class);
    }

    @Bean
    AuthController authController(AuthService service) {
      return new Own(service);
    }
  }

  @Configuration
  @EnableWebMvc
  @EnableWebSecurity
  static class WebSocketApp extends WebSocketSecurityConfiguration {
    WebSocketApp() {
      super(new SecurityProperties(), mock(SecurityExceptionHandler.class));
    }

    @Override
    protected String apiPath() {
      return "/api/v1";
    }
  }
}
