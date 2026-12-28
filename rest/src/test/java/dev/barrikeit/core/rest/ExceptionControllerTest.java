package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.barrikeit.core.exception.ValidationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class ExceptionControllerTest {

  private final MockMvc mvc = with(new ExceptionController());

  private static MockMvc with(Object advice) {
    return MockMvcBuilders.standaloneSetup(new Endpoints()).setControllerAdvice(advice).build();
  }

  @Test
  void clientErrorsKeepTheirStatus() throws Exception {
    mvc.perform(post("/number?n=1")).andExpect(status().isMethodNotAllowed());
    mvc.perform(get("/number")).andExpect(status().isBadRequest());
    mvc.perform(get("/number?n=typed"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.type").value("urn:error:bad-request"));
    mvc.perform(get("/validation")).andExpect(status().isBadRequest());
    mvc.perform(get("/constraint")).andExpect(status().isBadRequest());
    mvc.perform(get("/teapot")).andExpect(status().isIAmATeapot());
  }

  /** The names that they had before Spring 7. */
  @Test
  void clientErrorsKeepTheirTexts() throws Exception {
    mvc.perform(get("/status?code=413"))
        .andExpect(status().is(413))
        .andExpect(jsonPath("$.type").value("urn:error:payload-too-large"))
        .andExpect(jsonPath("$.title").value("Payload Too Large"));
    mvc.perform(get("/status?code=422"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.type").value("urn:error:unprocessable-entity"))
        .andExpect(jsonPath("$.title").value("Unprocessable Entity"));
    mvc.perform(get("/status?code=499"))
        .andExpect(status().is(499))
        .andExpect(jsonPath("$.type").value("about:blank"));
  }

  @Test
  void serverErrorsAreStillServerErrors() throws Exception {
    mvc.perform(get("/crash")).andExpect(status().isInternalServerError());
    mvc.perform(get("/unavailable")).andExpect(status().isInternalServerError());
  }

  @Test
  void anUnconvertibleFieldIsNotQuoted() throws Exception {
    String body =
        mvc.perform(get("/form?n=typed"))
            .andExpect(status().isBadRequest())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(body).contains("\"n\"").doesNotContain("typed", "rejected");
  }

  /** The exceptions that existing applications map in a subclass; Spring rejects duplicates. */
  @Test
  void anApplicationCanExtendItAndMapItsOwnExceptions() throws Exception {
    MockMvc extended = with(new Extended());
    extended.perform(get("/teapot")).andExpect(status().isConflict());
    extended.perform(post("/number")).andExpect(status().isMethodNotAllowed());
  }

  @Order(Ordered.HIGHEST_PRECEDENCE)
  @RestControllerAdvice
  static class Extended extends ExceptionController {
    @ExceptionHandler({
      ErrorResponseException.class,
      ConstraintViolationException.class,
      HttpMessageNotReadableException.class,
      NoResourceFoundException.class
    })
    ProblemDetail own(Exception ex, HttpServletRequest req) {
      return ProblemDetail.forStatus(HttpStatus.CONFLICT);
    }
  }

  static class Form {
    private int n;

    public int getN() {
      return n;
    }

    public void setN(int n) {
      this.n = n;
    }
  }

  @RestController
  static class Endpoints {
    @GetMapping("/number")
    int number(@RequestParam("n") int n) {
      return n;
    }

    @GetMapping("/form")
    int form(@ModelAttribute("form") Form form) {
      return form.getN();
    }

    @GetMapping("/validation")
    void validation() {
      throw new ValidationException("bad %s", "x");
    }

    @GetMapping("/constraint")
    void constraint() {
      throw new ConstraintViolationException("bad", Set.of());
    }

    @GetMapping("/teapot")
    void teapot() {
      throw new ErrorResponseException(HttpStatus.I_AM_A_TEAPOT);
    }

    @GetMapping("/status")
    void status(@RequestParam("code") int code) {
      throw new ErrorResponseException(HttpStatusCode.valueOf(code));
    }

    @GetMapping("/unavailable")
    void unavailable() {
      throw new ErrorResponseException(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @GetMapping("/crash")
    void crash() {
      throw new IllegalStateException("crash");
    }
  }
}
