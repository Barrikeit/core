package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.rest.base.GenericCodeCrudController;
import dev.barrikeit.core.rest.base.GenericCrudController;
import dev.barrikeit.core.service.base.GenericCodeCrudService;
import dev.barrikeit.core.service.base.GenericCrudService;
import dev.barrikeit.core.springframework.data.entity.GenericCodeEntity;
import dev.barrikeit.core.springframework.data.repository.GenericCodeRepository;
import jakarta.persistence.Entity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The ready-made create and update, of the generic controllers and of those with a code. */
@SpringBootTest(
    classes = RestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:create", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import({
  CreateAndUpdateTest.LabelMapper.class,
  CreateAndUpdateTest.LabelService.class,
  CreateAndUpdateTest.LabelController.class,
  CreateAndUpdateTest.CodeService.class,
  CreateAndUpdateTest.CodeController.class
})
class CreateAndUpdateTest {

  private static final List<String> PATHS = List.of("/labels", "/codes");

  @Autowired MockMvc mvc;
  @Autowired Labels labels;
  @Autowired LabelService service;

  private Long id;

  @BeforeEach
  void data() {
    labels.deleteAll();
    id = labels.save(label("ONE", "before")).getId();
  }

  static Label label(String code, String name) {
    Label label = new Label();
    label.setCode(code);
    label.setName(name);
    return label;
  }

  private JsonNode send(
      int status, MockHttpServletRequestBuilder request, String language, String json)
      throws Exception {
    var response =
        mvc.perform(
                request
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.replace('\'', '"'))
                    .locale(Locale.of(language)))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).isEqualTo(status);
    return new ObjectMapper().readTree(response.getContentAsString(StandardCharsets.UTF_8));
  }

  private void nothingHasChanged() {
    assertThat(labels.findAll())
        .singleElement()
        .satisfies(
            label -> {
              assertThat(label.getId()).isEqualTo(id);
              assertThat(label.getCode()).isEqualTo("ONE");
              assertThat(label.getName()).isEqualTo("before");
            });
  }

  @Test
  void updatesAreValidatedLikeCreates() throws Exception {
    String tooLong = "{'code': 'TWO', 'name': 'more than ten'}";
    for (MockHttpServletRequestBuilder request :
        List.of(
            post("/labels"),
            put("/labels/id/" + id + "/update"),
            put("/codes/code/ONE/update"))) {
      JsonNode error = send(400, request, "en", tooLong);
      assertThat(error.get("errors").get(0).get("field").asText()).isEqualTo("name");
    }
    nothingHasChanged();
  }

  @Test
  void aValidUpdateIsSaved() throws Exception {
    send(200, put("/labels/id/" + id + "/update"), "en", "{'name': 'first'}");
    assertThat(labels.findById(id).orElseThrow().getName()).isEqualTo("first");
    send(200, put("/codes/code/ONE/update"), "en", "{'name': 'second'}");
    assertThat(labels.findById(id).orElseThrow().getName()).isEqualTo("second");
  }

  @Test
  void aCreateWithAnExistingIdIsAConflict() throws Exception {
    String json = "{'id': " + id + ", 'code': 'TWO', 'name': 'after'}";
    for (String path : PATHS) {
      assertThat(send(409, post(path), "en", json).get("title").asText())
          .isEqualTo("A record with the same data already exists");
      assertThat(send(409, post(path), "es", json).get("title").asText())
          .isEqualTo("Ya existe un registro con los mismos datos");
    }
    nothingHasChanged();
  }

  @Test
  void aCreateCannotChooseAGeneratedId() throws Exception {
    String json = "{'id': 999999, 'code': 'TWO', 'name': 'after'}";
    for (String path : PATHS) {
      assertThat(send(400, post(path), "en", json).get("title").asText())
          .isEqualTo("The id is assigned automatically and cannot be chosen");
      assertThat(send(400, post(path), "es", json).get("title").asText())
          .isEqualTo("El identificador se asigna automáticamente y no se puede elegir");
    }
    nothingHasChanged();
  }

  @Test
  void aCreateChoosesItsCodeUnlessItExists() throws Exception {
    for (String path : PATHS) {
      send(409, post(path), "en", "{'code': 'ONE', 'name': 'after'}");
    }
    nothingHasChanged();
    for (String path : PATHS) {
      String code = "NEW" + path;
      JsonNode created =
          send(200, post(path), "en", "{'code': '" + code + "', 'name': 'new'}").get("content");
      assertThat(labels.findByCode(code).orElseThrow().getId())
          .isEqualTo(created.get("id").asLong());
    }
  }

  @Test
  void anApplicationCanStillSaveAnExistingEntity() {
    Label label = labels.findById(id).orElseThrow();
    label.setName("after");
    service.save(label);
    assertThat(labels.findById(id).orElseThrow().getName()).isEqualTo("after");
  }

  @Entity
  @Getter
  @Setter
  static class Label extends GenericCodeEntity<Long, String> {
    private String name;
  }

  interface Labels extends GenericCodeRepository<Label, Long, String> {}

  @Getter
  @Setter
  static class LabelDto extends BaseDto {
    private Long id;
    private String code;

    @Size(max = 10)
    private String name;
  }

  static class LabelMapper implements BaseMapper<Label, LabelDto> {
    @Override
    public LabelDto toDto(Label source) {
      LabelDto dto = new LabelDto();
      dto.setId(source.getId());
      dto.setCode(source.getCode());
      dto.setName(source.getName());
      return dto;
    }

    @Override
    public Label toEntity(LabelDto source) {
      Label label = label(source.getCode(), source.getName());
      label.setId(source.getId());
      return label;
    }

    @Override
    public void updateEntity(LabelDto source, Label target) {
      target.setName(source.getName());
    }
  }

  static class LabelService extends GenericCrudService<Label, Long, LabelDto> {
    LabelService(Labels repository, LabelMapper mapper) {
      super(repository, mapper);
    }
  }

  static class CodeService extends GenericCodeCrudService<Label, Long, String, LabelDto> {
    CodeService(Labels repository, LabelMapper mapper) {
      super(repository, mapper);
    }
  }

  @RestController
  @RequestMapping("/labels")
  static class LabelController extends GenericCrudController<Label, Long, LabelDto> {
    LabelController(LabelService service) {
      super(service);
    }
  }

  @RestController
  @RequestMapping("/codes")
  static class CodeController extends GenericCodeCrudController<Label, Long, String, LabelDto> {
    private final CodeService service;

    CodeController(CodeService service) {
      super(service);
      this.service = service;
    }

    /** The base controller has none. */
    @PostMapping
    Response<LabelDto> save(@Valid @RequestBody LabelDto dto) {
      return Response.ok(service.save(dto));
    }
  }
}
