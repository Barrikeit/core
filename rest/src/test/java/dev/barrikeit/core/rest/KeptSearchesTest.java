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
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Searches that found the right rows in 2.1.1, whoever gives the value: the client or the application. */
@SpringBootTest(
    classes = RestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:kept", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import({
  KeptSearchesTest.ShiftMapper.class,
  KeptSearchesTest.ShiftSearch.class,
  KeptSearchesTest.ShiftController.class
})
@ExtendWith(OutputCaptureExtension.class)
class KeptSearchesTest {

  @Autowired MockMvc mvc;
  @Autowired Shifts shifts;

  @BeforeEach
  void data() {
    shifts.deleteAll();
    for (int n : new int[] {3, 5, 7}) {
      Shift shift = new Shift();
      LocalDate day = LocalDate.of(2000, 1, n);
      shift.setName("n" + n);
      shift.setOpens(new Hour(LocalTime.of(n, 30)));
      shift.setOwnDay(new OwnDay(day));
      shift.setMoment(new Moment(day.atStartOfDay().atOffset(ZoneOffset.UTC)));
      shift.setPay(new Pay(n * 100L));
      shift.setSqlDay(day);
      shift.setSqlTime(day.atStartOfDay());
      shift.setOldDate(Date.from(Instant.parse("2000-01-0" + n + "T00:00:00Z")));
      shift.setOldTime(Timestamp.from(Instant.parse("2000-01-0" + n + "T00:00:00Z")));
      shift.setOldDay(java.sql.Date.valueOf(day));
      shift.setRatio((double) n);
      shift.setFragile("ok");
      shifts.save(shift);
    }
  }

  private int status(String search) throws Exception {
    return mvc.perform(get("/shifts").param("search", search)).andReturn().getResponse().getStatus();
  }

