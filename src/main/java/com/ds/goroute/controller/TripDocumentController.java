package com.ds.goroute.controller;

import com.ds.goroute.annotations.CurrentUser;
import com.ds.goroute.dto.BaseResponse;
import com.ds.goroute.dto.request.TripDocumentDetailsRequest;
import com.ds.goroute.dto.response.TripDocumentListResponse;
import com.ds.goroute.dto.response.TripDocumentResponse;
import com.ds.goroute.service.TripDocumentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A trip's document wallet, "Giấy tờ chuyến đi" (epic 02, S09). */
@RestController
@RequestMapping("/v1/api/trips/{tripId}/documents")
@RequiredArgsConstructor
public class TripDocumentController extends BaseController {

    private final TripDocumentService tripDocumentService;

    @GetMapping
    public ResponseEntity<BaseResponse<TripDocumentListResponse>> list(
            @PathVariable UUID tripId,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(tripDocumentService.list(tripId, userId)));
    }

    /** Multipart: {@code metadata} (JSON, TripDocumentDetailsRequest) and {@code file} (image or PDF). */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<BaseResponse<TripDocumentResponse>> upload(
            @PathVariable UUID tripId,
            @Valid @RequestPart("metadata") TripDocumentDetailsRequest metadata,
            @RequestPart("file") MultipartFile file,
            @CurrentUser UUID userId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ofSucceeded(tripDocumentService.upload(tripId, metadata, file, userId)));
    }

    @PatchMapping("/{documentId}")
    public ResponseEntity<BaseResponse<TripDocumentResponse>> update(
            @PathVariable UUID tripId,
            @PathVariable UUID documentId,
            @Valid @RequestBody TripDocumentDetailsRequest request,
            @CurrentUser UUID userId) {
        return ResponseEntity.ok(ofSucceeded(tripDocumentService.update(tripId, documentId, request, userId)));
    }

    @DeleteMapping("/{documentId}")
    public ResponseEntity<BaseResponse<Void>> delete(
            @PathVariable UUID tripId,
            @PathVariable UUID documentId,
            @CurrentUser UUID userId) {
        tripDocumentService.delete(tripId, documentId, userId);
        return ResponseEntity.ok(ofSucceeded(null));
    }

    /** The decrypted file. Never cached by a proxy; the app keeps its own offline copy. */
    @GetMapping("/{documentId}/file")
    public ResponseEntity<byte[]> file(
            @PathVariable UUID tripId,
            @PathVariable UUID documentId,
            @CurrentUser UUID userId) {
        TripDocumentService.DocumentFile file = tripDocumentService.readFile(tripId, documentId, userId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setCacheControl(CacheControl.noStore().cachePrivate());
        headers.set("X-Content-Type-Options", "nosniff");
        if (file.fileName() != null) {
            headers.setContentDisposition(ContentDisposition.inline()
                    .filename(file.fileName(), StandardCharsets.UTF_8).build());
        }
        return new ResponseEntity<>(file.bytes(), headers, HttpStatus.OK);
    }
}
