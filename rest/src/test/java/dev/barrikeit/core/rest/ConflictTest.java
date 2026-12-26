package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(
    classes = RestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:rest", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
class ConflictTest {

  @Autowired MockMvc mvc;
  @Autowired RestApp.Items items;

  @BeforeEach
  void clean() {
    items.deleteAll();
  }

  private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request).andReturn().getResponse();
  }

  private MockHttpServletResponse create(String json) throws Exception {
    return send(post("/items").contentType(MediaType.APPLICATION_JSON).content(json));
  }

  private static void isConflict(MockHttpServletResponse response, String title) throws Exception {
    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentType()).isEqualTo("application/problem+json");
    String body = response.getContentAsString(StandardCharsets.UTF_8);
    JsonNode problem = new ObjectMapper().readTree(body);
    assertThat(problem.get("type").asText()).isEqualTo("urn:error:conflict");
    assertThat(problem.get("title").asText()).isEqualTo(title);
    assertThat(problem.get("instance").asText()).startsWith("/items");
    assertThat(body.toLowerCase(Locale.ROOT))
        .doesNotContain("secret", "constraint", "insert", "delete", "sql", "typed");
  }

  @Test
  void aDuplicateIsAConflict() throws Exception {
    String item = "{\"code\": \"typed\", \"name\": \"one\"}";
    assertThat(create(item).getStatus()).isEqualTo(200);
    isConflict(create(item), "A record with the same data already exists");
  }

  @Test
  void aBrokenRelationIsAConflict() throws Exception {
    String title = "The operation conflicts with related records";
    String created = create("{\"name\": \"parent\"}").getContentAsString();
    long id = new ObjectMapper().readTree(created).get("content").get("id").asLong();
    assertThat(create("{\"name\": \"child\", \"parent\": " + id + "}").getStatus()).isEqualTo(200);
    isConflict(send(delete("/items/id/" + id)), title);
  }

  @Test
  void aMissingRelationIsAConflictInTheLanguageOfTheRequest() throws Exception {
    MockHttpServletRequestBuilder request =
        post("/items")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\": \"child\", \"parent\": 999999}")
            .header("Accept-Language", "es")
            .locale(Locale.of("es"));
    isConflict(send(request), "La operación entra en conflicto con registros relacionados");
  }

  @Test
  void otherIntegrityErrorsAreServerErrors() throws Exception {
    MockHttpServletResponse response = create("{\"code\": \"typed\"}");
    assertThat(response.getStatus()).isEqualTo(500);
    assertThat(response.getContentAsString()).contains("Internal Server Error");
  }

  @Test
  void theErrorsOfOtherDatabasesAreRecognised() throws Exception {
    MockMvc standalone =
        MockMvcBuilders.standaloneSetup(new Failing())
            .setControllerAdvice(new ExceptionController())
            .build();
    Object[][] cases = {
      {"23505", 0, 409}, // PostgreSQL
      {"23503", 0, 409},
      {"23001", 0, 409},
      {"23502", 0, 500},
      {"23514", 0, 500},
      {"23000", 1062, 409}, // MySQL
      {"23000", 1451, 409},
      {"23000", 1452, 409},
      {"23000", 1048, 500},
    };
    for (Object[] c : cases) {
      int status =
          standalone
              .perform(get("/fail").param("state", (String) c[0]).param("code", "" + c[1]))
              .andReturn()
              .getResponse()
              .getStatus();
      assertThat(status).as("%s %s", c[0], c[1]).isEqualTo(c[2]);
    }
  }

  @RestController
  static class Failing {
    @GetMapping("/fail")
    void fail(@RequestParam("state") String state, @RequestParam("code") int code) {
      throw new DataIntegrityViolationException("x", new SQLException("x", state, code));
    }
  }
}
