package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.rest.base.FilterBaseController;
import dev.barrikeit.core.service.base.FilterBaseService;
import dev.barrikeit.core.service.filter.base.BaseFilter;
import dev.barrikeit.core.service.filter.base.BaseFilterBuilder;
import dev.barrikeit.core.service.filter.specification.base.SearchCriteria;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.StreamSupport;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Whatever a client types in a search, a sort or a page, the answer is never a 500. */
@SpringBootTest(
    classes = RestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:odd", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import({
  OddSearchesTest.ThingMapper.class,
  OddSearchesTest.ThingSearch.class,
  OddSearchesTest.ThingController.class,
  OddSearchesTest.BrokenController.class
})
class OddSearchesTest {

  private static final List<String> OPERATORS = List.of(":", "=", "!", ">", "<");

  @Autowired MockMvc mvc;
  @Autowired Things things;

  private String anaId;

  @BeforeEach
  void data() {
    things.deleteAll();
    anaId = thing("Ana", 5).toString();
    thing("Luis", 10);
  }

  private UUID thing(String name, int number) {
    Thing thing = new Thing();
    thing.setName(name);
    thing.setAge(number);
    thing.setPrice(new BigDecimal(number + ".50"));
    thing.setActive(number == 5);
    thing.setLevel(number == 5 ? Level.LOW : Level.HIGH);
    thing.setNamed(thing.getLevel());
    thing.setKey(new UUID(0, number));
    thing.setCents(new Cents(number * 100L));
    thing.setDay(new Day(LocalDate.of(2000, 1, number)));
    thing.setBorn(LocalDate.of(2000, 1, number));
    thing.setCodes(List.of(number));
    thing.setLabels(number == 5 ? List.of("red") : List.of("5", "7"));
    thing.setDetails(Map.of("number", number));
    thing.setPlace(new Place());
    thing.getPlace().setStreet(number == 5 ? "red" : "blue");
    thing.setSeen(OffsetDateTime.parse("2000-01-01T10:00:00Z").plusDays(number - 1));
    return things.save(thing).getId();
  }

  private JsonNode send(int status, MockHttpServletRequestBuilder request, String language)
      throws Exception {
    var response =
        mvc.perform(request.locale(Locale.of(language))).andReturn().getResponse();
    assertThat(response.getStatus()).isEqualTo(status);
    return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }

  private List<String> names(String search) throws Exception {
    JsonNode page =
        send(200, get("/things").param("search", search).param("sort", "name"), "en")
            .get("content")
            .get("content");
    return StreamSupport.stream(page.spliterator(), false)
        .map(thing -> thing.get("name").asText())
        .toList();
  }

  private void isRefused(MockHttpServletRequestBuilder request, String english, String spanish)
      throws Exception {
    assertThat(send(400, request, "en").get("title").asText()).isEqualTo(english);
    assertThat(send(400, request, "es").get("title").asText()).isEqualTo(spanish);
  }

  private void isWrongFilter(String search, String field) throws Exception {
    isRefused(
        get("/things").param("search", search),
        field + " is not a valid search filter",
        field + " no es un filtro de búsqueda válido");
  }

  @Test
  void unpagedOnlyAcceptsYesOrNo() throws Exception {
    isWrongFilter("unpaged:zz", "unpaged");
    isWrongFilter("name:a;unpaged!2", "unpaged");
    assertThat(names("unpaged:true")).containsExactly("Ana", "Luis");
  }

  @Test
  void aPageWhosePositionDoesNotFitIsRefused() throws Exception {
    isRefused(
        get("/things").param("page", "2147483647").param("size", "2000"),
        "The page number is too high",
        "El número de página es demasiado alto");
    send(400, get("/things").param("page", "107374183"), "en");
    // Only past the end: the last position that fits
    JsonNode empty = send(200, get("/things").param("page", "107374182"), "en");
    assertThat(empty.get("content").get("content")).isEmpty();
    // An unpaged search ignores the page
    send(200, get("/things").param("page", "2147483647").param("search", "unpaged:true"), "en");
  }

  @Test
  void aSortThatSpringCannotDecodeIsNamed() throws Exception {
    for (String sort : List.of("%s%d", "%", "100%", "name%")) {
      isRefused(
          get("/things").param("search", "name:100%").param("sort", sort + ",desc"),
          sort + " is not a valid sort field",
          sort + " no es un criterio de ordenación válido");
    }
    send(400, get("/things").param("sort", "name", "%s"), "en");
  }

