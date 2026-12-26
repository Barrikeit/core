package dev.barrikeit.core.springframework.data.entity;

import jakarta.persistence.MappedSuperclass;
import java.io.Serial;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.proxy.LazyInitializer;

@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@MappedSuperclass
public abstract class BaseEntity extends dev.barrikeit.core.data.entity.BaseEntity {
  @Serial private static final long serialVersionUID = 1L;

  /**
   * Whether two objects are entities of the same type. The second one may be a Hibernate proxy,
   * which is not loaded: it stands for its declared type or a subtype, and they share their ids.
   */
  static boolean sameType(BaseEntity entity, Object other) {
    LazyInitializer proxy = HibernateProxy.extractLazyInitializer(other);
    return proxy != null
        ? proxy.getPersistentClass().isInstance(entity)
        : entity.getClass() == other.getClass();
  }
}
