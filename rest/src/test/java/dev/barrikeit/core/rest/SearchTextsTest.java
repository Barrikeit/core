package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.barrikeit.core.rest.RestApp.Item;
import dev.barrikeit.core.rest.RestApp.ItemDto;
import dev.barrikeit.core.rest.base.FilterBaseController;
import dev.barrikeit.core.service.base.FilterBaseService;
import dev.barrikeit.core.service.filter.base.BaseFilter;
import dev.barrikeit.core.service.filter.base.BaseFilterBuilder;
import dev.barrikeit.core.service.filter.specification.base.SearchCriteria;
import dev.barrikeit.core.util.validation.SearchParams;
import jakarta.persistence.OrderColumn;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(
    classes = RestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:texts", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import({SearchTextsTest.ItemSearch.class, SearchTextsTest.SearchController.class})
class SearchTextsTest {

  @Autowired MockMvc mvc;
  @Autowired RestApp.Items items;
  @Autowired Validator validator;

  private Locale serverLanguage;

  /** Nobody must get Spanish because the server is Spanish. */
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

  private JsonNode send(int status, MockHttpServletRequestBuilder request, String language)
      throws Exception {
    var response =
        mvc.perform(request.locale(Locale.forLanguageTag(language))).andReturn().getResponse();
    assertThat(response.getStatus()).isEqualTo(status);
    return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }

  private void isRefused(String parameter, String value, String english, String spanish)
      throws Exception {
    for (String language : new String[] {"en", "es-ES", "fr"}) {
      JsonNode error = send(400, get("/search").param(parameter, value), language);
      assertThat(error.get("title").asText())
          .as(language)
          .isEqualTo(language.startsWith("es") ? spanish : english);
    }
  }

  @Test
  void searchErrorsNameWhatIsWrongInTheLanguageOfTheRequest() throws Exception {
    String english = "%s is not a valid search filter";
    String spanish = "%s no es un filtro de búsqueda válido";
    isRefused("search", "none:x", english.formatted("none"), spanish.formatted("none"));
    isRefused("search", "parent=x", english.formatted("parent"), spanish.formatted("parent"));
    isRefused(
        "sort", "code", "code is not a valid sort field", "code no es un criterio de ordenación válido");
    isRefused(
        "operator",
        "?",
        "? is not a valid search operator",
        "? no es un operador de búsqueda válido");
  }

  @Test
  void deletingAnswersInTheLanguageOfTheRequest() throws Exception {
    for (String language : new String[] {"en", "es", "fr"}) {
      Item item = new Item();
      item.setName("one");
      long id = items.save(item).getId();
      assertThat(send(200, delete("/items/id/" + id), language).get("message").asText())
          .isEqualTo(language.equals("es") ? "Eliminado con éxito" : "Deleted successfully");
    }
  }

  @Test
  void theSearchConstraintIsTranslatedUnlessItHasItsOwnMessage() {
    record Search(@SearchParams String core, @SearchParams(message = "ours") String own) {}
    for (String language : new String[] {"en", "es", "fr"}) {
      LocaleContextHolder.setLocale(Locale.of(language));
      assertThat(validator.validate(new Search("wrong", "wrong")))
          .extracting(v -> v.getPropertyPath() + ": " + v.getMessage())
          .containsExactlyInAnyOrder(
              language.equals("es")
                  ? "core: La búsqueda no tiene el formato correcto"
                  : "core: The search does not have the correct format",
              "own: ours");
    }
    assertThat(validator.validate(new Search("name:x", null))).isEmpty();
  }

  static class ItemFilter extends BaseFilter {
    @OrderColumn Long id;
    Item parent;
  }

  static class ItemFilterBuilder extends BaseFilterBuilder<ItemDto, ItemFilter> {
    ItemFilterBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public ItemFilter customFilter(List<SearchCriteria> params) {
      return new ItemFilter();
    }
  }

  static class ItemSearch extends FilterBaseService<Item, Long, ItemDto, ItemFilter> {
    ItemSearch(RestApp.Items repository, RestApp.ItemMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public ItemFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new ItemFilterBuilder(page, search);
    }
  }

  @RestController
  @RequestMapping("/search")
  static class SearchController extends FilterBaseController<Item, Long, ItemDto, ItemFilter> {
    SearchController(ItemSearch service) {
      super(service);
    }

    /** The searches of a URL only contain valid operators: the others come from code. */
    @GetMapping(params = "operator")
    void operator(Pageable page, @RequestParam("operator") String operator) {
      new ItemFilterBuilder(page, "").with("id", operator, "1");
    }
  }
}
