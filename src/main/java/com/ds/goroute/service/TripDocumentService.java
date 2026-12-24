package com.ds.goroute.service;

import com.ds.goroute.dto.request.TripDocumentDetailsRequest;
import com.ds.goroute.dto.response.TripDocumentListResponse;
import com.ds.goroute.dto.response.TripDocumentResponse;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/** A trip's document wallet, "Giấy tờ chuyến đi" (epic 02, S09). */
public interface TripDocumentService {

    TripDocumentListResponse list(UUID tripId, UUID userId);

    TripDocumentResponse upload(UUID tripId, TripDocumentDetailsRequest details, MultipartFile file, UUID userId);

    TripDocumentResponse update(UUID tripId, UUID documentId, TripDocumentDetailsRequest details, UUID userId);

    void delete(UUID tripId, UUID documentId, UUID userId);

    /** The decrypted file, for someone allowed to see the document. */
    DocumentFile readFile(UUID tripId, UUID documentId, UUID userId);

    /** Removes every document of a trip being deleted, files included (after commit). */
    void onTripDeleted(UUID tripId);

    /** Removes every document the account added, in any trip, files included (account erasure). */
    int eraseOwner(UUID userId);

    record DocumentFile(byte[] bytes, String contentType, String fileName) {
    }
}
