package com.ds.goroute.thirdparty.scrape;

import com.ds.goroute.dto.request.ImportPlaceRequest;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** {@code POST /api/v1/places/import-body}; {@code place} is null when Google gave no exact record. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GooglePlaceImportBodyResponse(ImportPlaceRequest place) {
}
