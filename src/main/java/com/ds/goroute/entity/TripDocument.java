package com.ds.goroute.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;

/** One document of a trip's document wallet ({@code trip_wallet_documents}, V318). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripDocument {
    private UUID id;
    private UUID tripId;
    /** The person who added it; only they change or remove it. */
    private UUID ownerId;
    /** A {@code TripDocumentType} name. */
    private String type;
    private String title;
    private String note;
    /** Local date and time at the destination (a flight's departure, a check-in), both optional. */
    private LocalDate documentDate;
    private LocalTime documentTime;
    /** The activity (lodging included) it belongs to; read as null once that activity is gone. */
    private UUID activityId;
    private Integer dayNumber;
    /** A {@code TripDocumentVisibility} name. */
    private String visibility;
    /** The file is a QR code or barcode to show at a gate ("Mở nhanh"). */
    private boolean code;
    /** Storage key of the encrypted file, under {@code trip-documents/}. */
    private String objectKey;
    /** The type of the decrypted file: image/jpeg, image/png, image/webp or application/pdf. */
    private String contentType;
    private String fileName;
    private long sizeBytes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
