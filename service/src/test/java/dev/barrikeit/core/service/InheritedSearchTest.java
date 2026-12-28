package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.service.TestApp.Person;
import dev.barrikeit.core.service.TestApp.PersonDto;
import dev.barrikeit.core.service.TestApp.PersonFilter;
import dev.barrikeit.core.service.TestApp.PersonFilterBuilder;
import dev.barrikeit.core.service.base.FilterBaseService;
import dev.barrikeit.core.service.filter.base.BaseFilter;
import dev.barrikeit.core.service.filter.base.BaseFilterBuilder;
import dev.barrikeit.core.service.filter.specification.base.SearchCriteria;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Search services and filter builders that extend others, instead of the ones of core. */
@SpringBootTest(classes = TestApp.class)
@Import({InheritedSearchTest.Inherited.class, InheritedSearchTest.Reordered.class})
class InheritedSearchTest {

  @Autowired Inherited inherited;
  @Autowired Reordered reordered;
  @Autowired TestApp.People people;

  @BeforeEach
  void data() {
    people.deleteAll();
    for (String name : List.of("Ana", "Mariana", "Luis")) {
      Person person = new Person();
      person.setName(name);
      people.save(person);
    }
  }

  private static void searchesAndSorts(
      FilterBaseService<Person, Long, PersonDto, PersonFilter> service) {
    assertThat(AopUtils.isAopProxy(service)).isTrue();
    PageRequest page = PageRequest.of(0, 5, Sort.by(Sort.Direction.DESC, "name"));
    assertThat(service.search(page, "name:ana").getContent())
        .extracting(p -> p.name)
        .containsExactly("Mariana", "Ana");
    assertThatThrownBy(() -> service.search(page, "none:x"))
        .isInstanceOf(BadRequestException.class);
    assertThatThrownBy(() -> service.search(PageRequest.of(0, 5, Sort.by("active")), ""))
        .isInstanceOf(BadRequestException.class);
  }

  @Test
  void aServiceThatExtendsAnother() {
    searchesAndSorts(inherited);
  }

  @Test
  void aServiceWhoseParentDeclaresOtherTypeParameters() {
    searchesAndSorts(reordered);
  }

  static class Inherited extends TestApp.PersonSearch {
    Inherited(TestApp.People repository, TestApp.PersonMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public PersonFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new InheritedBuilder(page, search);
    }
  }

  static class InheritedBuilder extends PersonFilterBuilder {
    InheritedBuilder(Pageable page, String search) {
      super(page, search);
    }
  }

  abstract static class Middle<X, D extends BaseDto> // X would be taken for the entity
      extends FilterBaseService<Person, Long, D, PersonFilter> {
    Middle(TestApp.People repository, BaseMapper<Person, D> mapper) {
      super(repository, mapper);
    }
  }

  static class Reordered extends Middle<String, PersonDto> {
    Reordered(TestApp.People repository, TestApp.PersonMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public ReorderedBuilder instanceFilterBuilder(Pageable page, String search) {
      return new ReorderedBuilder(page, search);
    }
  }

  abstract static class MiddleBuilder<F extends BaseFilter, X>
      extends BaseFilterBuilder<PersonDto, F> {
    MiddleBuilder(Pageable page, String search) {
      super(page, search);
    }
  }

  static class ReorderedBuilder extends MiddleBuilder<PersonFilter, String> {
    ReorderedBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public PersonFilter customFilter(List<SearchCriteria> params) {
      return new PersonFilter();
    }
  }
}
