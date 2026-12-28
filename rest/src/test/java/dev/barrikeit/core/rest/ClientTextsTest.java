package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.filter.constants.ExceptionConstants;
import dev.barrikeit.core.rest.RestApp.Item;
import dev.barrikeit.core.rest.RestApp.ItemDto;
import dev.barrikeit.core.rest.RestApp.ItemService;
import dev.barrikeit.core.rest.base.GenericCrudController;
import dev.barrikeit.core.util.validation.SearchParams;
import jakarta.validation.ConstraintViolationException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** The translated texts with what users type, and in applications that are set up differently. */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(
    classes = RestApp.class,
    properties = {
      "spring.datasource.url=jdbc:h2:mem:client",
      "spring.jpa.open-in-view=false",
      // It warns when it starts that its addresses are open, and here no warning is expected
      "springdoc.api-docs.enabled=false",
      "springdoc.swagger-ui.enabled=false"
    })
@AutoConfigureMockMvc
@Import({
  SearchTextsTest.ItemSearch.class,
  SearchTextsTest.SearchController.class,
  ClientTextsTest.ValidatedController.class,
  ClientTextsTest.ConstraintAdvice.class
})
class ClientTextsTest {

  @Autowired MockMvc mvc;

  private Locale serverLanguage;

  @BeforeEach
  void spanishServer() {
    serverLanguage = Locale.getDefault();
    Locale.setDefault(Locale.of("es", "ES"));
  }

  @AfterEach
  void restore() {
    Locale.setDefault(serverLanguage);
    LocaleContextHolder.resetLocaleContext();
  }

  private static JsonNode send(
      MockMvc mvc, int status, MockHttpServletRequestBuilder request, String language)
      throws Exception {
    var response =
        mvc.perform(request.locale(Locale.forLanguageTag(language))).andReturn().getResponse();
    assertThat(response.getStatus()).isEqualTo(status);
    return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"{0}", "{", "{0", "}", "o'brien", "''", "\"q\"", "<b>x</b>", "${7*7}", "a\nb"})
  void whatTheUserTypedIsQuotedAsItIsAndNotLogged(String name, CapturedOutput output)
      throws Exception {
    assertThat(send(mvc, 400, get("/search").param("sort", name), "en").get("title").asText())
        .isEqualTo(name + " is not a valid sort field");
    assertThat(send(mvc, 400, get("/search").param("sort", name), "es").get("title").asText())
        .isEqualTo(name + " no es un criterio de ordenación válido");
    assertThat(output.getAll()).doesNotContain("WARN", "ERROR", "not a valid sort");
  }

  @Test
  void aVeryLongNameIsStillABadRequest() throws Exception {
    String name = "a".repeat(5000);
    assertThat(
            send(mvc, 400, get("/search").param("search", name + ":x"), "en").get("title").asText())
        .isEqualTo(name + " is not a valid search filter");
  }

  @Test
  void aValidatedControllerAnswersTheConstraintInTheLanguageOfTheRequest() throws Exception {
    for (String language : new String[] {"en", "es-MX", "fr"}) {
      assertThat(
              send(mvc, 400, get("/validated").param("search", "{0}~<b>"), language)
                  .get("message")
                  .asText())
          .isEqualTo(
              language.startsWith("es")
                  ? "La búsqueda no tiene el formato correcto"
                  : "The search does not have the correct format");
    }
  }

  /** Without an application context, and with controllers and advice of the application's own. */
  @Test
  void anApplicationWithoutTextsGetsCores() throws Exception {
    MockMvc own =
        MockMvcBuilders.standaloneSetup(new OwnController("x", mock(ItemService.class)))
            .setControllerAdvice(new OwnAdvice("x"))
            .build();
    assertThat(send(own, 200, delete("/id/1"), "es").get("message").asText())
        .isEqualTo("Eliminado con éxito");
    assertThat(send(own, 200, delete("/id/1"), "fr").get("message").asText())
        .isEqualTo("Deleted successfully");
    assertThat(send(own, 400, get("/bad/{name}", "{1}'"), "fr").get("title").asText())
        .isEqualTo("{1}' is not a valid search filter");
  }

  @Test
  void theApplicationsTextsComeFirst() {
    StaticMessageSource texts = new StaticMessageSource();
    texts.addMessage("response.deleted", Locale.ENGLISH, "Gone");
    texts.addMessage(ExceptionConstants.ERROR_INVALID_SORT, Locale.ENGLISH, "No {0}");
    assertThat(ClientTexts.translate(texts, "response.deleted", null, Locale.ENGLISH))
        .isEqualTo("Gone");
    assertThat(ClientTexts.translate(texts, "response.deleted", null, Locale.of("es")))
        .isEqualTo("Eliminado con éxito");
    assertThat(
            ClientTexts.translate(
                texts, ExceptionConstants.ERROR_INVALID_SORT, new Object[] {"{0}"}, Locale.ENGLISH))
        .isEqualTo("No {0}");
  }

  @Test
  void aTextOutsideARequestIsInTheLanguageOfTheThread() {
    RequestContextHolder.resetRequestAttributes(); // the test framework sets one
    LocaleContextHolder.setLocale(Locale.FRENCH);
    assertThat(ClientTexts.forCurrentRequest("response.deleted")).isEqualTo("Deleted successfully");
    LocaleContextHolder.setLocale(Locale.of("es"));
    assertThat(ClientTexts.forCurrentRequest("response.deleted")).isEqualTo("Eliminado con éxito");
    assertThat(ClientTexts.forCurrentRequest("response.none")).isNull();
  }

  @RestController
  static class OwnController extends GenericCrudController<Item, Long, ItemDto> {
    OwnController(String own, ItemService service) {
      super(service);
    }

    @GetMapping("/bad/{name}")
    void bad(@PathVariable("name") String name) {
      throw new BadRequestException(ExceptionConstants.ERROR_INVALID_FILTER, name);
    }
  }

  @RestControllerAdvice
  static class OwnAdvice extends ExceptionController {
    OwnAdvice(String own) {}
  }

  @Validated
  @RestController
  static class ValidatedController {
    @GetMapping("/validated")
    public void search(@RequestParam("search") @SearchParams String search) {}
  }

  /** Sends the message of the constraint, as the applications' own handlers do. */
  @Order(Ordered.HIGHEST_PRECEDENCE)
  @RestControllerAdvice
  static class ConstraintAdvice {
    record Message(String message) {}

    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Message constraint(ConstraintViolationException ex) {
      return new Message(ex.getConstraintViolations().iterator().next().getMessage());
    }
  }
}
