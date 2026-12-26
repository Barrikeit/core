package dev.barrikeit.core.data.entity;

import java.io.Serial;
import java.io.Serializable;

public abstract class GenericMappedEntity<I extends Serializable, O extends BaseEntity>
    extends BaseEntity implements Persistable<I> {

  @Serial private static final long serialVersionUID = 1L;

  protected I id;
  protected O owner;

  protected GenericMappedEntity() {}

  public I getId() {
    return id;
  }

  public void setId(I id) {
    this.id = id;
  }

  public O getOwner() {
    return owner;
  }

  public void setOwner(O owner) {
    this.owner = owner;
  }

  /** The same row: same type and same id. Without an id, only the same object is equal. */
  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof GenericMappedEntity<?, ?> that)) return false;
    return id != null && id.equals(that.getId()) && getClass() == that.getClass();
  }

  /** Does not depend on the id, which changes when the entity is saved. */
  @Override
  public int hashCode() {
    return getClass().hashCode();
  }

  @Override
  public String toString() {
    return getClass().getSimpleName() + "{id=" + id + "}";
  }

  public boolean isNew() {
    return getId() == null;
  }
}
