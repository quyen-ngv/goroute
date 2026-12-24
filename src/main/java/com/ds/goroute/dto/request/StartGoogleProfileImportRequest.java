package com.ds.goroute.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class StartGoogleProfileImportRequest {

    /** The account the check-ins will belong to. */
    @NotBlank
    @Size(max = 100)
    private String username;

    /** Profile link; may be left out when the reviews come from a HAR file. */
    @Size(max = 500)
    @Pattern(regexp = "^\\s*https://(maps\\.app\\.goo\\.gl|goo\\.gl|(www\\.)?google\\.[a-z.]{2,6})/\\S*\\s*$",
            message = "Not a Google Maps profile link")
    private String profileUrl;

    /** The account's person agreed. Required unless it is a managed account. */
    private boolean ownerConsent;
}
