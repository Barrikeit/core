package dev.barrikeit.core.security.interceptor;

import dev.barrikeit.core.security.service.UserSessionService;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

/**
 * Closes the sockets whose login has ended: when their access token expires, and when their session
 * is gone from the database, which is checked every {@code security.websocket.session-check-interval}
 * with one query for all of them.
 *
 * <p>The client first gets {@code {"code","message","timestamp"}} in {@code /user/queue/errors}, and
 * then the close status {@value #CLOSE_STATUS} with the code as the reason.
 *
 * <p>Has a scheduler of its own, so it neither needs {@code @EnableScheduling} nor replaces the
 * application's.
 */
@Slf4j
public class SocketMonitor
    implements WebSocketHandlerDecoratorFactory, SmartInitializingSingleton, DisposableBean {

  public static final int CLOSE_STATUS = 4401;

  private static final String ERROR_DESTINATION = "/queue/errors";
  private static final Duration EXPIRY_CHECK_INTERVAL = Duration.ofSeconds(1);

  /** Time for the message to leave, because the broker delivers it in other threads. */
  private static final Duration CLOSE_DELAY = Duration.ofMillis(500);

  /** Databases limit how many parameters a query can have. */
  private static final int MAX_JTIS_PER_QUERY = 10_000;

  private static final Map<String, String> MESSAGES =
      Map.of(
          StompRejectedException.TOKEN_EXPIRED, "The access token has expired",
          StompRejectedException.SESSION_REVOKED, "The session has been closed");

  /** Sent to the client before its socket is closed. The timestamp is in epoch milliseconds. */
  public record SocketError(String code, String message, long timestamp) {}

  private final Map<String, WebSocketSession> sockets = new ConcurrentHashMap<>();
  private final SimpleAsyncTaskScheduler scheduler = new SimpleAsyncTaskScheduler();
  private final UserSessionService userSessionService;
  private final Supplier<SimpMessagingTemplate> messagingTemplate;
  private final Duration checkInterval;

  /**
   * @param messagingTemplate looked up when needed: the broker's own configuration depends on this
   */
  public SocketMonitor(
      UserSessionService userSessionService,
      Supplier<SimpMessagingTemplate> messagingTemplate,
      Duration checkInterval) {
    this.userSessionService = userSessionService;
    this.messagingTemplate = messagingTemplate;
    this.checkInterval = checkInterval;
    // Closing a socket can block on a client that stopped answering: each in its own thread
    scheduler.setVirtualThreads(true);
    scheduler.setThreadNamePrefix("ws-session-");
  }

  @Override
  public void afterSingletonsInstantiated() {
    scheduler.scheduleAtFixedRate(this::closeExpired, EXPIRY_CHECK_INTERVAL);
    scheduler.scheduleWithFixedDelay(this::closeRevoked, checkInterval);
  }

  @Override
  public void destroy() {
    scheduler.close();
  }

  @Override
  public WebSocketHandler decorate(WebSocketHandler handler) {
    return new WebSocketHandlerDecorator(handler) {
      @Override
      public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        sockets.put(session.getId(), session);
        super.afterConnectionEstablished(session);
      }

      @Override
      public void afterConnectionClosed(WebSocketSession session, CloseStatus status)
          throws Exception {
        sockets.remove(session.getId());
        super.afterConnectionClosed(session, status);
      }
    };
  }

  private void closeExpired() {
    for (WebSocketSession socket : sockets.values()) {
      SocketToken token = SocketToken.of(socket.getAttributes());
      if (token != null && token.isExpired()) {
        end(socket, token, StompRejectedException.TOKEN_EXPIRED);
      }
    }
  }

  private void closeRevoked() {
    try {
      Map<WebSocketSession, SocketToken> authenticated = new HashMap<>();
      for (WebSocketSession socket : sockets.values()) {
        SocketToken token = SocketToken.of(socket.getAttributes());
        if (token != null && !token.hasEnded() && !token.isExpired()) {
          authenticated.put(socket, token);
        }
      }
      Set<String> existing = existing(authenticated.values().stream().map(SocketToken::jti).toList());
      authenticated.forEach(
          (socket, token) -> {
            if (!existing.contains(token.jti())) {
              end(socket, token, StompRejectedException.SESSION_REVOKED);
            }
          });
    } catch (RuntimeException e) {
      log.warn("Could not check the sessions of the open sockets, will retry", e);
    }
  }

  private Set<String> existing(List<String> jtis) {
    Set<String> existing = new HashSet<>();
    for (int from = 0; from < jtis.size(); from += MAX_JTIS_PER_QUERY) {
      int to = Math.min(from + MAX_JTIS_PER_QUERY, jtis.size());
      existing.addAll(userSessionService.findExistingJtis(new ArrayList<>(jtis.subList(from, to))));
    }
    return existing;
  }

  private void end(WebSocketSession socket, SocketToken token, String code) {
    if (!token.end()) {
      return;
    }
    log.debug("Closing socket {}: {}", socket.getId(), code);
    try {
      notifyClient(socket.getId(), code);
    } catch (RuntimeException e) {
      log.debug("Could not tell socket {} why it is being closed", socket.getId(), e);
    }
    scheduler.schedule(() -> close(socket, code), Instant.now().plus(CLOSE_DELAY));
  }

  /** With the socket's id as the user, Spring delivers only to that socket. */
  private void notifyClient(String socketId, String code) {
    SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
    headers.setSessionId(socketId);
    headers.setLeaveMutable(true);
    messagingTemplate
        .get()
        .convertAndSendToUser(
            socketId,
            ERROR_DESTINATION,
            new SocketError(code, MESSAGES.get(code), System.currentTimeMillis()),
            headers.getMessageHeaders());
  }

  private static void close(WebSocketSession socket, String code) {
    try {
      socket.close(new CloseStatus(CLOSE_STATUS, code));
    } catch (Exception e) {
      log.debug("Could not close socket {}", socket.getId(), e);
    }
  }
}
