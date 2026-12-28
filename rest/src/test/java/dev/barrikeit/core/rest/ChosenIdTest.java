package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.barrikeit.core.exception.ConflictException;
import dev.barrikeit.core.rest.CreateAndUpdateTest.CodeService;
import dev.barrikeit.core.rest.CreateAndUpdateTest.Label;
import dev.barrikeit.core.rest.CreateAndUpdateTest.LabelDto;
import dev.barrikeit.core.rest.CreateAndUpdateTest.LabelMapper;
import dev.barrikeit.core.rest.CreateAndUpdateTest.LabelService;
import dev.barrikeit.core.rest.CreateAndUpdateTest.Labels;
import dev.barrikeit.core.service.base.GenericCrudService;
import java.lang.reflect.Proxy;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

/** An application whose mapping, in chosen-ids.xml, takes the generator away from GenericEntity. */
@SpringBootTest(
    classes = RestApp.class,
    properties = {
      "spring.datasource.url=jdbc:h2:mem:chosen",
      "spring.jpa.open-in-view=false",
      "spring.jpa.mapping-resources=chosen-ids.xml"
    })
@Import({
  LabelMapper.class,
  LabelService.class,
  CodeService.class,
  ChosenIdTest.OvertakenService.class
})
class ChosenIdTest {

  @Autowired LabelService service;
  @Autowired CodeService codes;
  @Autowired OvertakenService overtaken;
  @Autowired Labels labels;

  @BeforeEach
  void clean() {
    labels.deleteAll();
  }

  private static LabelDto dto(long id, String code, String name) {
    LabelDto dto = new LabelDto();
    dto.setId(id);
    dto.setCode(code);
    dto.setName(name);
    return dto;
  }

  private String name(long id) {
    return labels.findById(id).orElseThrow().getName();
  }

  @Test
  void theClientChoosesTheIdOnlyOnce() {
    assertThat(service.save(dto(7, "SEVEN", "seven")).getId()).isEqualTo(7);
    assertThat(codes.save(dto(8, "EIGHT", "eight")).getId()).isEqualTo(8);
    assertThatThrownBy(() -> service.save(dto(7, "OTHER", "other")))
        .isInstanceOf(ConflictException.class);
    assertThatThrownBy(() -> codes.save(dto(8, "OTHER", "other")))
        .isInstanceOf(ConflictException.class);
    assertThat(name(7)).isEqualTo("seven");
    assertThat(name(8)).isEqualTo("eight");
  }

  /** The error that ExceptionController answers with a 409. */
  @Test
  void theSecondOfTwoSimultaneousCreatesDoesNotOverwriteTheFirst() {
    assertThatThrownBy(() -> overtaken.save(dto(9, "SECOND", "second")))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(name(9)).isEqualTo("first");
  }

  /** Another request creates the row just after this one sees that it does not exist. */
  static class OvertakenService extends GenericCrudService<Label, Long, LabelDto> {
    OvertakenService(Labels repository, LabelMapper mapper) {
      super(overtaken(repository, mapper), mapper);
    }

    private static Labels overtaken(Labels repository, LabelMapper mapper) {
      return (Labels)
          Proxy.newProxyInstance(
              Labels.class.getClassLoader(),
              new Class<?>[] {Labels.class},
              (proxy, method, args) -> {
                Object result = method.invoke(repository, args);
                if (method.getName().equals("existsById")) {
                  Label first = mapper.toEntity(dto((Long) args[0], "FIRST", "first"));
                  CompletableFuture.runAsync(() -> repository.save(first)).join();
                }
                return result;
              });
    }
  }
}
