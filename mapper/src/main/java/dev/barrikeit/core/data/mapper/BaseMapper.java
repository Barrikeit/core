package dev.barrikeit.core.data.mapper;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.data.entity.BaseEntity;
import org.mapstruct.MappingTarget;

public interface BaseMapper<E extends BaseEntity, D extends BaseDto> {
  D toDto(E source);

  E toEntity(D source);

  void updateEntity(D source, @MappingTarget E target);
}
