package com.ds.goroute.service.impl;

import com.ds.goroute.config.TripDocumentProperties;
import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.TripDocumentDetailsRequest;
import com.ds.goroute.dto.response.TripDocumentListResponse;
import com.ds.goroute.dto.response.TripDocumentResponse;
import com.ds.goroute.entity.TripDocument;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.repository.ActivityRepository;
import com.ds.goroute.repository.TripDocumentRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.BetaAccessService;
import com.ds.goroute.service.BusinessConfigService;
import com.ds.goroute.service.StorageService;
import com.ds.goroute.service.TripAccessGuard;
import com.ds.goroute.service.TripDocumentService;
import com.ds.goroute.service.TripRealtimePublisher;
import com.ds.goroute.service.tripdocument.TripDocumentCipher;
import com.ds.goroute.service.tripdocument.TripDocumentLimits;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.TripRealtimeEventType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TripDocumentServiceImplTest {

    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID ME = UUID.randomUUID();
    private static final UUID FRIEND = UUID.randomUUID();
    private static final UUID FORMER_MEMBER = UUID.randomUUID();
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1, 2, 3};
    private static final byte[] PDF = "%PDF-1.7\nhello world".getBytes();

    @Mock private TripDocumentRepository documents;
    @Mock private TripAccessGuard tripAccessGuard;
    @Mock private ActivityRepository activities;
    @Mock private UserRepository users;
    @Mock private StorageService storage;
    @Mock private BusinessConfigService config;
    @Mock private BetaAccessService betaAccess;
    @Mock private TripRealtimePublisher realtime;

    private TripDocumentCipher cipher;
    private TripDocumentServiceImpl service;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        TripDocumentProperties properties = new TripDocumentProperties();
        properties.setEncryptionKey(Base64.getEncoder().encodeToString(key));
        cipher = new TripDocumentCipher(properties);
        service = new TripDocumentServiceImpl(documents, tripAccessGuard, activities, users, storage, cipher,
                new TripDocumentLimits(config), config, betaAccess, realtime);
        when(config.getBoolean(BusinessConfigKey.TRIP_DOCUMENTS_ENABLED)).thenReturn(true);
        when(config.getInt(BusinessConfigKey.TRIP_DOCUMENTS_FREE_MAX_PER_TRIP)).thenReturn(20);
        when(config.getInt(BusinessConfigKey.TRIP_DOCUMENTS_MAX_FILE_MB)).thenReturn(10);
        when(users.findByIds(any())).thenReturn(List.of());
        when(documents.findById(eq(TRIP), any())).thenAnswer(call -> Optional.of(TripDocument.builder()
                .id(call.getArgument(1)).tripId(TRIP).ownerId(ME).type("OTHER").title("x")
                .visibility("PRIVATE").objectKey("k").contentType("image/jpeg").build()));
    }

    @Test
    void passportIsStoredEncryptedAndAlwaysPrivate() {
        TripDocumentDetailsRequest details = TripDocumentDetailsRequest.builder()
                .type("ID_DOCUMENT").title("Hộ chiếu").visibility("TRIP").build();

        service.upload(TRIP, details, new MockMultipartFile("file", "passport.jpg", "image/jpeg", JPEG), ME);

        ArgumentCaptor<TripDocument> saved = ArgumentCaptor.forClass(TripDocument.class);
        verify(documents).insert(saved.capture());
        assertThat(saved.getValue().getVisibility()).isEqualTo("PRIVATE");
        assertThat(saved.getValue().getContentType()).isEqualTo("image/jpeg");
        assertThat(saved.getValue().getObjectKey()).startsWith("trip-documents/" + TRIP + "/");

        ArgumentCaptor<byte[]> stored = ArgumentCaptor.forClass(byte[].class);
        verify(storage).uploadBytes(stored.capture(), eq(saved.getValue().getObjectKey()), eq("application/octet-stream"));
        assertThat(stored.getValue()).isNotEqualTo(JPEG);
        assertThat(cipher.decrypt(stored.getValue(), saved.getValue().getId().toString())).isEqualTo(JPEG);
        verify(realtime, never()).publishAfterCommit(any(), any(), any(), any(UUID.class));
    }

    @Test
    void aSharedDocumentTellsTheTrip() {
        TripDocumentDetailsRequest details = TripDocumentDetailsRequest.builder()
                .type("FLIGHT").title("VN123").visibility("TRIP").code(true).build();

        service.upload(TRIP, details, new MockMultipartFile("file", "ticket.pdf", "application/pdf", PDF), ME);

        ArgumentCaptor<TripDocument> saved = ArgumentCaptor.forClass(TripDocument.class);
        verify(documents).insert(saved.capture());
        assertThat(saved.getValue().getVisibility()).isEqualTo("TRIP");
        assertThat(saved.getValue().getContentType()).isEqualTo("application/pdf");
        assertThat(saved.getValue().isCode()).isTrue();
        verify(realtime).publishAfterCommit(eq(TripRealtimeEventType.DOCUMENT_UPDATED), eq(TRIP), any(), eq(ME));
    }

    @Test
    void offForEveryoneButBetaUsers() {
        when(config.getBoolean(BusinessConfigKey.TRIP_DOCUMENTS_ENABLED)).thenReturn(false);
        TripDocumentDetailsRequest details = TripDocumentDetailsRequest.builder().title("Vé").build();

        assertThatThrownBy(() -> service.upload(TRIP, details,
                new MockMultipartFile("file", "a.jpg", "image/jpeg", JPEG), ME))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getError().getCode()).isEqualTo(ErrorConstant.TRIP_DOCUMENTS_DISABLED));

        when(betaAccess.isBetaUser(ME)).thenReturn(true);
        service.upload(TRIP, details, new MockMultipartFile("file", "a.jpg", "image/jpeg", JPEG), ME);
        verify(documents).insert(any());
    }

    @Test
    void theFreeLimitIsPerPersonPerTrip() {
        when(documents.countByTripAndOwner(TRIP, ME)).thenReturn(20);
        TripDocumentDetailsRequest details = TripDocumentDetailsRequest.builder().title("Vé").build();

        assertThatThrownBy(() -> service.upload(TRIP, details,
                new MockMultipartFile("file", "a.jpg", "image/jpeg", JPEG), ME))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getError().getCode()).isEqualTo(ErrorConstant.TRIP_DOCUMENT_LIMIT_REACHED));
        verify(storage, never()).uploadBytes(any(), anyString(), anyString());
    }

    @Test
    void onlyImagesAndPdfsAreTakenWhateverTheClientClaims() {
        TripDocumentDetailsRequest details = TripDocumentDetailsRequest.builder().title("Vé").build();

        assertThatThrownBy(() -> service.upload(TRIP, details,
                new MockMultipartFile("file", "a.jpg", "image/jpeg", "<html>not an image</html>".getBytes()), ME))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getError().getCode()).isEqualTo(ErrorConstant.TRIP_DOCUMENT_FILE_NOT_SUPPORTED));
    }

    @Test
    void aFileOverTheSizeLimitIsRefused() {
        when(config.getInt(BusinessConfigKey.TRIP_DOCUMENTS_MAX_FILE_MB)).thenReturn(1);
        byte[] big = new byte[1024 * 1024 + 1];
        System.arraycopy(JPEG, 0, big, 0, JPEG.length);
        TripDocumentDetailsRequest details = TripDocumentDetailsRequest.builder().title("Vé").build();

        assertThatThrownBy(() -> service.upload(TRIP, details,
                new MockMultipartFile("file", "a.jpg", "image/jpeg", big), ME))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getError().getCode()).isEqualTo(ErrorConstant.FILE_TOO_LARGE));
    }

    @Test
    void theListHoldsMyDocumentsAndWhatCurrentMembersShared() {
        TripDocument mine = doc(ME, "PRIVATE");
        TripDocument friendsShared = doc(FRIEND, "TRIP");
        TripDocument friendsPrivate = doc(FRIEND, "PRIVATE");
        TripDocument leftTheTrip = doc(FORMER_MEMBER, "TRIP");
        when(documents.findByTripId(eq(TRIP), any(Integer.class)))
                .thenReturn(List.of(mine, friendsShared, friendsPrivate, leftTheTrip));
        when(tripAccessGuard.canRead(TRIP, FRIEND)).thenReturn(true);
        when(tripAccessGuard.canRead(TRIP, FORMER_MEMBER)).thenReturn(false);

        TripDocumentListResponse list = service.list(TRIP, ME);

        assertThat(list.getDocuments()).extracting(TripDocumentResponse::getId)
                .containsExactly(mine.getId(), friendsShared.getId());
        assertThat(list.getDocuments()).extracting(TripDocumentResponse::isMine).containsExactly(true, false);
        assertThat(list.getUsedCount()).isEqualTo(1);
        assertThat(list.getMaxPerTrip()).isEqualTo(20);
        assertThat(list.isEnabled()).isTrue();
    }

    @Test
    void someoneElsesPrivateFileReadsAsMissing() {
        TripDocument friendsPrivate = doc(FRIEND, "PRIVATE");
        when(documents.findById(TRIP, friendsPrivate.getId())).thenReturn(Optional.of(friendsPrivate));

        assertThatThrownBy(() -> service.readFile(TRIP, friendsPrivate.getId(), ME))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getError().getCode()).isEqualTo(ErrorConstant.NOT_FOUND));
        verify(storage, never()).readObject(anyString());
    }

    @Test
    void aSharedFileIsServedDecryptedToAMember() {
        TripDocument shared = doc(FRIEND, "TRIP");
        when(documents.findById(TRIP, shared.getId())).thenReturn(Optional.of(shared));
        when(tripAccessGuard.canRead(TRIP, FRIEND)).thenReturn(true);
        when(storage.readObject(shared.getObjectKey())).thenReturn(cipher.encrypt(PDF, shared.getId().toString()));

        TripDocumentService.DocumentFile file = service.readFile(TRIP, shared.getId(), ME);

        assertThat(file.bytes()).isEqualTo(PDF);
        assertThat(file.contentType()).isEqualTo("application/pdf");
    }

    @Test
    void onlyTheOwnerRemovesADocument() {
        TripDocument shared = doc(FRIEND, "TRIP");
        when(documents.findById(TRIP, shared.getId())).thenReturn(Optional.of(shared));

        assertThatThrownBy(() -> service.delete(TRIP, shared.getId(), ME)).isInstanceOf(BusinessException.class);
        verify(documents, never()).delete(any(), any());
    }

    @Test
    void erasureDeletesTheRowsAndTheirFiles() {
        TripDocument one = doc(ME, "PRIVATE");
        when(documents.findByOwnerId(ME)).thenReturn(List.of(one));

        assertThat(service.eraseOwner(ME)).isEqualTo(1);

        verify(documents).deleteByOwnerId(ME);
        verify(storage).deleteObjectKeys(List.of(one.getObjectKey()));
    }

    @Test
    void sniffsTheRealFileType() {
        assertThat(TripDocumentServiceImpl.sniffContentType(JPEG)).isEqualTo("image/jpeg");
        assertThat(TripDocumentServiceImpl.sniffContentType(PDF)).isEqualTo("application/pdf");
        assertThat(TripDocumentServiceImpl.sniffContentType("RIFF1234WEBPVP8 ".getBytes())).isEqualTo("image/webp");
        assertThat(TripDocumentServiceImpl.sniffContentType("GIF89a......".getBytes())).isNull();
        assertThat(TripDocumentServiceImpl.fileName("C:\\Users\\me\\vé.pdf")).isEqualTo("vé.pdf");
    }

    @Test
    void aFileOnlyOpensUnderItsOwnDocument() {
        byte[] sealed = cipher.encrypt(PDF, "doc-a");
        assertThat(cipher.decrypt(sealed, "doc-a")).isEqualTo(PDF);
        assertThatThrownBy(() -> cipher.decrypt(sealed, "doc-b")).isInstanceOf(IllegalStateException.class);

        TripDocumentProperties shortKey = new TripDocumentProperties();
        shortKey.setEncryptionKey(Base64.getEncoder().encodeToString(new byte[16]));
        assertThat(new TripDocumentCipher(shortKey).available()).isFalse();
    }

    private static TripDocument doc(UUID owner, String visibility) {
        UUID id = UUID.randomUUID();
        return TripDocument.builder().id(id).tripId(TRIP).ownerId(owner).type("FLIGHT").title("t")
                .visibility(visibility).objectKey("trip-documents/" + TRIP + "/" + id + ".bin")
                .contentType("application/pdf").sizeBytes(10).build();
    }
}
