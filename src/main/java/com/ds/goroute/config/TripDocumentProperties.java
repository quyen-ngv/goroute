package com.ds.goroute.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** {@code goroute.trip-documents.*}: how trip documents (E02-S09) are kept at rest. */
@Data
@Configuration
@ConfigurationProperties(prefix = "goroute.trip-documents")
public class TripDocumentProperties {
    /**
     * Base64 of the 32-byte AES key the files are encrypted with (env GOROUTE_TRIP_DOCUMENTS_KEY).
     * Empty: the wallet cannot store or read files.
     */
    private String encryptionKey;
}
