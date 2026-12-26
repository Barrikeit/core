package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.exception.NotFoundException;
import dev.barrikeit.core.service.TestApp.Person;
import dev.barrikeit.core.service.TestApp.Team;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/** Each test runs without a transaction of its own, like a controller with open-in-view off. */
@SpringBootTest(classes = TestApp.class)
class ReadTransactionTest {

  @Autowired TestApp.TeamService teams;
  @Autowired TestApp.PersonService people;
  @Autowired TestApp.PersonSearch search;
  @Autowired TestApp.Teams teamRepository;
  @Autowired TestApp.People personRepository;

  private Long team;
  private Long person;

  @BeforeEach
  void data() {
    personRepository.deleteAll();
    teamRepository.deleteAll();
    Team red = new Team();
    red.setCode("RED");
    team = teams.save(red).getId();
    Person ana = new Person();
    ana.setName("Ana");
    person = people.saveInTeam(ana, "RED").getId();
  }

  @Test
  void readsReturnLazyRelations() {
    assertThat(people.find(person).team).isEqualTo("RED");
    assertThat(people.findAll()).singleElement().extracting(p -> p.team).isEqualTo("RED");
    assertThat(people.findAll(Sort.by("name"))).extracting(p -> p.team).containsExactly("RED");
    assertThat(teams.find(team).people).containsExactly("Ana");
    assertThat(teams.findAll()).singleElement().satisfies(t -> assertThat(t.people).hasSize(1));
    assertThat(teams.findByCode("RED").people).containsExactly("Ana");
    for (String text : new String[] {"", "name:ana", "unpaged:true"}) {
      assertThat(search.search(PageRequest.of(0, 5), text).getContent())
          .extracting(p -> p.team)
          .containsExactly("RED");
    }
  }

  @Test
  void writesOfTheApplicationAreNotReadOnly() {
    Person bea = new Person();
    bea.setName("Bea");
    people.saveInTeam(bea, "RED");
    assertThat(personRepository.count()).isEqualTo(2);
  }

  @Test
  void aMissingRowThatIsCaughtDoesNotCancelTheCallersTransaction() {
    Person bea = new Person();
    bea.setName("Bea");
    people.saveInTeam(bea, "NONE");
    assertThat(personRepository.count()).isEqualTo(2);
    assertThatThrownBy(() -> people.find(-1L)).isInstanceOf(NotFoundException.class);
  }
}
