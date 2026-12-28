package dev.barrikeit.core.security.service;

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
 *
 * <p>A login or a refresh saves everything or nothing: if the new session cannot be saved, the ones
 * that it replaces stay open. The password is checked before that transaction starts.
 *
 * <p>Between loading the user and saving the session, another request can ban that user and end their
 * sessions, and the new one would survive. Only the application knows how to lock an account, so to
 * close that gap:
 *
 * <ul>
 *   <li>Whatever blocks a user locks the account and, in the same transaction, calls {@link
 *       UserSessionService#revokeAll}.
 *   <li>For a refresh, lock the account in {@link BasicUserDetailsService#loadDetailsByCode}, which is
 *       called in the transaction that saves the session.
 *   <li>For a login, override {@link #login}: check the password, start a transaction, lock the
 *       account, check again that it is not blocked and that its password is still the same, and call
 *       {@link #openSession}.
 * </ul>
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
    // openSession has its own, but an application may override it to save more
    return userSessionService.inTransaction(() -> openSession(user));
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

    return userSessionService.inTransaction(() -> replaceSession(userId, refresh.getId()));
  }

  private JwtDto replaceSession(UUID userId, String refreshJti) {
    BasicUserDetails user = userDetailsService.loadUserByCode(userId);
    if (!user.isEnabled()) {
      throw new UnauthorizedException("exception.auth.account-disabled");
    }
    if (!user.isAccountNonLocked()) {
      throw new UnauthorizedException("exception.auth.account-locked");
    }
    if (!userSessionService.revokeTokenPair(userId, refreshJti)) {
      throw new UnauthorizedException("exception.auth.token-invalid"); // used at the same time
    }
    return openSession(user);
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

  /**
   * Opens a session for a user who has already been checked, ending the oldest ones if there are too
   * many. Joins the transaction of the caller, if there is one: undoing it undoes the session too.
   */
  protected JwtDto openSession(BasicUserDetails user) {
    return userSessionService.inTransaction(() -> issueTokenPair(user));
  }

  private JwtDto issueTokenPair(BasicUserDetails user) {
    UUID userId = user.getId();

    userSessionService.deleteExpiredSessions(userId);
    Integer maxSessions = securityProperties.getMaxConcurrentSessions();
    if (maxSessions != null) {
      int revoked = userSessionService.revokeOldestSessions(userId, maxSessions - 1);
      if (revoked > 0) {
        log.debug("Session limit reached: {} old session(s) revoked", revoked);
      }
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
