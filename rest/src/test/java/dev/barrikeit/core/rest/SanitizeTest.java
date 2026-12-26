package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import dev.barrikeit.core.validation.Alphanumeric;
import dev.barrikeit.core.validation.Sanitize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** With the converter that the applications create themselves, which knows nothing of Spring Boot. */
class SanitizeTest {

  private final Endpoint endpoint = new Endpoint();

  private MockHttpServletResponse send(String json) throws Exception {
    return MockMvcBuilders.standaloneSetup(endpoint)
        .setControllerAdvice(new ExceptionController())
        .setMessageConverters(new MappingJackson2HttpMessageConverter())
        .build()
        .perform(post("/").contentType(MediaType.APPLICATION_JSON).content(json))
        .andReturn()
        .getResponse();
  }

  @Test
  void onlyAnnotatedTextsAreTrimmedAndBeforeValidation() throws Exception {
    MockHttpServletResponse response =
        send(
            """
            {"code": "  AB\\t", "password": " secret ", "tags": [" a "], "size": 3,
             "inner": {"name": " x "}}""");
    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
    assertThat(endpoint.received.code).isEqualTo("AB");
    assertThat(endpoint.received.password).isEqualTo(" secret ");
    assertThat(endpoint.received.tags).containsExactly(" a ");
    assertThat(endpoint.received.size).isEqualTo(3);
    assertThat(endpoint.received.inner.name()).isEqualTo("x");
  }

  @Test
  void blankAndMissingTexts() throws Exception {
    assertThat(send("{\"code\": \"   \"}").getStatus()).isEqualTo(400);
    assertThat(send("{\"code\": null}").getStatus()).isEqualTo(400);
    assertThat(send("{\"code\": {}}").getStatus()).isEqualTo(400);
    assertThat(send("{\"code\": \"A\", \"inner\": {\"name\": null}}").getStatus()).isEqualTo(200);
    assertThat(endpoint.received.inner.name()).isNull();
  }

  @Getter
  @Setter
  static class Dto {
    @NotBlank
    @Size(max = 2)
    @Alphanumeric
    @Sanitize
    private String code;

    private String password;

    // Not a text: nothing changes
    @Sanitize private List<String> tags;
    @Sanitize private Integer size;

    private Inner inner;
  }

  record Inner(@Sanitize String name) {}

  @RestController
  static class Endpoint {
    private Dto received;

    @PostMapping("/")
    void receive(@Valid @RequestBody Dto dto) {
      received = dto;
    }
  }
}
