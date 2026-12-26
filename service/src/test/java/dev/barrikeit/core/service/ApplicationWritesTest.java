package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.service.TestApp.Person;
import dev.barrikeit.core.service.TestApp.PersonDto;
import dev.barrikeit.core.service.TestApp.PersonFilter;
import dev.barrikeit.core.service.TestApp.PersonFilterBuilder;
import dev.barrikeit.core.service.base.FilterBaseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

/** Writes that applications add to services that extend the base ones, and the default limit. */
@SpringBootTest(classes = TestApp.class)
@Import({ApplicationWritesTest.PlainWrites.class, ApplicationWritesTest.TransactionalWrites.class})
class ApplicationWritesTest {

  @Autowired PlainWrites plain;
  @Autowired TransactionalWrites transactional;
  @Autowired TestApp.PersonSearch search;
  @Autowired TestApp.People people;

  private Long id;

  @BeforeEach
  void data() {
    people.deleteAll();
    Person person = new Person();
    person.setName("before");
    id = people.save(person).getId();
  }

  private String name() {
    return people.findById(id).orElseThrow().getName();
  }

  /** It would be lost if the read-only transaction were on the base class. */
  @Test
  void aWriteWithoutItsOwnTransactionIsSaved() {
    plain.rename(id, "after");
    assertThat(name()).isEqualTo("after");
  }

  @Test
  void aWriteWithTheTransactionOnTheClassIsSaved() {
    transactional.rename(id, "after");
    assertThat(name()).isEqualTo("after");
  }

  @Test
  void anUnpagedSearchReturnsAThousandRowsByDefault() {
    people.deleteAll();
    for (int i = 0; i < 1001; i++) {
      Person person = new Person();
      person.setName("p");
      person.setAge(i);
      people.save(person);
    }
    PageRequest page = PageRequest.of(0, 2, Sort.by(Sort.Direction.DESC, "age"));
    Page<Person> cut = search.searchEntity(page, "unpaged:true");
    assertThat(cut.getContent()).hasSize(1000);
    assertThat(cut.getTotalElements()).isEqualTo(1001);
    assertThat(cut.getContent().get(0).getAge()).isEqualTo(1000);
    // Exactly as many rows as the limit
    Page<Person> whole = search.searchEntity(page, "unpaged:true;age>1");
    assertThat(whole.getContent()).hasSize(1000);
    assertThat(whole.getTotalElements()).isEqualTo(1000);
  }

  static class PlainWrites extends FilterBaseService<Person, Long, PersonDto, PersonFilter> {
    private final TestApp.People repository;

    PlainWrites(TestApp.People repository, TestApp.PersonMapper mapper) {
      super(repository, mapper);
      this.repository = repository;
    }

    @Override
    public PersonFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new PersonFilterBuilder(page, search);
    }

    public void rename(Long id, String name) {
      Person person = findEntity(id);
      person.setName(name);
      repository.save(person);
    }
  }

  @Transactional
  static class TransactionalWrites extends FilterBaseService<Person, Long, PersonDto, PersonFilter> {
    TransactionalWrites(TestApp.People repository, TestApp.PersonMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public PersonFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new PersonFilterBuilder(page, search);
    }

    public void rename(Long id, String name) {
      findEntity(id).setName(name);
    }
  }
}
