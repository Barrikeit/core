package dev.barrikeit.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.exception.BadRequestException;
import dev.barrikeit.core.service.base.GenericCrudService;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

/** The id of a GenericEntity, according to the type that each entity gives it. */
@SpringBootTest(
    classes = TestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:ids", "spring.jpa.open-in-view=false"})
@Import(GeneratedIdTest.TokenService.class)
@Transactional
class GeneratedIdTest {

  @Autowired EntityManager entityManager;
  @Autowired TokenService service;

  private <E extends GenericEntity<?>> E saved(E entity) {
    entityManager.persist(entity);
    entityManager.flush();
    return entity;
  }

  private List<?> sequencesOf(String name) {
    return entityManager
        .createNativeQuery(
            "select lower(sequence_name) from information_schema.sequences"
                + " where lower(sequence_name) like '%" + name + "%'")
        .getResultList();
  }

  @Test
  void aUuidIsRandomAndHasNoSequence() {
    assertThat(saved(new Token()).getId().version()).isEqualTo(4);
    assertThat(saved(new Token()).getId()).isNotEqualTo(saved(new Token()).getId());
    assertThat(sequencesOf("token")).isEmpty();
  }

  @Test
  void aNumberComesFromTheSequenceOfItsTable() {
    assertThat(saved(new Ticket()).getId()).isPositive();
    assertThat(saved(new Turn()).getId()).isInstanceOf(Integer.class).isPositive();
    assertThat(sequencesOf("ticket")).isEqualTo(List.of("tickets_seq"));
    assertThat(sequencesOf("turn")).isEqualTo(List.of("turns_seq"));
  }

  @Test
  void theTypeCanBeGivenSeveralLevelsAbove() {
    assertThat(saved(new DeepToken()).getId().version()).isEqualTo(4);
    assertThat(saved(new DeepTicket()).getId()).isPositive();
    assertThat(sequencesOf("deep")).isEqualTo(List.of("deep_numbers_seq"));
  }

  /** As in 2.3.0. Using it now would take the ids from another sequence than the one that exists. */
  @Test
  void theSequenceGeneratorOfAnEntityIsIgnored() {
    assertThat(saved(new Numbered()).getId()).isPositive();
    assertThat(sequencesOf("numbered")).isEqualTo(List.of("numbered_seq"));
    assertThat(sequencesOf("own_numbers")).isEmpty();
  }

  @Test
  void aUuidCannotBeChosenEither() {
    TokenDto dto = new TokenDto();
    assertThat(service.save(dto).id).isNotNull();
    dto.id = UUID.randomUUID();
    assertThatThrownBy(() -> service.save(dto)).isInstanceOf(BadRequestException.class);
  }

  @Entity
  @Table(name = "tokens")
  static class Token extends GenericEntity<UUID> {}

  @Entity
  @Table(name = "tickets")
  static class Ticket extends GenericEntity<Long> {}

  @Entity
  @Table(name = "turns")
  static class Turn extends GenericEntity<Integer> {}

  @MappedSuperclass
  abstract static class Middle<X, K extends Serializable> extends GenericEntity<K> {}

  @MappedSuperclass
  abstract static class WithUuid<X> extends Middle<X, UUID> {}

  @Entity
  @Table(name = "deep_uuids")
  static class DeepToken extends WithUuid<Long> {}

  @Entity
  @Table(name = "deep_numbers")
  static class DeepTicket extends Middle<UUID, Long> {}

  @Entity
  @Table(name = "numbered")
  @SequenceGenerator(name = "own", sequenceName = "own_numbers", allocationSize = 1)
  static class Numbered extends GenericEntity<Long> {}

  interface Tokens extends GenericRepository<Token, UUID> {}

  @Getter
  @Setter
  static class TokenDto extends BaseDto {
    UUID id;
  }

  static class TokenMapper implements BaseMapper<Token, TokenDto> {
    @Override
    public TokenDto toDto(Token source) {
      TokenDto dto = new TokenDto();
      dto.id = source.getId();
      return dto;
    }

    @Override
    public Token toEntity(TokenDto source) {
      Token token = new Token();
      token.setId(source.id);
      return token;
    }

    @Override
    public void updateEntity(TokenDto source, Token target) {}
  }

  static class TokenService extends GenericCrudService<Token, UUID, TokenDto> {
    TokenService(Tokens repository) {
      super(repository, new TokenMapper());
    }
  }
}
