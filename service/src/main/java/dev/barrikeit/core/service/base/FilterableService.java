package dev.barrikeit.core.service.base;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.service.filter.base.BaseFilter;
import dev.barrikeit.core.service.filter.base.BaseFilterBuilder;
import org.springframework.data.domain.Pageable;

public interface FilterableService<D extends BaseDto, F extends BaseFilter> {
  BaseFilterBuilder<D, F> instanceFilterBuilder(Pageable page, String search);
}
