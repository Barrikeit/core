package dev.barrikeit.core.security.config;

import dev.barrikeit.core.security.filter.JwtFilter;
import dev.barrikeit.core.security.filter.RateLimitingFilter;
import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtUtil;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

/**
 * Abstract base security configuration for stateless JWT REST APIs.
 *
 * <p>Child projects extend this class and implement {@link #publicEndpoints()} to declare which
 * paths are accessible without authentication. All other paths require a valid JWT.
 *
 * <p>Example:
 *
 * <pre>
 * {@literal @}Configuration
 * {@literal @}EnableWebSecurity
 * public class AppSecurityConfiguration extends SecurityConfiguration {
 *
 *     public AppSecurityConfiguration(SecurityProperties props,
 *                                     SecurityExceptionHandler handler,
 *                                     JwtUtil jwtUtil,
 *                                     UserSessionService sessionService) {
 *         super(props, handler, jwtUtil, sessionService);
 *     }
 *
 *     {@literal @}Override
 *     protected String[] publicEndpoints() {
 *         return new String[]{"/api/v1/auth/**", "/actuator/health", "/actuator/info"};
 *     }
 * }
 * </pre>
 */
@ConditionalOnProperty(name = "security.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public abstract class SecurityConfiguration {

  protected final SecurityProperties securityProperties;
  protected final SecurityExceptionHandler exceptionHandler;
  protected final JwtUtil jwtUtil;
  protected final UserSessionService userSessionService;

  /**
   * Declares the URL patterns that are accessible without authentication. Override to add
   * application-specific public paths (Swagger, health checks, auth endpoints, etc.).
   */
  protected abstract String[] publicEndpoints();

  /**
   * Declares the URL patterns that require {@link #adminAuthority()}. Defaults to empty — override to
   * restrict specific paths (e.g. {@code /actuator/**}).
   */
  protected String[] adminEndpoints() {
    return new String[0];
  }

  /** The role or authority that {@link #adminEndpoints()} require. */
  protected String adminAuthority() {
    return "ADM";
  }

  /**
   * Declares the URI suffixes that are subject to rate limiting. Defaults to the three auth
   * endpoints — override to customize.
   */
  protected List<String> rateLimitedEndpoints() {
    return List.of("/auth/login", "/auth/register", "/auth/refresh");
  }

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http.csrf(AbstractHttpConfigurer::disable)
        .headers(h -> h.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .cors(c -> c.configurationSource(corsConfigurationSource()))
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(exceptionHandler)
                    .accessDeniedHandler(exceptionHandler))
        .authorizeHttpRequests(
            auth -> {
              auth.requestMatchers(publicEndpoints()).permitAll();
              if (adminEndpoints().length > 0) {
                auth.requestMatchers(adminEndpoints()).hasAuthority(adminAuthority());
              }
              auth.anyRequest().authenticated();
            })
        .addFilterBefore(jwtFilter(), UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(rateLimitingFilter(), JwtFilter.class);

    return http.build();
  }

  @Bean
  public JwtFilter jwtFilter() {
    return new JwtFilter(jwtUtil, userSessionService);
  }

  @Bean
  public RateLimitingFilter rateLimitingFilter() {
    SecurityProperties.RateLimitProperties rl = securityProperties.getRateLimit();
    if (rl == null) {
      rl = new SecurityProperties.RateLimitProperties();
    }
    return new RateLimitingFilter(
        rl.isEnabled(),
        rl.getCapacity(),
        rl.getRefillTokens(),
        rl.getRefillPeriodMinutes(),
        rateLimitedEndpoints(),
        rl.getTrustedProxies());
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }

  @Bean
  public AuthenticationManager authenticationManager(AuthenticationConfiguration config)
      throws Exception {
    return config.getAuthenticationManager();
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource() {
    return CorsSupport.source(securityProperties.getCors(), false);
  }
}
