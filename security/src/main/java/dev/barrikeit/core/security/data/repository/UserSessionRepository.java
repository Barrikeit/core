package dev.barrikeit.core.security.data.repository;

import dev.barrikeit.core.security.data.entity.UserSession;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Repository for {@link UserSession} — active JWT session tracking.
 *
 * <p>Extends {@link GenericRepository} which provides standard CRUD operations via {@code
 * JpaRepository<UserSession, UUID>}.
 */
@Repository
public interface UserSessionRepository extends GenericRepository<UserSession, UUID> {

  List<UserSession> findAllByUserId(UUID userId);

  Optional<UserSession> findByUserIdAndJti(UUID userId, String jti);

  boolean existsByUserIdAndJti(UUID userId, String jti);

  int countByUserIdAndTokenType(UUID userId, String tokenType);

  int countByUserIdAndTokenTypeAndExpiresAtAfter(
      UUID userId, String tokenType, OffsetDateTime now);

  List<UserSession> findByUserIdAndTokenTypeAndExpiresAtAfterOrderByIssuedAtDesc(
      UUID userId, String tokenType, OffsetDateTime now);

  /** Which of these jtis still have a session. */
  @Query("select s.jti from UserSession s where s.jti in :jtis")
  Set<String> findExistingJtis(@Param("jtis") Collection<String> jtis);

  @Modifying(flushAutomatically = true)
  @Query("delete from UserSession s where s.userId = :userId")
  void deleteByUserId(@Param("userId") UUID userId);

  @Modifying(flushAutomatically = true)
  @Query("delete from UserSession s where s.userId = :userId and s.expiresAt < :now")
  void deleteByUserIdAndExpiresAtBefore(
      @Param("userId") UUID userId, @Param("now") OffsetDateTime now);

  /**
   * Deletes both rows of a pair given either jti, even if one of them is already gone. A single
   * statement, so of two simultaneous calls only one deletes anything.
   *
   * @return how many rows were deleted
   */
  @Modifying(flushAutomatically = true)
  @Query("delete from UserSession s where s.userId = :userId and (s.jti = :jti or s.jtiPair = :jti)")
  int deletePair(@Param("userId") UUID userId, @Param("jti") String jti);

  void deleteByUserIdAndJti(UUID userId, String jti);

  /** Cleans up expired sessions — call periodically via a scheduler. */
  @Transactional
  @Modifying(flushAutomatically = true)
  @Query("delete from UserSession s where s.expiresAt < :now")
  void deleteByExpiresAtBefore(@Param("now") OffsetDateTime now);
}
