package dev.barrikeit.core.security.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Binds the {@code security.*} block from application.yml / application.properties.
 *
 * <p>Enable in child projects by adding:
 *
 * <pre>
 *   {@literal @}EnableConfigurationProperties(SecurityProperties.class)
 * </pre>
 *
 * or via {@code @Import} in a security configuration class.
 *
 * <p>Example YAML:
 *
 * <pre>
 * security:
 *   enabled: true
 *   max-concurrent-sessions: 3
 *   jwt:
 *     issuer: my-app
 *     secret: at-least-32-characters-long-secret
 *     expiration: 3600
 *     expiration-refresh: 86400
 *   cors:
 *     enabled: true
 *     path:
 *       pattern: /**
 *     allowed:
 *       origins: http://localhost:4200
 *       methods: GET,POST,PUT,DELETE,OPTIONS
 *       headers: "*"
 *   rate-limit:
 *     enabled: true
 *     capacity: 5
 *     refill-tokens: 5
 *     refill-period-minutes: 1
 *     trusted-proxies: 10.0.0.0/8
 *   app-validator-filter:
 *     app-header-name-validation-filter: true
 *     app-header-name: X-App-Name
 *     app-self-name: my-app
 *   websocket:
 *     topics: /topic/news, /topic/rooms/**
 *     session-check-interval: 30s
 * </pre>
 *
 * <p>Checked at startup. The JWT settings are only required while security is enabled, and the numbers
 * of the rate limit are only checked while it is.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "security", ignoreUnknownFields = false)
public class SecurityProperties {

  private static final int MIN_SECRET_LENGTH = 32;

  private Boolean enabled;

  /** At the limit, a new login ends the user's oldest session. No limit if missing. */
  @Min(1)
  private Integer maxConcurrentSessions;

  private CorsProperties cors;
  private JwtProperties jwt;
  private AppValidatorFilterProperties appValidatorFilter;
  private RateLimitProperties rateLimit;
  @NotNull @Valid private WebSocketProperties websocket = new WebSocketProperties();

  // The JWT checks live here, and not on the fields, because they depend on `enabled` and because
  // the startup error prints the value of a rejected field: it must never be the secret.

  @AssertTrue(message = "security.jwt.issuer is required")
  boolean isJwtIssuerValid() {
    return disabled() || (jwt != null && StringUtils.hasText(jwt.getIssuer()));
  }

  @AssertTrue(message = "security.jwt.secret is required and must have at least 32 characters")
  boolean isJwtSecretValid() {
    return disabled()
        || (jwt != null
            && StringUtils.hasText(jwt.getSecret())
            && jwt.getSecret().length() >= MIN_SECRET_LENGTH);
  }

  @AssertTrue(message = "security.jwt.expiration is required and must be at least 1 second")
  boolean isJwtExpirationValid() {
    return disabled() || (jwt != null && jwt.getExpiration() > 0);
  }

  @AssertTrue(message = "security.jwt.expiration-refresh is required and must be at least 1 second")
  boolean isJwtExpirationRefreshValid() {
    return disabled() || (jwt != null && jwt.getExpirationRefresh() > 0);
  }

  // Bucket4j refuses these numbers only when the first request arrives, and then every login fails

  @AssertTrue(message = "security.rate-limit.capacity must be at least 1")
  boolean isRateLimitCapacityValid() {
    return withoutRateLimit() || rateLimit.getCapacity() > 0;
  }

  @AssertTrue(message = "security.rate-limit.refill-tokens must be at least 1")
  boolean isRateLimitRefillTokensValid() {
    return withoutRateLimit() || rateLimit.getRefillTokens() > 0;
  }

  @AssertTrue(message = "security.rate-limit.refill-period-minutes must be at least 1")
  boolean isRateLimitRefillPeriodMinutesValid() {
    return withoutRateLimit() || rateLimit.getRefillPeriodMinutes() > 0;
  }

  private boolean withoutRateLimit() {
    return disabled() || rateLimit == null || !rateLimit.isEnabled();
  }

  private boolean disabled() {
    return Boolean.FALSE.equals(enabled);
  }

  @Getter
  @Setter
  public static class JwtProperties {
    private String issuer;

    /** At least 32 characters. */
    private String secret;

    /** Seconds, at least 1. */
    private long expiration;

    /** Seconds, at least 1. */
    private long expirationRefresh;
  }

  @Getter
  @Setter
  public static class CorsProperties {
    private Boolean enabled;
    private Allowed allowed;
    private Path path;

    @Getter
    @Setter
    public static class Allowed {
      private String origins;
      private String methods;
      private String headers;
    }

    @Getter
    @Setter
    public static class Path {
      private String pattern;
    }
  }

  @Getter
  @Setter
  public static class AppValidatorFilterProperties {
    private Boolean appHeaderNameValidationFilter;
    private String appHeaderName;
    private String appSelfName;
    private String appSecurityName;
  }

  @Getter
  @Setter
  public static class RateLimitProperties {
    private boolean enabled = true;

    // At least 1 each, unless `enabled` is false
    private int capacity = 5;
    private int refillTokens = 5;
    private int refillPeriodMinutes = 1;

    /**
     * Addresses or CIDR ranges of the reverse proxies in front of the application. Only their
     * {@code X-Forwarded-For} header is believed; without them every client behind a proxy shares
     * one allowance.
     */
    private List<String> trustedProxies = List.of();
  }

  @Getter
  @Setter
  public static class WebSocketProperties {
    /**
     * Destinations, besides {@code /user/queue/**}, that any authenticated client may subscribe to.
     * Ant patterns are allowed. None by default.
     */
    @NotNull private List<String> topics = List.of();

    /** How often open sockets are checked for revoked sessions. A plain number is in seconds. */
    @NotNull
    @DurationMin(millis = 100)
    @DurationUnit(ChronoUnit.SECONDS)
    private Duration sessionCheckInterval = Duration.ofSeconds(30);
  }
}
