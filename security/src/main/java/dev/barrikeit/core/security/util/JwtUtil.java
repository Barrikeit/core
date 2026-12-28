package dev.barrikeit.core.security.util;

import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.util.TimeUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import javax.crypto.SecretKey;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * JWT utility — generates and parses signed JWTs.
 *
 * <p>Uses HMAC-SHA256 (HS256) with a key derived from the configured secret via SHA-256 hashing
 * ({@link HashEncodeUtil#sha256Bytes(String)}).
 *
 * <p>Registered as a Spring {@code @Component} so it can be injected into filters, interceptors,
 * and services in child projects.
 *
 * <p>Token structure: Standard claims: jti, sub (username), iss (issuer), iat, exp Custom claims:
 * user (UUID), roles (List<String>), authorities (List<String>), refreshable (boolean)
 *
 * <p>With {@code security.enabled=false} and no JWT settings the bean still exists, so that the ones
 * that depend on it do too, but it cannot issue or read tokens.
 */
@Service
public class JwtUtil {

  private final SecretKey secretKey;
  private final JwtParser parser;
  private final JwtParser parserIgnoringExpiration;
  private final String issuer;
  private final long accessTokenExpirationSec;
  private final long refreshTokenExpirationSec;

  public JwtUtil(SecurityProperties properties) {
    SecurityProperties.JwtProperties jwt = properties.getJwt();
    if (jwt == null || !StringUtils.hasText(jwt.getSecret())) {
      this.secretKey = null;
      this.issuer = null;
      this.parser = null;
      this.parserIgnoringExpiration = null;
      this.accessTokenExpirationSec = 0;
      this.refreshTokenExpirationSec = 0;
      return;
    }
    this.secretKey = Keys.hmacShaKeyFor(HashEncodeUtil.sha256Bytes(jwt.getSecret()));
    this.issuer = jwt.getIssuer();
    this.parser = Jwts.parser().requireIssuer(issuer).verifyWith(secretKey).build();
    this.parserIgnoringExpiration =
        Jwts.parser()
            .requireIssuer(issuer)
            .verifyWith(secretKey)
            .clock(() -> Date.from(Instant.EPOCH))
            .build();
    this.accessTokenExpirationSec = jwt.getExpiration();
    this.refreshTokenExpirationSec = jwt.getExpirationRefresh();
  }

  // -------------------------------------------------------------------------
  // Token generation
  // -------------------------------------------------------------------------

  /**
   * Generates a short-lived ACCESS token for the given user.
   *
   * @param userDetails the authenticated user
   * @param jti unique token identifier (UUID string) — stored in session for revocation
   */
  public String generateAccessToken(BasicUserDetails userDetails, String jti) {
    return buildToken(userDetails, jti, accessTokenExpirationSec, false);
  }

  /**
   * Generates a long-lived REFRESH token for the given user.
   *
   * @param userDetails the authenticated user
   * @param jti unique token identifier (UUID string)
   */
  public String generateRefreshToken(BasicUserDetails userDetails, String jti) {
    return buildToken(userDetails, jti, refreshTokenExpirationSec, true);
  }

  private String buildToken(
      BasicUserDetails user, String jti, long expirationSeconds, boolean refreshable) {
    requireSettings();
    Instant now = TimeUtil.instantNow();
    return Jwts.builder()
        .id(jti)
        .subject(user.getUsername())
        .issuer(issuer)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plusSeconds(expirationSeconds)))
        .claim(JwtConstants.USER, user.getId().toString())
        .claim(JwtConstants.ROLES, user.getRolesNames())
        .claim(JwtConstants.AUTHORITIES, user.getAuthorityNames())
        .claim(JwtConstants.REFRESHABLE, refreshable)
        .signWith(secretKey)
        .compact();
  }

  // -------------------------------------------------------------------------
  // Token parsing
  // -------------------------------------------------------------------------

  /**
   * Parses and validates a JWT, returning its claims. Throws JJWT exceptions on invalid or expired
   * tokens — callers handle them.
   */
  public Claims parseToken(String token) {
    requireSettings();
    return parser.parseSignedClaims(token).getPayload();
  }

  /**
   * Like {@link #parseToken}, but accepts an expired token. The signature and the issuer are still
   * checked. For ending or renewing a session, never for granting access.
   */
  public Claims parseTokenIgnoringExpiration(String token) {
    requireSettings();
    return parserIgnoringExpiration.parseSignedClaims(token).getPayload();
  }

  private void requireSettings() {
    if (secretKey == null) {
      throw new IllegalStateException("security.jwt is not configured");
    }
  }

  // -------------------------------------------------------------------------
  // Claim extractors
  //
  // Those that take a token verify its signature every time. To read several claims, call
  // parseToken once and use the ones that take Claims.
  // -------------------------------------------------------------------------

  public static UUID userId(Claims claims) {
    return UUID.fromString(claims.get(JwtConstants.USER, String.class));
  }

  public static boolean isRefreshToken(Claims claims) {
    return Boolean.TRUE.equals(claims.get(JwtConstants.REFRESHABLE, Boolean.class));
  }

  /** The roles ({@code ADM}) and the fine-grained authorities ({@code ADM_SEC}), without repeats. */
  public static List<SimpleGrantedAuthority> authorities(Claims claims) {
    return Stream.concat(
            names(claims, JwtConstants.ROLES),
            names(claims, JwtConstants.AUTHORITIES).filter(StringUtils::hasText))
        .distinct()
        .map(SimpleGrantedAuthority::new)
        .toList();
  }

  @SuppressWarnings("unchecked")
  private static Stream<String> names(Claims claims, String claim) {
    List<String> names = claims.get(claim, List.class);
    return names == null ? Stream.empty() : names.stream();
  }

  public String extractJti(String token) {
    return parseToken(token).getId();
  }

  public String extractUsername(String token) {
    return parseToken(token).getSubject();
  }

  public UUID extractUserId(String token) {
    return userId(parseToken(token));
  }

  public Date extractIssuedDate(String token) {
    return parseToken(token).getIssuedAt();
  }

  public Date extractExpirationDate(String token) {
    return parseToken(token).getExpiration();
  }

  public boolean isRefreshableToken(String token) {
    return isRefreshToken(parseToken(token));
  }

  public List<String> extractRoles(String token) {
    List<String> roles = parseToken(token).get(JwtConstants.ROLES, List.class);
    return roles != null ? roles : Collections.emptyList();
  }

  /** The same as {@link #authorities}: roles included. */
  public List<SimpleGrantedAuthority> extractAuthorities(String token) {
    return authorities(parseToken(token));
  }
}