  @Test
  void theSameExceptionFromAnApplicationIsStillAServerError() throws Exception {
    send(500, get("/broken").param("sort", "%s"), "en");
  }

  @Test
  void valuesOfTheWrongTypeAreRefusedWithAllTheOperators() throws Exception {
    for (String field :
        List.of(
            "id", "age", "price", "active", "level", "named", "key", "born", "seen", "tags",
            "spot", "parent")) {
      for (String operator : OPERATORS) {
        isWrongFilter(field + operator + "x", field);
      }
    }
    for (String wrong : List.of("age:99999999999", "age>5.0", "price=1e999999999", "price:1e999999999")) {
      isWrongFilter(wrong, wrong.split("[:>=]")[0]);
    }
    assertThat(names("price:1e400")).isEmpty();
    assertThat(names("born= ")).isEmpty();
    assertThat(names("born> ")).isEmpty();
  }

  @Test
  void valuesOfTheRightTypeWorkWithAllTheOperators() throws Exception {
    for (String five :
        List.of(
            "age %s 5",
            "price %s 5.5",
            "key %s 00000000-0000-0000-0000-000000000005",
            "born %s 2000-01-05",
            "seen %s 2000-01-05T10:00:00Z")) {
      String search = five.replace(" ", "");
      assertThat(names(search.formatted(":"))).as(five).containsExactly("Ana");
      assertThat(names(search.formatted("="))).as(five).containsExactly("Ana");
      assertThat(names(search.formatted("!"))).as(five).containsExactly("Luis");
      assertThat(names(search.formatted(">"))).as(five).containsExactly("Ana", "Luis");
      assertThat(names(search.formatted("<"))).as(five).containsExactly("Ana");
    }
    assertThat(names("id=" + anaId)).containsExactly("Ana");
    assertThat(names("id:" + anaId)).containsExactly("Ana");
    assertThat(names("id!" + anaId)).containsExactly("Luis");
    assertThat(names("active:true")).containsExactly("Ana");
    assertThat(names("level!LOW")).containsExactly("Luis");
    assertThat(names("named:HIGH")).containsExactly("Luis");
  }

  /** In 2.1.1, H2 read the text of the search as what each column holds. */
  @Test
  void whatAnApplicationStoresItsOwnWayIsStillFound() throws Exception {
    assertThat(names("cents:500")).containsExactly("Ana");
    assertThat(names("cents:500.0")).containsExactly("Ana");
    assertThat(names("cents:5e2")).containsExactly("Ana");
    assertThat(names("cents:500.5")).isEmpty();
    assertThat(names("cents>500.5")).containsExactly("Luis");
    assertThat(names("cents<99999999999999999999")).containsExactly("Ana", "Luis");
    assertThat(names("day:2000-01-05")).containsExactly("Ana");
    assertThat(names("day>20000105")).containsExactly("Ana", "Luis");
    assertThat(names("day<2000-01-05")).containsExactly("Ana");
    assertThat(names("cents<1e100000")).containsExactly("Ana", "Luis");
    isWrongFilter("cents=x", "cents");
  }

  /** Whatever it holds, a JSON column is compared with the text as it comes. */
  @Test
  void whatIsStoredAsJsonIsSearchedAsIn211() throws Exception {
    for (String field : List.of("codes", "details")) {
      assertThat(names(field + ":5")).as(field).isEmpty();
      assertThat(names(field + "!5")).as(field).containsExactly("Ana", "Luis");
      assertThat(names(field + ">5")).as(field).containsExactly("Ana", "Luis");
      assertThat(names(field + "<5")).as(field).isEmpty();
    }
  }

  @Test
  void aListOfTextsStoredAsJsonIsOnlyFoundWhole() throws Exception {
    assertThat(names("labels=red")).containsExactly("Ana");
    assertThat(names("labels=5,7")).containsExactly("Luis");
    assertThat(names("labels:5,7")).isEmpty();
    assertThat(names("labels!5,7")).containsExactly("Ana", "Luis");
  }

  /** As in 2.1.1: its only column is compared, except with {@code =}. */
  @Test
  void anEmbeddedObjectWithASingleColumnIsSearchedByIt() throws Exception {
    assertThat(names("place:red")).containsExactly("Ana");
    assertThat(names("place!red")).containsExactly("Luis");
    assertThat(names("place>m")).containsExactly("Ana");
    assertThat(names("place<m")).containsExactly("Luis");
    assertThat(names("place:x")).isEmpty();
    isWrongFilter("place=red", "place");
  }

