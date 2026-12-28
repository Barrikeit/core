package dev.barrikeit.core.springframework.data.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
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
public abstract class GenericMappedEntity<I extends Serializable, O extends BaseEntity>
    extends BaseEntity implements Persistable<I> {

  @Id protected I id;

  // Hibernate 6 cascaded PERSIST by itself because of @MapsId; Hibernate 7 does not
  @MapsId
  @OneToOne(fetch = FetchType.LAZY, cascade = CascadeType.PERSIST)
  protected O owner;

  /**
   * The same row: same entity type and same id. Without an id, only the same object is equal. The
   * other object may be a Hibernate proxy, whose fields are empty: only its getters can be used.
   */
  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof GenericMappedEntity<?, ?> that)) return false;
    return id != null && id.equals(that.getId()) && sameType(this, that);
  }

  /** Does not depend on the id, which changes when the entity is saved. */
  @Override
  public int hashCode() {
    return getClass().hashCode();
  }

  @Override
  public String toString() {
    return "GenericMapped{" + "id=" + id + '}';
  }

  @Override
  public boolean isNew() {
    return getId() == null;
  }
}
