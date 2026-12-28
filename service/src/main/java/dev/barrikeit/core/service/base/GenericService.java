package dev.barrikeit.core.service.base;

import jakarta.persistence.EntityManager;
import java.io.Serializable;
import lombok.extern.log4j.Log4j2;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.exception.ConflictException;
import dev.barrikeit.core.filter.constants.ExceptionConstants;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.jpa.repository.JpaContext;

/**
 * <b>Generic Service Class</b>
 *
 * <p>This abstract class provides a generic implementation of service operations for managing
 * entities and their corresponding DTOs. It interacts with a {@link GenericRepository} for data
 * access and uses a {@link BaseMapper} for object mapping between entities and DTOs.
 *
 * @param <E> the entity type that extends {@link GenericEntity}.
 * @param <I> the type of the entity's identifier, which must be {@link Serializable}.
 * @param <D> the DTO type that extends {@link BaseDto}.
 */
@Log4j2
public abstract class GenericService<
        E extends GenericEntity<I>, I extends Serializable, D extends BaseDto>
    extends BaseService<E, I, D> {

  private final GenericRepository<E, I> repository;

  /** Null in a service that was not created by Spring. */
  @Autowired private ObjectProvider<JpaContext> jpaContext;

  protected GenericService(GenericRepository<E, I> repository, BaseMapper<E, D> mapper) {
    super(repository, mapper);
    this.repository = repository;
  }

  /**
   * Saves an entity that must be new. The repository would update the row that has the same id, even
   * if another request creates it between a check and the save. {@code persist} always inserts, so the
   * second of two simultaneous creates breaks the primary key.
   */
  E insert(E entity) {
    I id = entity.getId();
    if (id == null) {
      return repository.save(entity);
    }
    if (repository.existsById(id)) {
      throw new ConflictException(ExceptionConstants.ERROR_DUPLICATE);
    }
    JpaContext context = jpaContext == null ? null : jpaContext.getIfAvailable();
    if (context == null) {
      return repository.save(entity);
    }
    EntityManager entityManager = context.getEntityManagerByManagedType(entity.getClass());
    if (hasGeneratedId(entity, entityManager)) {
      throw new BadRequestException(ExceptionConstants.ERROR_GENERATED_ID);
    }
    entityManager.persist(entity);
    return entity;
  }

  private static boolean hasGeneratedId(Object entity, EntityManager entityManager) {
    return !entityManager
        .getEntityManagerFactory()
        .unwrap(SessionFactoryImplementor.class)
        .getMappingMetamodel()
        .getEntityDescriptor(entity.getClass())
        .getGenerator()
        .allowAssignedIdentifiers();
  }
}
