package dev.barrikeit.core.rest.base;

import dev.barrikeit.core.rest.Response;

import dev.barrikeit.core.data.dto.BaseDto;
import dev.barrikeit.core.util.validation.SearchParams;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.Serializable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Contract of {@link FilterBaseController}. An application interface for the same endpoint must
 * extend this one: the search constraint is declared here, and Bean Validation rejects methods that
 * inherit constraints from unrelated types.
 */
@Tag(name = "Generic Filter", description = "Generic filter/search operations shared by resources")
public interface FilterBaseApi<I extends Serializable, D extends BaseDto> {

  @Operation(summary = "Search resources with pagination and optional search text")
  @ApiResponse(
      responseCode = "200",
      description = "Page of resources",
      content = @Content(schema = @Schema(implementation = Page.class)))
  @GetMapping
  Response<Page<D>> findAllFiltered(
      @Parameter(hidden = true) @PageableDefault(size = 20) Pageable page,
      @Parameter(description = "Search query", required = false)
          @RequestParam(name = "search", required = false, defaultValue = "")
          @SearchParams
          String search);
}
