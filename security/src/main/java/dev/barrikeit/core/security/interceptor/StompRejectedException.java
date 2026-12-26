package dev.barrikeit.core.security.interceptor;

import java.io.Serial;
import org.springframework.messaging.MessagingException;

/** A STOMP frame was refused. The message is only a code, safe to show to the client. */
public class StompRejectedException extends MessagingException {

  @Serial private static final long serialVersionUID = 1L;

  public static final String TOKEN_EXPIRED = "TOKEN_EXPIRED";
  public static final String SESSION_REVOKED = "SESSION_REVOKED";
  public static final String AUTH_FAILED = "AUTH_FAILED";
  public static final String ACCESS_DENIED = "ACCESS_DENIED";

  public StompRejectedException(String code) {
    super(code);
  }
}
