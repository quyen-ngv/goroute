package com.ds.goroute.service.tripdocument;

import com.ds.goroute.config.TripDocumentProperties;
import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * Encrypts trip document files before they reach the bucket, which is public-read behind nginx
 * (architecture/media-storage.md). AES-256-GCM; a stored file is {@code GRD1 | 12-byte IV |
 * ciphertext+tag}, and the document id is bound in as associated data, so a file copied onto
 * another document's key does not open.
 */
@Slf4j
@Component
public class TripDocumentCipher {

    private static final byte[] MAGIC = "GRD1".getBytes(StandardCharsets.US_ASCII);
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public TripDocumentCipher(TripDocumentProperties properties) {
        this.key = parseKey(properties.getEncryptionKey());
        if (key == null) {
            log.warn("Trip documents: goroute.trip-documents.encryption-key (GOROUTE_TRIP_DOCUMENTS_KEY) is not set "
                    + "or not 32 bytes of base64; uploads and downloads answer 503");
        }
    }

    /** False when no usable key is configured. */
    public boolean available() {
        return key != null;
    }

    public byte[] encrypt(byte[] plain, String documentId) {
        SecretKeySpec usable = requireKey();
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, usable, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(documentId.getBytes(StandardCharsets.US_ASCII));
            byte[] sealed = cipher.doFinal(plain);
            byte[] out = new byte[MAGIC.length + IV_BYTES + sealed.length];
            System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
            System.arraycopy(iv, 0, out, MAGIC.length, IV_BYTES);
            System.arraycopy(sealed, 0, out, MAGIC.length + IV_BYTES, sealed.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Trip document encryption failed", e);
        }
    }

    public byte[] decrypt(byte[] stored, String documentId) {
        SecretKeySpec usable = requireKey();
        if (stored == null || stored.length < MAGIC.length + IV_BYTES + TAG_BITS / 8
                || !Arrays.equals(Arrays.copyOf(stored, MAGIC.length), MAGIC)) {
            throw new IllegalStateException("Not a stored trip document");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, usable,
                    new GCMParameterSpec(TAG_BITS, stored, MAGIC.length, IV_BYTES));
            cipher.updateAAD(documentId.getBytes(StandardCharsets.US_ASCII));
            return cipher.doFinal(stored, MAGIC.length + IV_BYTES, stored.length - MAGIC.length - IV_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Trip document could not be decrypted", e);
        }
    }

    private SecretKeySpec requireKey() {
        if (key == null) {
            throw new BusinessException(ErrorConstant.TRIP_DOCUMENTS_STORAGE_UNAVAILABLE,
                    "Trip documents are not available on this server yet");
        }
        return key;
    }

    static SecretKeySpec parseKey(String base64) {
        if (base64 == null || base64.isBlank()) return null;
        try {
            byte[] bytes = Base64.getDecoder().decode(base64.trim());
            return bytes.length == 32 ? new SecretKeySpec(bytes, "AES") : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
