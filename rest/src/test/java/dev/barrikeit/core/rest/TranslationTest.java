package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.exception.ConflictException;
import dev.barrikeit.core.exception.ForbiddenException;
import dev.barrikeit.core.exception.NotFoundException;
import dev.barrikeit.core.exception.UnauthorizedException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

class TranslationTest {

  private static final String EXPIRED = "exception.auth.token-expired";

  private final ExceptionController advice = new ExceptionController();
  private final MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new Endpoints()).setControllerAdvice(advice).build();

  private JsonNode error(int status, String message, String language) throws Exception {
    var response =
        mvc.perform(
                get("/fail/" + status)
                    .param("message", message)
                    .header("Accept-Language", language)
                    .locale(Locale.forLanguageTag(language)))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).isEqualTo(status);
    return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }

  private String title(int status, String message, String language) throws Exception {
    return error(status, message, language).get("title").asText();
  }

  @Test
  void keysAreTranslatedToTheLanguageOfTheRequest() throws Exception {
    for (int status : new int[] {400, 404, 409}) {
      assertThat(title(status, EXPIRED, "en")).isEqualTo("The session has expired");
      assertThat(title(status, EXPIRED, "es-ES")).isEqualTo("La sesión ha caducado");
      assertThat(title(status, EXPIRED, "fr")).isEqualTo("The session has expired");
    }
  }

  @Test
  void unauthorizedAndForbiddenExplainThemselvesInTheDetail() throws Exception {
    for (int status : new int[] {401, 403}) {
      JsonNode error = error(status, EXPIRED, "es");
      assertThat(error.get("title").asText()).isEqualTo(status == 401 ? "Unauthorized" : "Forbidden");
      assertThat(error.get("detail").asText()).isEqualTo("La sesión ha caducado");
      assertThat(error(status, "written for the log", "es").toString()).doesNotContain("log");
    }
  }

  @Test
  void aPlainMessageStaysAsItIs() throws Exception {
    assertThat(title(400, "bad {0}", "es")).isEqualTo("bad value");
  }

  @Test
  void anUnknownKeyIsNeitherShownNorAnotherError() throws Exception {
    assertThat(title(404, "exception.none", "es")).isEqualTo("Not Found");
    assertThat(error(401, "exception.none", "es").toString()).doesNotContain("exception.none");
  }

  @Test
  void theApplicationsTextsComeFirst() throws Exception {
    StaticMessageSource texts = new StaticMessageSource();
    texts.addMessage(EXPIRED, Locale.ENGLISH, "Ours, {0}");
    texts.addMessage("exception.auth.token-invalid", Locale.ENGLISH, "broken {");
    advice.setMessageSource(texts);
    assertThat(title(400, EXPIRED, "en")).isEqualTo("Ours, value");
    assertThat(title(400, EXPIRED, "es")).isEqualTo("La sesión ha caducado");
    assertThat(title(400, "exception.auth.token-invalid", "en"))
        .isEqualTo("The session is not valid");
  }

  /** Like the applications': it has none of our keys, and answers the key instead of nothing. */
  @Test
  void aMessageSourceThatAnswersTheKeyIsNotBelieved() throws Exception {
    ResourceBundleMessageSource texts = new ResourceBundleMessageSource();
    texts.setBasename("i18n/none");
    texts.setUseCodeAsDefaultMessage(true);
    advice.setMessageSource(texts);
    assertThat(title(400, EXPIRED, "en")).isEqualTo("The session has expired");
    assertThat(title(400, "exception.none", "en")).isEqualTo("Bad Request");
  }

  /** Reads the code of every module, so that a new key cannot be left without its texts. */
  @Test
  void everyKeyThatTheLibraryThrowsHasBothTexts() throws IOException {
    TreeSet<String> keys = new TreeSet<>();
    Pattern key = Pattern.compile("\"(exception\\.[\\w.-]*\\w)\"");
    try (var files = Files.walk(Path.of(".."))) {
      for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        if (file.toString().replace('\\', '/').contains("/src/main/")) {
          key.matcher(Files.readString(file)).results().forEach(m -> keys.add(m.group(1)));
        }
      }
    }
    assertThat(keys).contains(EXPIRED, "exception.data.duplicate");
    String bundle = "dev/barrikeit/core/rest/errors";
    var english = ResourceBundle.getBundle(bundle, Locale.ROOT);
    var spanish = ResourceBundle.getBundle(bundle, Locale.of("es"));
    assertThat(english.keySet()).containsAll(keys);
    for (String k : keys) {
      assertThat(spanish.getString(k)).as(k).isNotEqualTo(english.getString(k));
    }
  }

  @RestController
  static class Endpoints {
    @GetMapping("/fail/{status}")
    void fail(@PathVariable("status") int status, @RequestParam("message") String message) {
      throw switch (status) {
        case 400 -> new BadRequestException(message, "value");
        case 401 -> new UnauthorizedException(message);
        case 403 -> new ForbiddenException(message);
        case 404 -> new NotFoundException(message, "value");
        default -> new ConflictException(message);
      };
    }
  }
}
