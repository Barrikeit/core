package dev.barrikeit.core.security.interceptor;

import dev.barrikeit.core.security.service.UserSessionService;
import dev.barrikeit.core.security.util.JwtConstants;
import dev.barrikeit.core.security.util.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * STOMP interceptor that authenticates the {@code CONNECT} frame, or its equivalent {@code STOMP},
 * with a Bearer JWT, and rejects every other frame of a socket that has not authenticated. The
 * {@code Authorization} header goes no further than here, in any frame.
 *
 * <p>On success the authenticated {@link UsernamePasswordAuthenticationToken} is exposed to
 * {@code @MessageMapping} methods via {@code Principal}, and the token's id and expiry are kept in the
 * socket's attributes so that {@link SocketMonitor} can close it when the login ends.
 *
 * <p>{@link dev.barrikeit.core.security.config.WebSocketSecurityAutoConfiguration} registers it.
 * Active only when {@code security.enabled=true} (or the property is missing).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnClass(name = "org.springframework.messaging.support.ChannelInterceptor")
@ConditionalOnProperty(name = "security.enabled", havingValue = "true", matchIfMissing = true)
public class JwtChannelInterceptor implements ChannelInterceptor {

  private static final String BEARER_PREFIX = "Bearer ";

  private final JwtUtil jwtUtil;
  private final UserSessionService userSessionService;

  /** Spring handles both frames as a connect. */
  static boolean isConnect(StompCommand command) {
    return command == StompCommand.CONNECT || command == StompCommand.STOMP;
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (accessor == null) {
      throw new StompRejectedException(StompRejectedException.AUTH_FAILED);
    }

    // Read before removing it: only a connect needs it
    String authorization = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
    removeAuthorization(accessor);

    if (isConnect(accessor.getCommand())) {
      connect(accessor, authorization);
      return message;
    }
    if (accessor.getMessageType() == SimpMessageType.HEARTBEAT
        || accessor.getCommand() == StompCommand.DISCONNECT) {
      return message;
    }

    // A user alone is not enough: it can come from the HTTP handshake
    Map<String, Object> attributes = accessor.getSessionAttributes();
    SocketToken token = SocketToken.of(attributes);
    if (accessor.getUser() == null || (attributes != null && token == null)) {
      log.debug("STOMP {} rejected — not authenticated", accessor.getCommand());
      throw new StompRejectedException(StompRejectedException.AUTH_FAILED);
    }
    if (token != null && token.hasEnded()) {
      return null; // about to be closed: drop the frame, so that the close status is the right one
    }
    return message;
  }

  private void connect(StompHeaderAccessor accessor, String authorization) {
    if (SocketToken.of(accessor.getSessionAttributes()) != null) {
      throw rejected(StompRejectedException.AUTH_FAILED, "already connected");
    }

    String jwt = extractToken(authorization);
    if (!StringUtils.hasText(jwt)) {
      throw rejected(StompRejectedException.AUTH_FAILED, "no token");
    }

    Claims claims;
    try {
      claims = jwtUtil.parseToken(jwt);
    } catch (ExpiredJwtException e) {
      throw rejected(StompRejectedException.TOKEN_EXPIRED, "JWT expired");
    } catch (JwtException | IllegalArgumentException e) {
      throw rejected(StompRejectedException.AUTH_FAILED, "invalid token");
    }
    if (JwtUtil.isRefreshToken(claims)
        || claims.getExpiration() == null
        || claims.get(JwtConstants.USER) == null) {
      throw rejected(StompRejectedException.AUTH_FAILED, "not an access token");
    }
    if (!userSessionService.validateToken(JwtUtil.userId(claims), claims.getId())) {
      throw rejected(StompRejectedException.SESSION_REVOKED, "session revoked");
    }

    UsernamePasswordAuthenticationToken auth =
        new UsernamePasswordAuthenticationToken(
            claims.getSubject(), null, JwtUtil.authorities(claims));

    // principal now available in @MessageMapping via Principal
    accessor.setUser(auth);
    SocketToken.store(
        accessor.getSessionAttributes(), claims.getId(), claims.getExpiration().toInstant());
    log.debug("STOMP connection accepted");
  }

  private static StompRejectedException rejected(String code, String reason) {
    log.warn("STOMP connection rejected — {}", reason);
    return new StompRejectedException(code);
  }

  /**
   * Spring logs the whole message, headers included, when a handler or an event listener fails, and
   * clients may repeat their token in any frame. STOMP header names are case-sensitive.
   */
  private static void removeAuthorization(StompHeaderAccessor accessor) {
    for (String name : accessor.toNativeHeaderMap().keySet()) {
      if (HttpHeaders.AUTHORIZATION.equalsIgnoreCase(name)) {
        accessor.removeNativeHeader(name);
      }
    }
  }

  private static String extractToken(String header) {
    return StringUtils.hasText(header) && header.startsWith(BEARER_PREFIX)
        ? header.substring(BEARER_PREFIX.length())
        : null;
  }
}
