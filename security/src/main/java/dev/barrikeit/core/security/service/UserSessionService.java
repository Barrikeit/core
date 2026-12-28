package dev.barrikeit.core.security.service;

import dev.barrikeit.core.exception.ValidationException;
import dev.barrikeit.core.security.data.entity.UserSession;
import dev.barrikeit.core.security.data.repository.UserSessionRepository;
import dev.barrikeit.core.security.util.TokenType;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.AllArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages the lifecycle of JWT sessions persisted in {@link UserSession}.
 *
 * <p>Responsibilities: - Create a session record when a token pair is issued - Validate that a
 * token's jti still exists (not revoked) - Revoke token pairs on logout or refresh - Count active
 * sessions for concurrency control - Expose expired session cleanup for scheduled tasks
 *
 * <p>Shared by both REST and WS security configurations.
 */
@Service
@AllArgsConstructor
public class UserSessionService {

  private final UserSessionRepository repository;

  /** Runs several changes as one: if any fails, none is saved. Joins a transaction already open. */
  @Transactional
  public <T> T inTransaction(Supplier<T> changes) {
    return changes.get();
  }

  /**
   * Persists a new token session record.
   *
   * @param userId the user this token belongs to
   * @param jti this token's unique JWT ID
   * @param jtiPair the paired token's JWT ID (ACCESS ↔ REFRESH)
   * @param issuedAt when the token was issued
   * @param expiresAt when the token expires
   * @param tokenType "ACCESS" or "REFRESH"
   */
  public void createSession(
      UUID userId,
      String jti,
      String jtiPair,
      OffsetDateTime issuedAt,
      OffsetDateTime expiresAt,
      String tokenType) {
    repository.save(
        UserSession.builder()
            .userId(userId)
            .jti(jti)
            .jtiPair(jtiPair)
            .issuedAt(issuedAt)
            .expiresAt(expiresAt)
            .tokenType(tokenType)
            .build());
  }

  public List<UserSession> findUserSessions(UUID userId) {
    return repository.findAllByUserId(userId);
  }

  /**
   * Finds a specific session by userId and jti.
   *
   * @throws ValidationException if the session does not exist
   */
  public UserSession findSession(UUID userId, String jti) {
    return repository
        .findByUserIdAndJti(userId, jti)
        .orElseThrow(
            () -> new ValidationException("Session not found for userId=%s jti=%s", userId, jti));
  }

  /**
   * Returns true if a session record exists for the given userId and jti. A missing record means
   * the token has been revoked.
   */
  public boolean validateToken(UUID userId, String jti) {
    return repository.existsByUserIdAndJti(userId, jti);
  }

  /**
   * Returns the jtis that still have a session record, with one query. The rest have been revoked.
   */
  public Set<String> findExistingJtis(Collection<String> jtis) {
    return jtis.isEmpty() ? Set.of() : repository.findExistingJtis(jtis);
  }

  /** Returns the number of unexpired sessions of the given type for a user. */
  public int activeSessions(UUID userId, TokenType tokenType) {
    return repository.countByUserIdAndTokenTypeAndExpiresAtAfter(
        userId, tokenType.name(), OffsetDateTime.now());
  }

  /**
   * Revokes an ACCESS/REFRESH token pair. Deletes both this token and its paired token from the
   * session store, whichever of the two is given and even if one has already been cleaned up.
   *
   * @return false if there was nothing to revoke
   */
  @Transactional
  public boolean revokeTokenPair(UUID userId, String jti) {
    return repository.deletePair(userId, jti) > 0;
  }

  /**
   * Revokes a user's oldest sessions until at most {@code keep} unexpired ones are left. Used to
   * enforce {@code security.max-concurrent-sessions}.
   *
   * @return how many were revoked
   */
  @Transactional
  public int revokeOldestSessions(UUID userId, int keep) {
    // A session lives as long as its REFRESH token: the ACCESS one expires long before
    List<UserSession> newestFirst =
        repository.findByUserIdAndTokenTypeAndExpiresAtAfterOrderByIssuedAtDesc(
            userId, TokenType.REFRESH.name(), OffsetDateTime.now());
    List<UserSession> oldest = newestFirst.stream().skip(keep).toList();
    oldest.forEach(session -> repository.deletePair(userId, session.getJti()));
    return oldest.size();
  }

  /**
   * Revokes all sessions for a user — used on account deletion or forced logout.
   *
   * <p>Call it when banning or disabling a user too. Issued access tokens work until their session
   * is gone, and WebSocket applications only see sessions, not whether the user is banned.
   */
  @Transactional
  public void revokeAll(UUID userId) {
    repository.deleteByUserId(userId);
  }

  /** Deletes the expired sessions of one user. Done at every login. */
  @Transactional
  public void deleteExpiredSessions(UUID userId) {
    repository.deleteByUserIdAndExpiresAtBefore(userId, OffsetDateTime.now());
  }

  /**
   * Deletes everyone's expired sessions. Runs every hour in applications that declare {@code
   * @EnableScheduling}.
   */
  @Scheduled(cron = "0 0 * * * *")
  @Transactional
  public void deleteExpiredSessions() {
    repository.deleteByExpiresAtBefore(OffsetDateTime.now());
  }
}
