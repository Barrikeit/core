package dev.barrikeit.core.security.interceptor;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

/**
 * Answers a frame that failed with an ERROR frame whose {@code message} header is a code. Only the
 * codes of {@link StompRejectedException} are told apart: other exceptions can carry internal
 * details, so they all become {@code SERVER_ERROR}. Spring closes the socket afterwards.
 */
public class StompErrorHandler extends StompSubProtocolErrorHandler {

  public static final String SERVER_ERROR = "SERVER_ERROR";

  @Override
  public Message<byte[]> handleClientMessageProcessingError(
      Message<byte[]> clientMessage, Throwable ex) {
    String code = SERVER_ERROR;
    if (ex instanceof StompRejectedException) {
      code = ex.getMessage();
    } else if (isUnauthenticated(clientMessage)) {
      code = StompRejectedException.AUTH_FAILED; // Spring itself can refuse these, before core does
    }
    return super.handleClientMessageProcessingError(clientMessage, new MessagingException(code));
  }

  /** Whether it is a frame, other than a connect, of a socket that has not connected. */
  private static boolean isUnauthenticated(Message<byte[]> clientMessage) {
    StompHeaderAccessor accessor =
        clientMessage == null
            ? null
            : MessageHeaderAccessor.getAccessor(clientMessage, StompHeaderAccessor.class);
    return accessor != null
        && !JwtChannelInterceptor.isConnect(accessor.getCommand())
        && SocketToken.of(accessor.getSessionAttributes()) == null;
  }
}
