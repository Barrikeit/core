package dev.barrikeit.core.security.data.repository;

import dev.barrikeit.core.security.data.entity.UserSession;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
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

  void deleteByUserId(UUID userId);

  void deleteByUserIdAndExpiresAtBefore(UUID userId, OffsetDateTime now);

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
  void deleteByExpiresAtBefore(OffsetDateTime now);
}
