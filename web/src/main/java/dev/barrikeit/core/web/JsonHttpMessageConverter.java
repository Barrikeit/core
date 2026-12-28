package dev.barrikeit.core.web;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The JSON of the HTTP requests and answers, as {@code new MappingJackson2HttpMessageConverter()} read
 * and wrote it with Jackson 2, so that the clients see no difference. Unlike the defaults of Jackson 3,
 * dates are numbers, the properties keep the order of the class, null is accepted for a primitive, and
 * so is what comes after the JSON.
 */
public class JsonHttpMessageConverter extends JacksonJsonHttpMessageConverter {

  public JsonHttpMessageConverter() {
    super(
        JsonMapper.builderWithJackson2Defaults()
            // What Spring set or registered besides the defaults of Jackson 2
            .enable(MapperFeature.DETECT_PARAMETER_NAMES)
            // What a constructor takes is written first, also if it is private, as in Response
            .changeDefaultVisibility(
                visible -> visible.withCreatorVisibility(JsonAutoDetect.Visibility.ANY))
            .disable(MapperFeature.DEFAULT_VIEW_INCLUSION)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES));
  }
}
