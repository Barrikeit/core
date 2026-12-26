package dev.barrikeit.core.rest;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.mapper.BaseMapper;
import dev.barrikeit.core.rest.base.GenericCrudController;
import dev.barrikeit.core.service.base.GenericCrudService;
import dev.barrikeit.core.springframework.data.entity.GenericEntity;
import dev.barrikeit.core.springframework.data.repository.GenericRepository;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A small application with a table that has a unique column, a required one and a foreign key. */
@SpringBootApplication
@EnableJpaRepositories(considerNestedRepositories = true)
class RestApp {

  @Entity(name = "secret_table")
  @Getter
  @Setter
  static class Item extends GenericEntity<Long> {
    @Column(unique = true)
    private String code;

    @Column(name = "required_column", nullable = false)
    private String name;

    @ManyToOne private Item parent;
  }

  interface Items extends GenericRepository<Item, Long> {}

  @Getter
  @Setter
  static class ItemDto extends BaseDto {
    private Long id;
    private String code;
    private String name;
    private Long parent;
  }

  @Component
  static class ItemMapper implements BaseMapper<Item, ItemDto> {
    @Override
    public ItemDto toDto(Item source) {
      ItemDto dto = new ItemDto();
      dto.setId(source.getId());
      return dto;
    }

    @Override
    public Item toEntity(ItemDto source) {
      Item item = new Item();
      item.setCode(source.getCode());
      item.setName(source.getName());
      if (source.getParent() != null) {
        item.setParent(new Item());
        item.getParent().setId(source.getParent());
      }
      return item;
    }

    @Override
    public void updateEntity(ItemDto source, Item target) {}
  }

  @Service
  static class ItemService extends GenericCrudService<Item, Long, ItemDto> {
    ItemService(Items repository, ItemMapper mapper) {
      super(repository, mapper);
    }
  }

  @RestController
  @RequestMapping("/items")
  static class ItemController extends GenericCrudController<Item, Long, ItemDto> {
    ItemController(ItemService service) {
      super(service);
    }
  }
}
