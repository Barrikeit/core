package dev.barrikeit.core.service;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.service.base.FilterBaseService;
import dev.barrikeit.core.service.base.GenericCodeCrudService;
import dev.barrikeit.core.service.base.GenericCrudService;
import dev.barrikeit.core.service.filter.base.BaseFilter;
import dev.barrikeit.core.service.filter.base.BaseFilterBuilder;
import dev.barrikeit.core.service.filter.specification.base.SearchCriteria;
import dev.barrikeit.core.springframework.data.entity.GenericCodeEntity;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.entity.GenericMappedEntity;
import dev.barrikeit.core.springframework.data.repository.GenericCodeRepository;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A small application whose entities have lazy relations, with open-in-view off. */
@SpringBootApplication
@EnableJpaRepositories(considerNestedRepositories = true)
class TestApp {

  enum Level {
    LOW,
    HIGH
  }

  @Entity
  @Getter
  @Setter
  static class Team extends GenericCodeEntity<Long, String> {
    @OneToMany(mappedBy = "team")
    private List<Person> people = new ArrayList<>();
  }

  @Entity
  @Getter
  @Setter
  static class Person extends GenericEntity<Long> {
    private String name;
    private Integer age;
    private boolean active;
    private Level level;
    private LocalDate born;
    private OffsetDateTime seen;

    @ManyToOne(fetch = FetchType.LAZY)
    private Team team;
  }

  @Entity
  static class Profile extends GenericMappedEntity<Long, Person> {}

  interface Teams extends GenericCodeRepository<Team, Long, String> {}

  interface People extends GenericRepository<Person, Long> {}

  interface Profiles extends JpaRepository<Profile, Long> {}

  static class TeamDto extends BaseDto {
    String code;
    List<String> people;
  }

  static class PersonDto extends BaseDto {
    String name;
    String team;
  }

  @Component
  static class TeamMapper implements BaseMapper<Team, TeamDto> {
    @Override
    public TeamDto toDto(Team source) {
      TeamDto dto = new TeamDto();
      dto.code = source.getCode();
      dto.people = source.getPeople().stream().map(Person::getName).toList();
      return dto;
    }

    @Override
    public Team toEntity(TeamDto source) {
      Team team = new Team();
      team.setCode(source.code);
      return team;
    }

    @Override
    public void updateEntity(TeamDto source, Team target) {}
  }

  @Component
  static class PersonMapper implements BaseMapper<Person, PersonDto> {
    @Override
    public PersonDto toDto(Person source) {
      PersonDto dto = new PersonDto();
      dto.name = source.getName();
      dto.team = source.getTeam() == null ? null : source.getTeam().getCode();
      return dto;
    }

    @Override
    public Person toEntity(PersonDto source) {
      Person person = new Person();
      person.setName(source.name);
      return person;
    }

    @Override
    public void updateEntity(PersonDto source, Person target) {
      target.setName(source.name);
    }
  }

  @Service
  static class TeamService extends GenericCodeCrudService<Team, Long, String, TeamDto> {
    TeamService(Teams repository, TeamMapper mapper) {
      super(repository, mapper);
    }
  }

  @Service
  static class PersonService extends GenericCrudService<Person, Long, PersonDto> {
    private final TeamService teams;

    PersonService(People repository, PersonMapper mapper, TeamService teams) {
      super(repository, mapper);
      this.teams = teams;
    }

    /** What applications do: a write that survives not finding something else. */
    @Transactional
    public Person saveInTeam(Person person, String code) {
      try {
        person.setTeam(teams.findEntityByCode(code));
      } catch (dev.barrikeit.core.exception.NotFoundException e) {
        person.setTeam(null);
      }
      return save(person);
    }
  }

  static class PersonFilter extends BaseFilter {
    @OrderColumn String name;
    @OrderColumn Integer age;
    Boolean active;
    Level level;
    LocalDate born;
    OffsetDateTime seen;
    String team;
  }

  static class PersonFilterBuilder extends BaseFilterBuilder<PersonDto, PersonFilter> {
    PersonFilterBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public PersonFilter customFilter(List<SearchCriteria> params) {
      // The criteria are validated by their key, so a filter on a relation is another criterion
      getFilters().replaceAll(c -> c.getKey().equals("team") ? inTeam(c) : c);
      return new PersonFilter();
    }

    private static SearchCriteria inTeam(SearchCriteria c) {
      return SearchCriteria.builder()
          .key("team.code")
          .operation(c.getOperation())
          .value(c.getValue())
          .build();
    }
  }

  @Service
  static class PersonSearch extends FilterBaseService<Person, Long, PersonDto, PersonFilter> {
    PersonSearch(People repository, PersonMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public PersonFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new PersonFilterBuilder(page, search);
    }
  }
}
