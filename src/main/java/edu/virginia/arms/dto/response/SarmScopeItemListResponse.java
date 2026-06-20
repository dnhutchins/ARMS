package edu.virginia.arms.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * SARM Scope Discovery ListResponse.
 * Per SARM spec §4.3 — envelope wrapping a paginated list of ScopeItems.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SarmScopeItemListResponse {

    @JsonProperty("schemas")
    private List<String> schemas;

    @JsonProperty("totalResults")
    private Integer totalResults;

    @JsonProperty("startIndex")
    private Integer startIndex;

    @JsonProperty("itemsPerPage")
    private Integer itemsPerPage;

    @JsonProperty("Resources")
    private List<SarmScopeItem> resources;
}
