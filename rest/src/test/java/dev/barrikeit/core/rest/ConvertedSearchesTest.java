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
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.Entity;
import jakarta.persistence.OrderColumn;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.SortDefault;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Dates that an application stores its own way: {@code >} and {@code <} worked on them in 2.1.1. */
@SpringBootTest(
    classes = RestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:converted", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import({
  ConvertedSearchesTest.BillMapper.class,
  ConvertedSearchesTest.BillSearch.class,
  ConvertedSearchesTest.BillController.class,
  ConvertedSearchesTest.WrongDefaultController.class
})
class ConvertedSearchesTest {

  @Autowired MockMvc mvc;
  @Autowired Bills bills;

  @BeforeEach
  void data() {
    bills.deleteAll();
    for (int day : new int[] {3, 5, 7}) {
      Bill bill = new Bill();
      bill.setName("day" + day);
      LocalDate date = LocalDate.of(2000, 1, day);
      bill.setIsoText(date);
      bill.setPlainText(date);
      bill.setNumber(date);
      bill.setSeenText(date.atStartOfDay().atOffset(ZoneOffset.UTC));
      bill.setSeenNumber(date.atStartOfDay().atOffset(ZoneOffset.UTC));
      bills.save(bill);
    }
  }

  private List<String> names(String search) throws Exception {
    var response =
        mvc.perform(get("/bills").param("search", search).param("sort", "name"))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).as(search).isEqualTo(200);
    JsonNode page =
        new ObjectMapper().readTree(response.getContentAsString()).get("content").get("content");
    return StreamSupport.stream(page.spliterator(), false)
        .map(bill -> bill.get("name").asText())
        .toList();
  }

  private void compares(String field) throws Exception {
    for (String fifth : List.of("2000-01-05T00:00:00Z", "2000-01-05T02:00:00+02:00")) {
      assertThat(names(field + ">" + fifth)).as(field).containsExactly("day5", "day7");
      assertThat(names(field + "<" + fifth)).as(field).containsExactly("day3", "day5");
      assertThat(names(field + "=" + fifth)).as(field).containsExactly("day5");
    }
  }

  @Test
  void aDateStoredAsIsoText() throws Exception {
    compares("isoText");
    assertThat(names("isoText>2000-01-05T10:00:00Z")).containsExactly("day5", "day7");
  }

  @Test
  void aDateStoredAsTextWithoutDashes() throws Exception {
    compares("plainText");
    assertThat(names("plainText>2000-01-05")).containsExactly("day5", "day7");
    assertThat(names("plainText<2000-01-05")).containsExactly("day3", "day5");
  }

  @Test
  void aDateStoredAsANumber() throws Exception {
    compares("number");
    assertThat(names("number>2000-01-05")).containsExactly("day5", "day7");
    assertThat(names("number<2000-01-05")).containsExactly("day3", "day5");
  }

  @Test
  void aMomentStoredAsText() throws Exception {
    compares("seenText");
  }

  @Test
  void aMomentStoredAsANumber() throws Exception {
    compares("seenNumber");
  }

  @Test
  void aWrongDateIsRefusedHoweverItIsStored() throws Exception {
    for (String field : List.of("isoText", "plainText", "number", "seenText", "seenNumber")) {
      for (String operator : List.of(">", "<", "=")) {
        String search = field + operator + "x";
        assertThat(
                mvc.perform(get("/bills").param("search", search))
                    .andReturn()
                    .getResponse()
                    .getStatus())
            .as(search)
            .isEqualTo(400);
      }
    }
  }

  @Test
  void aWrongDefaultSortOfTheApplicationIsStillAServerError() throws Exception {
    assertThat(mvc.perform(get("/wrong-default")).andReturn().getResponse().getStatus())
        .isEqualTo(500);
  }

  @Converter
  static class PlainDate implements AttributeConverter<LocalDate, String> {
    @Override
    public String convertToDatabaseColumn(LocalDate date) {
      return date == null ? null : date.format(DateTimeFormatter.BASIC_ISO_DATE);
    }

    @Override
    public LocalDate convertToEntityAttribute(String text) {
      return text == null ? null : LocalDate.parse(text, DateTimeFormatter.BASIC_ISO_DATE);
    }
  }

  @Converter
  static class IsoDate implements AttributeConverter<LocalDate, String> {
    @Override
    public String convertToDatabaseColumn(LocalDate date) {
      return date == null ? null : date.toString();
    }

    @Override
    public LocalDate convertToEntityAttribute(String text) {
      return text == null ? null : LocalDate.parse(text);
    }
  }

  @Converter
  static class DayNumber implements AttributeConverter<LocalDate, Long> {
    @Override
    public Long convertToDatabaseColumn(LocalDate date) {
      return date == null ? null : date.toEpochDay();
    }

    @Override
    public LocalDate convertToEntityAttribute(Long day) {
      return day == null ? null : LocalDate.ofEpochDay(day);
    }
  }

  @Converter
  static class MomentText implements AttributeConverter<OffsetDateTime, String> {
    @Override
    public String convertToDatabaseColumn(OffsetDateTime time) {
      return time == null ? null : time.toInstant().toString();
    }

    @Override
    public OffsetDateTime convertToEntityAttribute(String text) {
      return text == null ? null : OffsetDateTime.parse(text);
    }
  }

  @Converter
  static class MomentNumber implements AttributeConverter<OffsetDateTime, Long> {
    @Override
    public Long convertToDatabaseColumn(OffsetDateTime time) {
      return time == null ? null : time.toInstant().toEpochMilli();
    }

    @Override
    public OffsetDateTime convertToEntityAttribute(Long millis) {
      return millis == null ? null : Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC);
    }
  }

  @Entity
  @Getter
  @Setter
  static class Bill extends GenericEntity<UUID> {
    private String name;

    @Convert(converter = IsoDate.class)
    private LocalDate isoText;

    @Convert(converter = PlainDate.class)
    private LocalDate plainText;

    @Convert(converter = DayNumber.class)
    private LocalDate number;

    @Convert(converter = MomentText.class)
    private OffsetDateTime seenText;

    @Convert(converter = MomentNumber.class)
    private OffsetDateTime seenNumber;
  }

  interface Bills extends GenericRepository<Bill, UUID> {}

  @Getter
  @Setter
  static class BillDto extends BaseDto {
    private String name;
  }

  static class BillMapper implements BaseMapper<Bill, BillDto> {
    @Override
    public BillDto toDto(Bill source) {
      BillDto dto = new BillDto();
      dto.setName(source.getName());
      return dto;
    }

    @Override
    public Bill toEntity(BillDto source) {
      return new Bill();
    }

    @Override
    public void updateEntity(BillDto source, Bill target) {}
  }

  static class BillFilter extends BaseFilter {
    @OrderColumn String name;
    LocalDate isoText;
    LocalDate plainText;
    LocalDate number;
    OffsetDateTime seenText;
    OffsetDateTime seenNumber;
  }

  static class BillFilterBuilder extends BaseFilterBuilder<BillDto, BillFilter> {
    BillFilterBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public BillFilter customFilter(List<SearchCriteria> params) {
      return new BillFilter();
    }
  }

  static class BillSearch extends FilterBaseService<Bill, UUID, BillDto, BillFilter> {
    BillSearch(Bills repository, BillMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public BillFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new BillFilterBuilder(page, search);
    }
  }

  @RestController
  @RequestMapping("/bills")
  static class BillController extends FilterBaseController<Bill, UUID, BillDto, BillFilter> {
    BillController(BillSearch service) {
      super(service);
    }
  }

  @RestController
  static class WrongDefaultController {
    @GetMapping("/wrong-default")
    String wrongDefault(@SortDefault(sort = "") Sort sort) {
      return sort.toString();
    }
  }
}