  private List<String> names(String search) throws Exception {
    var response =
        mvc.perform(get("/shifts").param("search", search).param("sort", "name"))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).as(search).isEqualTo(200);
    JsonNode page =
        new ObjectMapper().readTree(response.getContentAsString()).get("content").get("content");
    return StreamSupport.stream(page.spliterator(), false)
        .map(shift -> shift.get("name").asText())
        .toList();
  }

  @Test
  void anOwnClassStoredAsATimeOfDay() throws Exception {
    for (String half : List.of("05:30", "05:30:00", "5:30")) {
      assertThat(names("opens:" + half)).as(half).containsExactly("n5");
      assertThat(names("opens!" + half)).as(half).containsExactly("n3", "n7");
      assertThat(names("opens>" + half)).as(half).containsExactly("n5", "n7");
      assertThat(names("opens<" + half)).as(half).containsExactly("n3", "n5");
    }
  }

  @Test
  void anOwnClassStoredAsADateWithoutTheZeros() throws Exception {
    assertThat(names("ownDay:2000-1-5")).containsExactly("n5");
    assertThat(names("ownDay>2000-1-5")).containsExactly("n5", "n7");
  }

  @Test
  void anOwnClassStoredAsAMomentWithAShortZone() throws Exception {
    assertThat(names("moment:2000-01-05T01:00:00+01")).containsExactly("n5");
    assertThat(names("moment>2000-01-05 01:00:00+01")).containsExactly("n5", "n7");
  }

  /** The filter builder of the application replaces the text with the value of the attribute. */
  @Test
  void aValueThatTheApplicationHasAlreadyConverted() throws Exception {
    for (String field : List.of("pay", "sqlDay", "sqlTime", "oldDate")) {
      assertThat(names(field + ":typed")).as(field).containsExactly("n5");
      assertThat(names(field + "!typed")).as(field).containsExactly("n3", "n7");
    }
  }

  @Test
  void noTextIsAServerError() throws Exception {
    for (String field : List.of("oldDate", "oldTime", "oldDay", "ratio")) {
      for (String operator : List.of(":", "=", "!", ">", "<")) {
        for (String text : List.of("x", "NaN", "1e400", "2000-01-05", "2000-01-05T00:00:00Z")) {
          assertThat(status(field + operator + text)).as(field + operator + text).isIn(200, 400);
        }
      }
    }
  }

  @Test
  void aConverterThatBreaksIsALoggedServerError(CapturedOutput output) throws Exception {
    assertThat(status("fragile=boom")).isEqualTo(500);
    assertThat(output).contains("UnhandledException").contains("the converter is broken");
  }

  record Hour(LocalTime time) {}

  record OwnDay(LocalDate date) {}

  record Moment(OffsetDateTime time) {}

  /** Shown in units, stored in cents. */
  record Pay(long cents) {
    @Override
    public String toString() {
      return BigDecimal.valueOf(cents, 2).toPlainString();
    }
  }

  @Converter
  static class HourConverter implements AttributeConverter<Hour, LocalTime> {
    @Override
    public LocalTime convertToDatabaseColumn(Hour hour) {
      return hour == null ? null : hour.time();
    }

    @Override
    public Hour convertToEntityAttribute(LocalTime time) {
      return time == null ? null : new Hour(time);
    }
  }

  @Converter
  static class OwnDayConverter implements AttributeConverter<OwnDay, LocalDate> {
    @Override
    public LocalDate convertToDatabaseColumn(OwnDay day) {
      return day == null ? null : day.date();
    }

    @Override
    public OwnDay convertToEntityAttribute(LocalDate date) {
      return date == null ? null : new OwnDay(date);
    }
  }

  @Converter
  static class MomentConverter implements AttributeConverter<Moment, OffsetDateTime> {
    @Override
    public OffsetDateTime convertToDatabaseColumn(Moment moment) {
      return moment == null ? null : moment.time();
    }

    @Override
    public Moment convertToEntityAttribute(OffsetDateTime time) {
      return time == null ? null : new Moment(time);
    }
  }

  @Converter
  static class PayConverter implements AttributeConverter<Pay, Long> {
    @Override
    public Long convertToDatabaseColumn(Pay pay) {
      return pay == null ? null : pay.cents();
    }

    @Override
    public Pay convertToEntityAttribute(Long cents) {
      return cents == null ? null : new Pay(cents);
    }
  }

  @Converter
  static class SqlDayConverter implements AttributeConverter<LocalDate, java.sql.Date> {
    @Override
    public java.sql.Date convertToDatabaseColumn(LocalDate date) {
      return date == null ? null : java.sql.Date.valueOf(date);
    }

    @Override
    public LocalDate convertToEntityAttribute(java.sql.Date date) {
      return date == null ? null : date.toLocalDate();
    }
  }

  @Converter
  static class SqlTimeConverter implements AttributeConverter<LocalDateTime, Timestamp> {
    @Override
    public Timestamp convertToDatabaseColumn(LocalDateTime time) {
      return time == null ? null : Timestamp.valueOf(time);
    }

    @Override
    public LocalDateTime convertToEntityAttribute(Timestamp time) {
      return time == null ? null : time.toLocalDateTime();
    }
  }

  @Converter
  static class RatioConverter implements AttributeConverter<Double, BigDecimal> {
    @Override
    public BigDecimal convertToDatabaseColumn(Double ratio) {
      return ratio == null ? null : BigDecimal.valueOf(ratio);
    }

    @Override
    public Double convertToEntityAttribute(BigDecimal ratio) {
      return ratio == null ? null : ratio.doubleValue();
    }
  }

  @Converter
  static class FragileConverter implements AttributeConverter<String, String> {
    @Override
    public String convertToDatabaseColumn(String text) {
      if ("boom".equals(text)) {
        throw new IllegalStateException("the converter is broken");
      }
      return text;
    }

    @Override
    public String convertToEntityAttribute(String text) {
      return text;
    }
  }

  @Entity
  @Getter
  @Setter
  static class Shift extends GenericEntity<UUID> {
    private String name;

    @Convert(converter = HourConverter.class)
    private Hour opens;

    @Convert(converter = OwnDayConverter.class)
    private OwnDay ownDay;

    @Convert(converter = MomentConverter.class)
    private Moment moment;

    @Convert(converter = PayConverter.class)
    private Pay pay;

    @Convert(converter = SqlDayConverter.class)
    private LocalDate sqlDay;

    @Convert(converter = SqlTimeConverter.class)
    private LocalDateTime sqlTime;

    private Date oldDate;
    private Timestamp oldTime;
    private java.sql.Date oldDay;

    @Convert(converter = RatioConverter.class)
    private Double ratio;

    @Convert(converter = FragileConverter.class)
    private String fragile;
  }

  interface Shifts extends GenericRepository<Shift, UUID> {}

  @Getter
  @Setter
  static class ShiftDto extends BaseDto {
    private String name;
  }

  static class ShiftMapper implements BaseMapper<Shift, ShiftDto> {
    @Override
    public ShiftDto toDto(Shift source) {
      ShiftDto dto = new ShiftDto();
      dto.setName(source.getName());
      return dto;
    }

    @Override
    public Shift toEntity(ShiftDto source) {
      return new Shift();
    }

    @Override
    public void updateEntity(ShiftDto source, Shift target) {}
  }

  static class ShiftFilter extends BaseFilter {
    @OrderColumn String name;
    Hour opens;
    OwnDay ownDay;
    Moment moment;
    Pay pay;
    LocalDate sqlDay;
    LocalDateTime sqlTime;
    Date oldDate;
    Timestamp oldTime;
    java.sql.Date oldDay;
    Double ratio;
    String fragile;
  }

  static class ShiftFilterBuilder extends BaseFilterBuilder<ShiftDto, ShiftFilter> {
    ShiftFilterBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public ShiftFilter customFilter(List<SearchCriteria> params) {
      params.stream()
          .filter(param -> "typed".equals(param.getValue()))
          .forEach(
              param ->
                  param.setValue(
                      switch (param.getKey()) {
                        case "pay" -> new Pay(500);
                        case "sqlDay" -> LocalDate.of(2000, 1, 5);
                        case "sqlTime" -> LocalDate.of(2000, 1, 5).atStartOfDay();
                        default -> Date.from(Instant.parse("2000-01-05T00:00:00Z"));
                      }));
      return new ShiftFilter();
    }
  }

  static class ShiftSearch extends FilterBaseService<Shift, UUID, ShiftDto, ShiftFilter> {
    ShiftSearch(Shifts repository, ShiftMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public ShiftFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new ShiftFilterBuilder(page, search);
    }
  }

  @RestController
  @RequestMapping("/shifts")
  static class ShiftController extends FilterBaseController<Shift, UUID, ShiftDto, ShiftFilter> {
    ShiftController(ShiftSearch service) {
      super(service);
    }
  }
}
