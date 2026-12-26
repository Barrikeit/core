package dev.barrikeit.core.data.entity;

import java.io.Serial;
import java.io.Serializable;

public abstract class GenericCodeEntity<I extends Serializable, C extends Serializable>
    extends GenericEntity<I> {

  @Serial private static final long serialVersionUID = 1L;

  protected C code;

  protected GenericCodeEntity() {}

  public C getCode() {
    return code;
  }

  public void setCode(C code) {
    this.code = code;
  }

  @Override
  public String toString() {
    return getClass().getSimpleName() + "{id=" + id + ", code=" + code + "}";
  }
}
