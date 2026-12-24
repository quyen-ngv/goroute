package com.ds.goroute.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.UUID;

/** The reviews that become check-ins. */
@Data
public class RunGoogleProfileImportRequest {

    @NotEmpty
    @Size(max = 1000)
    private List<@NotNull UUID> itemIds;
}
