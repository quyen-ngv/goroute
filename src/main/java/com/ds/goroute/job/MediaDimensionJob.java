package com.ds.goroute.job;

import com.ds.goroute.service.MediaDimensionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Measures the pixel size of media that has none: uploads that did not carry one (review photos,
 * trip memories, older app versions) and the backlog from before the columns existed (V311).
 * Newest first, so what is on the feed now is measured before the archive.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MediaDimensionJob {

    private static final int BATCH_SIZE = 100;

    private final MediaDimensionService mediaDimensionService;

    @Scheduled(fixedDelayString = "${goroute.jobs.media-dimension-delay-ms:20000}",
            initialDelayString = "${goroute.jobs.media-dimension-initial-delay-ms:90000}")
    public void measure() {
        try {
            int measured = mediaDimensionService.measurePending(BATCH_SIZE);
            if (measured > 0) {
                log.info("Measured the size of {} media files", measured);
            }
        } catch (Exception exception) {
            log.error("Media dimension job failed: {}", exception.getMessage(), exception);
        }
    }
}
