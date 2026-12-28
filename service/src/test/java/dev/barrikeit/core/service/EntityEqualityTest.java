package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.barrikeit.core.data.entity.GenericCodeEntity;
import dev.barrikeit.core.data.entity.GenericEntity;
import dev.barrikeit.core.service.TestApp.Person;
import dev.barrikeit.core.service.TestApp.Profile;
import dev.barrikeit.core.service.TestApp.Team;
import java.util.HashSet;
import java.util.Set;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = TestApp.class)
class EntityEqualityTest {

  @Autowired TestApp.Teams teams;
  @Autowired TestApp.People people;
  @Autowired TestApp.Profiles profiles;
  @Autowired TransactionTemplate transaction;

  private static Team team(Long id, String code) {
    Team team = new Team();
    team.setId(id);
    team.setCode(code);
    return team;
  }

  private static Person person(Long id) {
    Person person = new Person();
    person.setId(id);
    return person;
  }

  @Test
  void unsavedEntitiesAreOnlyEqualToThemselves() {
    Person person = new Person();
    assertThat(person).isEqualTo(person).isNotEqualTo(new Person());
    assertThat(team(null, "A")).isNotEqualTo(team(null, "A"));
    assertThat(new Profile()).isNotEqualTo(new Profile());
    assertThat(new Plain()).isNotEqualTo(new Plain());
  }

  @Test
  void savedEntitiesAreEqualByTypeAndId() {
    assertThat(person(1L)).isEqualTo(person(1L)).hasSameHashCodeAs(person(1L));
    assertThat(person(1L)).isNotEqualTo(person(2L)).isNotEqualTo(null);
    assertThat((Object) person(1L)).isNotEqualTo(team(1L, "A"));
    assertThat(team(1L, "A")).isNotEqualTo(person(1L));
    Plain one = new Plain();
    Plain same = new Plain();
    PlainCode other = new PlainCode();
    one.setId(1L);
    same.setId(1L);
    other.setId(1L);
    assertThat(one).isEqualTo(same).hasSameHashCodeAs(same);
    assertThat((Object) one).isNotEqualTo(other);
    assertThat((Object) other).isNotEqualTo(one);
  }

  @Test
  void anEntityStaysInItsSetWhileItIsSaved() {
    Team team = team(null, null);
    Person person = person(null);
    Set<Object> set = new HashSet<>(Set.of(team, person));
    team.setCode("SET");
    teams.save(team);
    people.save(person);
    assertThat(team.getId()).isNotNull();
    assertThat(set).contains(team, person);
    assertThat(set.contains(people.findById(person.getId()).orElseThrow())).isTrue();
  }

  @Test
  void aProxyEqualsItsEntity() {
    Team saved = teams.save(team(null, "PROXY"));
    Team proxy = transaction.execute(status -> teams.getReferenceById(saved.getId()));
    // Not even loaded, and it no longer can be
    assertThat(Hibernate.isInitialized(proxy)).isFalse();
    assertThat(saved.equals(proxy)).isTrue();
    transaction.executeWithoutResult(
        status -> {
          Team live = teams.getReferenceById(saved.getId());
          assertThat(Hibernate.isInitialized(live)).isFalse();
          assertThat(saved.equals(live)).isTrue();
          assertThat(Hibernate.isInitialized(live)).isFalse();
          assertThat(live.equals(saved)).isTrue();
          assertThat(live.hashCode()).isEqualTo(saved.hashCode());
          assertThat(new HashSet<>(Set.of(saved)).contains(live)).isTrue();
        });
  }

  /** Hibernate 6 did it without being asked. */
  @Test
  void aNewOwnerIsSavedWithTheEntityThatSharesItsId() {
    Profile profile = new Profile();
    Person owner = person(null);
    profile.setOwner(owner);
    profiles.save(profile);
    assertThat(owner.getId()).isNotNull().isEqualTo(profile.getId());
    assertThat(people.existsById(owner.getId())).isTrue();
  }

  /** Entities of applications that use the library without Spring. */
  static class Plain extends GenericEntity<Long> {}

  static class PlainCode extends GenericCodeEntity<Long, String> {}
}
