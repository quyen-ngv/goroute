package com.ds.goroute.service;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;

public interface StorageService {
    String uploadFile(String fileName, InputStream inputStream, String contentType, long contentLength);
    String uploadFileFromUrl(String fileUrl, String fileName);
    String uploadFileFromUrl(String fileUrl, String fileName, String bearerToken);
    String uploadBytes(byte[] data, String fileName, String contentType);
    void deleteFile(String fileUrl);
    void deleteFiles(List<String> fileUrls);
    /** Objects under a prefix, each with the time it was written. */
    List<StoredObject> listObjects(String prefix);
    void copyObjectKeys(List<String> keys, String targetPrefix);
    void deleteObjectKeys(List<String> keys);
    String extractObjectKey(String fileUrl);
    /** The public URL an object stored under {@code key} is served from. */
    String urlFor(String key);
    /** An object's bytes, read from the bucket by key; null when there is no such object. */
    byte[] readObject(String key);

    /**
     * The first {@code maxBytes} of an object (the whole object when it is shorter); null when
     * there is no such object. For reading a file's header without downloading the file.
     */
    default byte[] readObjectHead(String key, int maxBytes) {
        byte[] bytes = readObject(key);
        return bytes == null || bytes.length <= maxBytes ? bytes : java.util.Arrays.copyOf(bytes, maxBytes);
    }

    /**
     * Downloads a public HTTPS file without storing it, through the same SSRF guard as
     * {@link #uploadFileFromUrl}: HTTPS only, every redirect re-checked against private and
     * reserved addresses, size and timeouts from {@code goroute.remote-file-download}.
     *
     * @throws IllegalArgumentException when the URL is refused or the download fails
     */
    DownloadedFile downloadPublicFile(String fileUrl);

    /** Bytes of a downloaded file and the content type the server reported (may be unreliable). */
    record DownloadedFile(byte[] bytes, String contentType) {
    }

    /**
     * One page of the objects under a prefix, in key order, starting after {@code startAfter}
     * (exclusive; null starts at the beginning). At most {@code limit} entries, capped at 1000.
     */
    List<ObjectEntry> listObjectPage(String prefix, String startAfter, int limit);

    /** An object key and its size in bytes. */
    record ObjectEntry(String key, long size) {
    }

    /** One stored object: where it lives and when it was last written. */
    record StoredObject(String key, Instant lastModified) {
    }
}