  @Test
  void aNullCharacterIsRefusedInAnyFilter() throws Exception {
    for (String operator : OPERATORS) {
      isWrongFilter("name" + operator + "a\0b", "name");
    }
    isWrongFilter("own:\0", "own"); // the application has its own specification for it
  }

  @Test
  void aSearchCanHaveManyConditions() throws Exception {
    assertThat(names("name:a;age:5;".repeat(5000))).containsExactly("Ana");
  }

  @Test
  void aMalformedSearchSaysSoInTheLanguageOfTheRequest() throws Exception {
    assertThat(send(400, get("/things").param("search", "name"), "en").get("detail").asText())
        .isEqualTo("The search does not have the correct format");
    assertThat(send(400, get("/things").param("search", "name"), "es").get("detail").asText())
        .isEqualTo("La búsqueda no tiene el formato correcto");
  }

  enum Level {
    LOW,
    HIGH
  }

  record Cents(long amount) {}

  record Day(LocalDate date) {}

  @Converter
  static class CentsConverter implements AttributeConverter<Cents, Long> {
    @Override
    public Long convertToDatabaseColumn(Cents cents) {
      return cents == null ? null : cents.amount();
    }

    @Override
    public Cents convertToEntityAttribute(Long amount) {
      return amount == null ? null : new Cents(amount);
    }
  }

  @Converter
  static class DayConverter implements AttributeConverter<Day, LocalDate> {
    @Override
    public LocalDate convertToDatabaseColumn(Day day) {
      return day == null ? null : day.date();
    }

    @Override
    public Day convertToEntityAttribute(LocalDate date) {
      return date == null ? null : new Day(date);
    }
  }

  @Embeddable
  @Getter
  @Setter
  static class Place {
    private String street;
  }

  @Embeddable
  @Getter
  @Setter
  static class Spot {
    private String shelf;
    private Integer slot;
  }

  @Entity
  @Getter
  @Setter
  static class Thing extends GenericEntity<UUID> {
    private String name;
    private Integer age;
    private BigDecimal price;
    private Boolean active;
    private Level level;

    @Enumerated(EnumType.STRING)
    private Level named;

    @Column(name = "thing_key")
    private UUID key;

    @Convert(converter = CentsConverter.class)
    private Cents cents;

    @Column(name = "thing_day")
    @Convert(converter = DayConverter.class)
    private Day day;

    private LocalDate born;
    private OffsetDateTime seen;

    @JdbcTypeCode(SqlTypes.JSON)
    private List<Integer> codes;

    @JdbcTypeCode(SqlTypes.JSON)
    private List<String> labels;

    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, Integer> details;

    @ElementCollection private Set<String> tags;
    @Embedded private Place place;
    @Embedded private Spot spot;
    @ManyToOne private Thing parent;
  }

  interface Things extends GenericRepository<Thing, UUID> {}

  @Getter
  @Setter
  static class ThingDto extends BaseDto {
    private String name;
  }

  static class ThingMapper implements BaseMapper<Thing, ThingDto> {
    @Override
    public ThingDto toDto(Thing source) {
      ThingDto dto = new ThingDto();
      dto.setName(source.getName());
      return dto;
    }

    @Override
    public Thing toEntity(ThingDto source) {
      return new Thing();
    }

    @Override
    public void updateEntity(ThingDto source, Thing target) {}
  }

  static class ThingFilter extends BaseFilter {
    @OrderColumn String name;
    UUID id;
    Integer age;
    BigDecimal price;
    Boolean active;
    Level level;
    Level named;
    UUID key;
    Cents cents;
    Day day;
    LocalDate born;
    OffsetDateTime seen;
    String codes;
    String labels;
    String details;
    String tags;
    String place;
    String spot;
    String parent;
    String own;
  }

  static class ThingFilterBuilder extends BaseFilterBuilder<ThingDto, ThingFilter> {
    ThingFilterBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public ThingFilter customFilter(List<SearchCriteria> params) {
      return new ThingFilter();
    }
  }

  static class ThingSearch extends FilterBaseService<Thing, UUID, ThingDto, ThingFilter> {
    ThingSearch(Things repository, ThingMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public ThingFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new ThingFilterBuilder(page, search);
    }
  }

  @RestController
  @RequestMapping("/things")
  static class ThingController extends FilterBaseController<Thing, UUID, ThingDto, ThingFilter> {
    ThingController(ThingSearch service) {
      super(service);
    }
  }

  @RestController
  static class BrokenController {
    @GetMapping("/broken")
    void broken() {
      throw new IllegalArgumentException("Invalid encoded sequence \"%s\"");
    }
  }
}
