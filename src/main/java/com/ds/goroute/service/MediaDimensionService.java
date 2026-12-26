package com.ds.goroute.service;

import com.ds.goroute.entity.MediaAsset;
import com.ds.goroute.mapper.MediaAssetMapper;
import com.ds.goroute.utils.ImageDimensions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Fills {@code media_assets.width/height} for rows the app did not measure, by reading each
 * file's header from storage. The app reserves a photo's final shape from these before the photo
 * loads; without them a card changes height when the photo arrives and the feed jumps.
 *
 * <p>A video is measured by its still frame, which is what the cards draw.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class MediaDimensionService {

    /** Enough for the header of nearly every file; the rest are read whole. */
    private static final int HEAD_BYTES = 256 * 1024;

    private final MediaAssetMapper mediaAssetMapper;
    private final StorageService storageService;

    /**
     * Measures up to {@code limit} pending rows, newest first.
     *
     * @return how many rows left the queue (measured, or marked as not measurable)
     */
    public int measurePending(int limit) {
        List<MediaAsset> pending = mediaAssetMapper.selectPendingDimensions(limit);
        int done = 0;
        for (MediaAsset asset : pending) {
            ImageDimensions.Size size;
            try {
                size = measure(asset);
            } catch (RuntimeException storageFailure) {
                // Storage is unreachable or slow: leave this row and the rest for the next run.
                log.warn("Media dimension read failed for asset {}: {}", asset.getId(), storageFailure.getMessage());
                break;
            }
            mediaAssetMapper.updateDimensions(asset.getId(),
                    size == null ? null : size.width(),
                    size == null ? null : size.height());
            done++;
        }
        return done;
    }

    /** The size of the picture a card draws for this row; null when it cannot be read. */
    private ImageDimensions.Size measure(MediaAsset asset) {
        boolean video = "VIDEO".equalsIgnoreCase(asset.getMediaType());
        String key = storageService.extractObjectKey(video ? asset.getThumbnailUrl() : asset.getUrl());
        if (key == null || key.isBlank()) return null;

        byte[] head = storageService.readObjectHead(key, HEAD_BYTES);
        if (head == null) return null;
        ImageDimensions.Size size = ImageDimensions.read(head);
        if (size != null || head.length < HEAD_BYTES) return size;
        // The header ran past the first part (a large EXIF block, or a WebP's trailing EXIF).
        return ImageDimensions.read(storageService.readObject(key));
    }
}
