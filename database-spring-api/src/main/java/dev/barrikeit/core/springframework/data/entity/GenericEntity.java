package dev.barrikeit.core.springframework.data.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.springframework.data.domain.Persistable;

@SuperBuilder(toBuilder = true)
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@MappedSuperclass
public abstract class GenericEntity<I extends Serializable> extends BaseEntity
    implements Persistable<I> {

  @NotNull
  @Id
  @GeneratedValue(strategy = GenerationType.AUTO)
  @IdOfItsType
  @Column(name = "id", updatable = false, nullable = false)
  protected I id;

  /**
   * The same row: same entity type and same id. Without an id, only the same object is equal. The
   * other object may be a Hibernate proxy, whose fields are empty: only its getters can be used.
   */
  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof GenericEntity<?> that)) return false;
    return id != null && id.equals(that.getId()) && sameType(this, that);
  }

  /** Does not depend on the id, which changes when the entity is saved. */
  @Override
  public int hashCode() {
    return getClass().hashCode();
  }

  @Override
  public String toString() {
    return "Generic{" + "id=" + id + '}';
  }

  @Override
  public boolean isNew() {
    return getId() == null;
  }
}
