package dev.barrikeit.core.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.rest.base.FilterBaseController;
import dev.barrikeit.core.service.base.FilterBaseService;
import dev.barrikeit.core.service.filter.base.BaseFilter;
import dev.barrikeit.core.service.filter.base.BaseFilterBuilder;
import dev.barrikeit.core.service.filter.specification.base.SearchCriteria;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import jakarta.persistence.Entity;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lists that Hibernate stores in an array column, without a table of their own or a converter. */
@SpringBootTest(
    classes = RestApp.class,
    properties = {"spring.datasource.url=jdbc:h2:mem:lists", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@Import({
  ListSearchesTest.BoxMapper.class,
  ListSearchesTest.BoxSearch.class,
  ListSearchesTest.BoxController.class
})
class ListSearchesTest {

  @Autowired MockMvc mvc;
  @Autowired Boxes boxes;

  @BeforeEach
  void data() {
    boxes.deleteAll();
    Box box = new Box();
    box.setSizes(List.of(Size.SMALL));
    box.setNumbers(Set.of(5));
    box.setWords(List.of("red"));
    boxes.save(box);
  }

  private String answer(String search) throws Exception {
    var response = mvc.perform(get("/boxes").param("search", search)).andReturn().getResponse();
    return response.getStatus() + " " + response.getContentAsString();
  }

  @Test
  void noTextIsAServerError() throws Exception {
    List<String> failed = new ArrayList<>();
    for (String field : List.of("sizes", "numbers", "words")) {
      for (String operator : List.of(":", "=", "!", ">", "<")) {
        for (String text : List.of("x", "SMALL", "5", "red", " ", "5,7")) {
          if (answer(field + operator + text).startsWith("500")) {
            failed.add(field + operator + text);
          }
        }
      }
    }
    assertThat(failed).isEmpty();
  }

  /** It already worked in 2.1.1: the whole list is compared. */
  @Test
  void aListOfTextsIsFoundWhenItIsEqual() throws Exception {
    assertThat(answer("words=red")).startsWith("200").contains("\"totalElements\":1");
    assertThat(answer("words=blue")).startsWith("200").contains("\"totalElements\":0");
  }

  enum Size {
    SMALL,
    LARGE
  }

  @Entity
  @Getter
  @Setter
  static class Box extends GenericEntity<UUID> {
    private List<Size> sizes;
    private Set<Integer> numbers;
    private List<String> words;
  }

  interface Boxes extends GenericRepository<Box, UUID> {}

  @Getter
  @Setter
  static class BoxDto extends BaseDto {
    private UUID id;
  }

  static class BoxMapper implements BaseMapper<Box, BoxDto> {
    @Override
    public BoxDto toDto(Box source) {
      BoxDto dto = new BoxDto();
      dto.setId(source.getId());
      return dto;
    }

    @Override
    public Box toEntity(BoxDto source) {
      return new Box();
    }

    @Override
    public void updateEntity(BoxDto source, Box target) {}
  }

  static class BoxFilter extends BaseFilter {
    String sizes;
    String numbers;
    String words;
  }

  static class BoxFilterBuilder extends BaseFilterBuilder<BoxDto, BoxFilter> {
    BoxFilterBuilder(Pageable page, String search) {
      super(page, search);
    }

    @Override
    public BoxFilter customFilter(List<SearchCriteria> params) {
      return new BoxFilter();
    }
  }

  static class BoxSearch extends FilterBaseService<Box, UUID, BoxDto, BoxFilter> {
    BoxSearch(Boxes repository, BoxMapper mapper) {
      super(repository, mapper);
    }

    @Override
    public BoxFilterBuilder instanceFilterBuilder(Pageable page, String search) {
      return new BoxFilterBuilder(page, search);
    }
  }

  @RestController
  @RequestMapping("/boxes")
  static class BoxController extends FilterBaseController<Box, UUID, BoxDto, BoxFilter> {
    BoxController(BoxSearch service) {
      super(service);
    }
  }
}
