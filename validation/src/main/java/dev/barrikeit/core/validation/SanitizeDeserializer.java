package dev.barrikeit.core.validation;

import tools.jackson.core.JsonParser;
import tools.jackson.databind.BeanProperty;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.deser.std.StdScalarDeserializer;

/** Reads a value as Jackson would without {@link Sanitize}, and trims it if it is a String. */
public class SanitizeDeserializer extends StdScalarDeserializer<Object> {

  private final ValueDeserializer<Object> original;

  public SanitizeDeserializer() {
    this(null);
  }

  private SanitizeDeserializer(ValueDeserializer<Object> original) {
    super(Object.class);
    this.original = original;
  }

  @Override
  public ValueDeserializer<?> createContextual(
      DeserializationContext context, BeanProperty property) {
    ValueDeserializer<Object> found =
        context.findContextualValueDeserializer(property.getType(), property);
    return property.getType().hasRawClass(String.class) ? new SanitizeDeserializer(found) : found;
  }

  @Override
  public Object deserialize(JsonParser parser, DeserializationContext context) {
    return original.deserialize(parser, context) instanceof String text ? text.strip() : null;
  }
}
