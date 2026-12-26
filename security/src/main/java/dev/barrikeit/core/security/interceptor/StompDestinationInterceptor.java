package dev.barrikeit.core.security.interceptor;

import dev.barrikeit.core.security.config.SecurityProperties;
import java.util.List;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.util.AntPathMatcher;

/**
 * Decides which destinations a client may use. Everything not listed here is denied:
 *
 * <ul>
 *   <li>SEND to {@code /app/**}: straight to the broker, it would look like a server message.
 *   <li>SUBSCRIBE to {@code /user/queue/**} and to {@code security.websocket.topics}.
 *   <li>Frames without a destination of their own. Frames that only a server may send are denied:
 *       Spring would broadcast a client's MESSAGE frame.
 * </ul>
 */
@Slf4j
public class StompDestinationInterceptor implements ChannelInterceptor {

  private static final String APPLICATION_PREFIX = "/app/";
  private static final String USER_QUEUE_PREFIX = "/user/queue/";

  /**
   * How Spring names one user's destination inside the broker: {@code /queue/x-user<session>}. The
   * same happens to {@code /user/topic/x}, so a listed pattern could match someone else's.
   */
  private static final String USER_SUFFIX = "-user";

  /** Wildcards of the simple broker and of the usual external ones. */
  private static final Pattern WILDCARD = Pattern.compile("[*?{}#>]");

  private final AntPathMatcher matcher = new AntPathMatcher();
  private final List<String> topics;

  public StompDestinationInterceptor(SecurityProperties properties) {
    this.topics = properties.getWebsocket().getTopics();
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (accessor == null || !isAllowed(accessor)) {
      log.debug("STOMP {} rejected", accessor == null ? null : accessor.getCommand());
      throw new StompRejectedException(StompRejectedException.ACCESS_DENIED);
    }
    return message;
  }

  private boolean isAllowed(StompHeaderAccessor accessor) {
    StompCommand command = accessor.getCommand();
    if (command == null) {
      return accessor.getMessageType() == SimpMessageType.HEARTBEAT;
    }
    String destination = accessor.getDestination();
    return switch (command) {
      case CONNECT, STOMP, DISCONNECT, UNSUBSCRIBE, ACK, NACK, BEGIN, COMMIT, ABORT -> true;
      case SEND -> destination != null && destination.startsWith(APPLICATION_PREFIX);
      case SUBSCRIBE -> destination != null && canSubscribe(destination);
      default -> false;
    };
  }

  private boolean canSubscribe(String destination) {
    if (WILDCARD.matcher(destination).find()) {
      return false;
    }
    return destination.startsWith(USER_QUEUE_PREFIX)
        || topics.contains(destination)
        || (!destination.contains(USER_SUFFIX)
            && topics.stream().anyMatch(topic -> matcher.match(topic, destination)));
  }
}
