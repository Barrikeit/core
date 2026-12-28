package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.service.TestApp.Level;
import dev.barrikeit.core.service.TestApp.Person;
import dev.barrikeit.core.service.TestApp.Team;
import dev.barrikeit.core.util.validation.SearchParamsValidator;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@SpringBootTest(classes = TestApp.class, properties = "core.search.unpaged-limit=3")
class SearchTest {

  @Autowired TestApp.PersonSearch search;
  @Autowired TestApp.People people;
  @Autowired TestApp.Teams teams;

  @BeforeEach
  void data() {
    people.deleteAll();
    teams.deleteAll();
    Team red = new Team();
    red.setCode("RED");
    Team reddish = new Team();
    reddish.setCode("REDDISH");
    teams.saveAll(List.of(red, reddish));
    person("Ana", 5, red);
    person("ana", 50, reddish);
    person("Mariana", 55, null);
    person("Luis", 7, null);
  }

  private void person(String name, int age, Team team) {
    Person person = new Person();
    person.setName(name);
    person.setAge(age);
    person.setActive(age == 5);
    person.setLevel(age == 5 ? Level.HIGH : Level.LOW);
    person.setBorn(LocalDate.of(2000, 1, age % 28 + 1));
    person.setSeen(OffsetDateTime.parse("2026-01-01T10:00:00Z").plusHours(age));
    person.setTeam(team);
    people.save(person);
  }

  private List<String> names(String text) {
    return search.search(PageRequest.of(0, 20, Sort.by("age")), text).getContent().stream()
        .map(p -> p.name)
        .toList();
  }

  @Test
  void containsIgnoresCase() {
    assertThat(names("name:ANA")).containsExactly("Ana", "ana", "Mariana");
    assertThat(names("name!ana")).containsExactly("Luis");
  }

  @Test
  void exactMatchesTheWholeTextAndItsCase() {
    assertThat(names("name=Ana")).containsExactly("Ana");
    assertThat(names("name=An")).isEmpty();
    assertThat(names("name=Ana;age=50")).isEmpty();
    assertThat(names("team=RED")).containsExactly("Ana");
    assertThat(names("team:red")).containsExactly("Ana", "ana");
  }

  @Test
  void wildcardsAreOrdinaryCharacters() {
    Team underscore = new Team();
    underscore.setCode("R_D");
    teams.save(underscore);
    person("50%", 60, null);
    person("a_b", 61, null);
    person("c#d", 62, null);
    person("e\\f", 63, null);
    person("Eva", 64, underscore);
    assertThat(names("name:%")).containsExactly("50%");
    assertThat(names("name:_")).containsExactly("a_b");
    assertThat(names("name:A_B")).containsExactly("a_b");
    assertThat(names("name:#")).containsExactly("c#d");
    assertThat(names("name:\\")).containsExactly("e\\f");
    assertThat(names("name:5%")).isEmpty();
    assertThat(names("name!%"))
        .containsExactly("Ana", "Luis", "ana", "Mariana", "a_b", "c#d", "e\\f", "Eva");
    assertThat(names("team:r_d")).containsExactly("Eva");
    assertThat(names("team:%")).isEmpty();
  }

  @Test
  void exactWorksOnOtherTypes() {
    assertThat(names("age=5")).containsExactly("Ana");
    assertThat(names("active=true")).containsExactly("Ana");
    assertThat(names("level=HIGH")).containsExactly("Ana");
    assertThat(names("born=2000-01-06")).containsExactly("Ana");
    assertThat(names("seen=2026-01-01T15:00:00Z")).containsExactly("Ana");
    for (String wrong : List.of("age=x", "active=x", "level=x", "born=x", "seen=x")) {
      assertThatThrownBy(() -> names(wrong)).isInstanceOf(BadRequestException.class);
    }
  }

  @Test
  void theValidatorAcceptsTheNewOperator() {
    SearchParamsValidator validator = new SearchParamsValidator();
    assertThat(validator.isValid("name=Ana;age>5", null)).isTrue();
    assertThat(validator.isValid("name~Ana", null)).isFalse();
  }

  @Test
  void anUnpagedSearchIsCutAndSaysSo() {
    // The page asked for does not matter
    for (int page : new int[] {0, 2}) {
      Page<?> cut = search.search(PageRequest.of(page, 2), "unpaged:true");
      assertThat(cut.getContent()).hasSize(3);
      assertThat(cut.getTotalElements()).isEqualTo(4);
    }
    Page<?> whole = search.search(PageRequest.of(1, 2), "unpaged:true;name:ana");
    assertThat(whole.getContent()).hasSize(3);
    assertThat(whole.getTotalElements()).isEqualTo(3);
  }

  @Test
  void theLimitMustBePositive() {
    assertThatThrownBy(() -> search.setUnpagedLimit(0))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
