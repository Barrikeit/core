package dev.barrikeit.core.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.deser.ContextualDeserializer;
import com.fasterxml.jackson.databind.deser.std.StdScalarDeserializer;
import java.io.IOException;

/** Reads a value as Jackson would without {@link Sanitize}, and trims it if it is a String. */
public class SanitizeDeserializer extends StdScalarDeserializer<Object>
    implements ContextualDeserializer {

  private final JsonDeserializer<Object> original;

  public SanitizeDeserializer() {
    this(null);
  }

  private SanitizeDeserializer(JsonDeserializer<Object> original) {
    super(Object.class);
    this.original = original;
  }

  @Override
  public JsonDeserializer<?> createContextual(DeserializationContext context, BeanProperty property)
      throws JsonMappingException {
    JsonDeserializer<Object> found =
        context.findContextualValueDeserializer(property.getType(), property);
    return property.getType().hasRawClass(String.class) ? new SanitizeDeserializer(found) : found;
  }

  @Override
  public Object deserialize(JsonParser parser, DeserializationContext context) throws IOException {
    return original.deserialize(parser, context) instanceof String text ? text.strip() : null;
  }
}
