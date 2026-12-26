package dev.barrikeit.core.security.interceptor;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** The access token that a socket authenticated with, kept in the socket's attributes. */
final class SocketToken {

  private static final String ATTRIBUTE = SocketToken.class.getName();

  private final String jti;
  private final Instant expiresAt;
  private final AtomicBoolean ended = new AtomicBoolean();

  private SocketToken(String jti, Instant expiresAt) {
    this.jti = jti;
    this.expiresAt = expiresAt;
  }

  static void store(Map<String, Object> attributes, String jti, Instant expiresAt) {
    if (attributes != null) {
      attributes.put(ATTRIBUTE, new SocketToken(jti, expiresAt));
    }
  }

  /** Null if the socket has not authenticated. */
  static SocketToken of(Map<String, Object> attributes) {
    return attributes == null ? null : (SocketToken) attributes.get(ATTRIBUTE);
  }

  String jti() {
    return jti;
  }

  boolean isExpired() {
    return !Instant.now().isBefore(expiresAt);
  }

  boolean hasEnded() {
    return ended.get();
  }

  /** False if it had already ended. */
  boolean end() {
    return ended.compareAndSet(false, true);
  }
}
