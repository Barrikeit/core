package dev.barrikeit.core.data.repository;

import dev.barrikeit.core.data.entity.GenericEntity;
import java.io.Serializable;
import javax.sql.DataSource;

public abstract class GenericRepository<E extends GenericEntity<I>, I extends Serializable>
    extends BaseRepository<E, I> {

  protected GenericRepository(DataSource dataSource) {
    super(dataSource);
  }
}
