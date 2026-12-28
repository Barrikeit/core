package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.service.base.FilterBaseService;
import dev.barrikeit.core.service.filter.base.BaseFilter;
import dev.barrikeit.core.service.filter.base.BaseFilterBuilder;
import dev.barrikeit.core.service.filter.specification.base.SearchCriteria;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import dev.barrikeit.core.util.TimeUtil;
import jakarta.persistence.Entity;
import jakarta.persistence.OrderColumn;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Searches on the types of java.time other than LocalDate and OffsetDateTime. */
@SpringBootTest(classes = TestApp.class)
@Import({TimeSearchTest.AlarmMapper.class, TimeSearchTest.AlarmSearch.class})
class TimeSearchTest {

  private static final List<String> FIELDS = List.of("localAt", "zonedAt", "instantAt", "opensAt");
  private static final List<String> OPERATORS = List.of(":", "=", "!", ">", "<");

  @Autowired AlarmSearch search;
  @Autowired Alarms alarms;

  private ZoneId zone;

  @BeforeEach
  void data() {
    zone = TimeUtil.getZone();
    TimeUtil.setZone("UTC");
    alarms.deleteAll();
    for (int n : new int[] {3, 5, 7}) {
      Instant instant = Instant.parse("2000-01-0" + n + "T10:00:00Z");
      Alarm alarm = new Alarm();
      alarm.setName("n" + n);
      alarm.setLocalAt(LocalDateTime.of(2000, 1, n, 10, 0));
      alarm.setZonedAt(instant.atZone(ZoneId.of("Europe/Madrid")));
      alarm.setInstantAt(instant);
      alarm.setOpensAt(LocalTime.of(n, 30));
      alarms.save(alarm);
    }
  }

  @AfterEach
  void restore() {
    TimeUtil.setZone(zone);
  }

  private List<String> names(String text) {
    return search.search(PageRequest.of(0, 20, Sort.by("name")), text).getContent().stream()
        .map(alarm -> alarm.name)
        .toList();
  }

  private void compares(String field, String fifth) {
    assertThat(names(field + ":" + fifth)).as(field + fifth).containsExactly("n5");
    assertThat(names(field + "=" + fifth)).as(field + fifth).containsExactly("n5");
    assertThat(names(field + "!" + fifth)).as(field + fifth).containsExactly("n3", "n7");
    assertThat(names(field + ">" + fifth)).as(field + fifth).containsExactly("n5", "n7");
    assertThat(names(field + "<" + fifth)).as(field + fifth).containsExactly("n3", "n5");
  }

  @Test
  void allTheOperatorsWork() {
    for (String field : List.of("zonedAt", "instantAt")) {
      compares(field, "2000-01-05T10:00:00Z");
      compares(field, "2000-01-05T12:00:00+02:00");
    }
    compares("localAt", "2000-01-05T10:00:00");
    compares("localAt", "2000-01-05T10:00");
    compares("localAt", "2000-01-05T10:00:00+02:00"); // the time as it is written
    compares("opensAt", "05:30:00");
    compares("opensAt", "05:30");
  }

  @Test
  void aDateIsTheStartOfThatDay() {
    for (String field : List.of("localAt", "zonedAt", "instantAt")) {
      assertThat(names(field + "<2000-01-05")).as(field).containsExactly("n3");
      assertThat(names(field + ">2000-01-05")).as(field).containsExactly("n5", "n7");
    }
    TimeUtil.setZone("-11:00"); // where that day starts at 11:00 UTC
    assertThat(names("localAt<2000-01-05")).containsExactly("n3");
    assertThat(names("zonedAt<2000-01-05")).containsExactly("n3", "n5");
    assertThat(names("instantAt<2000-01-05")).containsExactly("n3", "n5");
  }

  @Test
  void whatIsNotADateOrATimeIsRefused() {
    for (String operator : OPERATORS) {
      for (String field : FIELDS) {
        isRefused(field + operator + "x");
        isRefused(field + operator + "2000-13-01");
      }
      isRefused("localAt" + operator + "05:30");
      isRefused("opensAt" + operator + "25:00");
      isRefused("opensAt" + operator + "2000-01-05");
      isRefused("zonedAt" + operator + "2000-01-05T10:00:00");
      isRefused("instantAt" + operator + "2000-01-05T10:00:00");
      isRefused("instantAt" + operator + "+999999999-12-31T23:59:59-18:00");
    }
  }

  private void isRefused(String text) {
    assertThatThrownBy(() -> names(text)).as(text).isInstanceOf(BadRequestException.class);
  }

  @Test
  void aBlankOneFindsNothing() {
    for (String field : FIELDS) {
      assertThat(names(field + "= ")).as(field).isEmpty();
      assertThat(names(field + "> ")).as(field).isEmpty();
    }
  }

  @Entity
  @Getter
  @Setter
  static class Alarm extends GenericEntity<Long> {
    private String name;
    private LocalDateTime localAt;
    private ZonedDateTime zonedAt;
    private Instant instantAt;
    private LocalTime opensAt;
  }

  interface Alarms extends GenericRepository<Alarm, Long> {}

  static class AlarmDto extends BaseDto {
    String name;
  }

  static class AlarmMapper implements BaseMapper<Alarm, AlarmDto> {
    @Override
    public AlarmDto toDto(Alarm source) {
      AlarmDto dto = new AlarmDto();
      dto.name = source.getName();
      return dto;
    }

    @Override
    public Alarm toEntity(AlarmDto source) {
      return new Alarm();
    }

    @Override
    public void updateEntity(AlarmDto source, Alarm target) {}
  }

  static class AlarmFilter extends BaseFilter {
    @OrderColumn String name;
    LocalDateTime localAt;
    ZonedDateTime zonedAt;
    Instant instantAt;
    LocalTime opensAt;
  }

  static class AlarmFilterBuilder extends BaseFilterBuilder<AlarmDto, AlarmFilter> {
    AlarmFilterBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public AlarmFilter customFilter(List<SearchCriteria> params) {
      return new AlarmFilter();
    }
  }

  static class AlarmSearch extends FilterBaseService<Alarm, Long, AlarmDto, AlarmFilter> {
    AlarmSearch(Alarms repository, AlarmMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public AlarmFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new AlarmFilterBuilder(page, search);
    }
  }
}
