package dev.barrikeit.core.security.service;

import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.exception.UnauthorizedException;
import dev.barrikeit.core.security.config.SecurityProperties;
import dev.barrikeit.core.security.data.entity.BasicUserDetails;
import dev.barrikeit.core.security.rest.dto.JwtDto;
import dev.barrikeit.core.security.rest.dto.LoginDto;
import dev.barrikeit.core.security.util.JwtUtil;
import dev.barrikeit.core.security.util.TokenType;
import dev.barrikeit.core.util.TimeUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Core authentication service — login, logout, refresh, and optional registration.
 *
 * <p>This service is generic and reusable across applications. It delegates user loading to {@link
 * BasicUserDetailsService} and token operations to {@link JwtUtil}. Session persistence is handled
 * by {@link UserSessionService}.
 *
 * <p>Not a component-scanned {@code @Service}: it is registered as a bean by {@code
 * SecurityAutoConfiguration} via {@code @ConditionalOnBean(BasicUserDetailsService)} and {@code
 * @ConditionalOnMissingBean(name="authService")}, so applications can supply their own {@code
 * authService} bean (subclass or replacement) and core's backs off automatically.
 *
 * <p>Registration is intentionally left as a no-op here — child projects that need registration
 * should override {@link #register(dev.barrikeit.core.security.rest.dto.RegisterDto)} in a subclass or
 * provide a separate registration flow.
 */
@Slf4j
@RequiredArgsConstructor
public class AuthService {

  private final SecurityProperties securityProperties;
  private final BasicUserDetailsService userDetailsService;
  private final UserSessionService userSessionService;
  private final JwtUtil jwtUtil;

  // -------------------------------------------------------------------------
  // Login
  // -------------------------------------------------------------------------

  public JwtDto login(LoginDto dto) {
    BasicUserDetails user = userDetailsService.authenticate(dto.getUsername(), dto.getPassword());
    return issueTokenPair(user);
  }

  // -------------------------------------------------------------------------
  // Refresh
  // -------------------------------------------------------------------------

  /**
   * Exchanges a REFRESH token for a new pair. Its ACCESS token must be the one it was issued with,
   * but may have expired: that is when clients refresh. A REFRESH token works only once.
   */
  public JwtDto refresh(String accessToken, String refreshToken) {
    Claims refresh;
    Claims access;
    try {
      refresh = jwtUtil.parseToken(refreshToken);
      access = jwtUtil.parseTokenIgnoringExpiration(accessToken);
    } catch (ExpiredJwtException e) {
      throw new UnauthorizedException("exception.auth.token-expired");
    } catch (JwtException | IllegalArgumentException e) {
      throw new UnauthorizedException("exception.auth.token-invalid");
    }
    if (!JwtUtil.isRefreshToken(refresh) || JwtUtil.isRefreshToken(access)) {
      throw new UnauthorizedException("exception.auth.token-invalid");
    }

    UUID userId = JwtUtil.userId(refresh);
    boolean paired =
        userId.equals(JwtUtil.userId(access))
            && userSessionService.findUserSessions(userId).stream()
                .filter(session -> refresh.getId().equals(session.getJti()))
                .anyMatch(session -> access.getId().equals(session.getJtiPair()));
    if (!paired) {
      throw new UnauthorizedException("exception.auth.token-invalid");
    }

    BasicUserDetails user = userDetailsService.loadUserByCode(userId);
    if (!user.isEnabled()) {
      throw new UnauthorizedException("exception.auth.account-disabled");
    }
    if (!user.isAccountNonLocked()) {
      throw new UnauthorizedException("exception.auth.account-locked");
    }
    if (!userSessionService.revokeTokenPair(userId, refresh.getId())) {
      throw new UnauthorizedException("exception.auth.token-invalid"); // used at the same time
    }
    return issueTokenPair(user);
  }

  // -------------------------------------------------------------------------
  // Logout
  // -------------------------------------------------------------------------

  /** Ends the session of a token, expired or not. Does nothing if it has already ended. */
  public void logout(String accessToken) {
    Claims claims;
    try {
      claims = jwtUtil.parseTokenIgnoringExpiration(accessToken);
    } catch (JwtException | IllegalArgumentException e) {
      throw new UnauthorizedException("exception.auth.token-invalid");
    }
    userSessionService.revokeTokenPair(JwtUtil.userId(claims), claims.getId());
  }

  // -------------------------------------------------------------------------
  // Registration — override in child service
  // -------------------------------------------------------------------------

  public String register(dev.barrikeit.core.security.rest.dto.RegisterDto dto) {
    throw new UnsupportedOperationException(
        "Registration is not implemented. Override AuthService.register() in your application.");
  }

  // -------------------------------------------------------------------------
  // Token pair issuance
  // -------------------------------------------------------------------------

  private JwtDto issueTokenPair(BasicUserDetails user) {
    UUID userId = user.getId();

    // A session lives as long as its REFRESH token: the ACCESS one expires long before
    userSessionService.deleteExpiredSessions(userId);
    int activeSessions = userSessionService.activeSessions(userId, TokenType.REFRESH);
    Integer maxSessions = securityProperties.getMaxConcurrentSessions();
    if (maxSessions != null && activeSessions >= maxSessions) {
      throw new BadRequestException("exception.auth.max-sessions", user.getUsername());
    }

    String accessJti = UUID.randomUUID().toString();
    String refreshJti = UUID.randomUUID().toString();

    String accessToken = jwtUtil.generateAccessToken(user, accessJti);
    String refreshToken = jwtUtil.generateRefreshToken(user, refreshJti);

    var issuedAt = TimeUtil.offsetDateTimeNow();
    var accessExpiry = TimeUtil.toOffsetDateTime(jwtUtil.extractExpirationDate(accessToken));
    var refreshExpiry = TimeUtil.toOffsetDateTime(jwtUtil.extractExpirationDate(refreshToken));

    userSessionService.createSession(
        userId, accessJti, refreshJti, issuedAt, accessExpiry, TokenType.ACCESS.name());
    userSessionService.createSession(
        userId, refreshJti, accessJti, issuedAt, refreshExpiry, TokenType.REFRESH.name());

    return JwtDto.builder()
        .token(accessToken)
        .refreshToken(refreshToken)
        .expireAt(jwtUtil.extractExpirationDate(accessToken))
        .expireRefreshAt(jwtUtil.extractExpirationDate(refreshToken))
        .build();
  }
}
