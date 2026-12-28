package dev.barrikeit.core.service.base;

import java.io.Serializable;
import lombok.extern.log4j.Log4j2;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>Generic Service Class</b>
 *
 * <p>abstract class that crud
 *
 * @param <E> the entity type that extends {@link GenericEntity}.
 * @param <I> the type of the entity's identifier, which must be {@link Serializable}.
 * @param <D> the DTO type that extends {@link BaseDto}.
 */
@Log4j2
public abstract class GenericCrudService<
        E extends GenericEntity<I>, I extends Serializable, D extends BaseDto>
    extends GenericService<E, I, D> implements CrudableService<E, I, D> {

  private final GenericRepository<E, I> repository;
  private final BaseMapper<E, D> mapper;

  protected GenericCrudService(GenericRepository<E, I> repository, BaseMapper<E, D> mapper) {
    super(repository, mapper);
    this.repository = repository;
    this.mapper = mapper;
  }

  /**
   * Creates a row, and never changes an existing one: an id that already exists is a {@code
   * ConflictException}, and one that the client cannot choose, a {@code BadRequestException}. To save
   * an entity that may already exist, use {@code save(entity)}.
   */
  @Override
  @Transactional
  public D save(D dto) {
    return mapper.toDto(insert(mapper.toEntity(dto)));
  }

  @Override
  @Transactional
  public E save(E entity) {
    return repository.save(entity);
  }

  @Override
  @Transactional
  public D update(I id, D dto) {
    E entity = findEntity(id);
    mapper.updateEntity(dto, entity);
    return mapper.toDto(repository.save(entity));
  }

  @Override
  @Transactional
  public void delete(I id) {
    E entity = findEntity(id);
    repository.delete(entity);
  }
}
