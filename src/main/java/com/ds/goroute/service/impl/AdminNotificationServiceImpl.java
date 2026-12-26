package com.ds.goroute.service.impl;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.AdminBroadcastNotificationRequest;
import com.ds.goroute.dto.request.AdminNotificationAudienceRequest;
import com.ds.goroute.dto.response.AdminNotificationAudienceResponse;
import com.ds.goroute.dto.response.AdminNotificationBroadcastStatusResponse;
import com.ds.goroute.dto.response.AdminNotificationHistoryResponse;
import com.ds.goroute.dto.response.AdminNotificationRecipientResponse;
import com.ds.goroute.dto.response.AdminPushNotificationResponse;
import com.ds.goroute.dto.response.PageResponse;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.AdminNotificationMapper;
import com.ds.goroute.service.AdminAudienceFilter;
import com.ds.goroute.service.AdminNotificationService;
import com.ds.goroute.service.NotificationService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A send runs in the background on its own single thread, one at a time: thousands of pushes take
 * minutes, far past the proxy's 60 s limit on a request. Progress lives in memory (the backend is a
 * single instance); a restart stops the run, and sending again would reach the same people twice.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminNotificationServiceImpl implements AdminNotificationService {

    /** A send larger than this is refused rather than run: narrow the segment instead. */
    private static final int MAX_RECIPIENTS_PER_SEND = 5000;
    private static final int MAX_SAMPLE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 100;
    /** In every row of one send, so the history shows one line however long the send took. */
    private static final String BROADCAST_ID = "broadcastId";

    private final AdminNotificationMapper adminNotificationMapper;
    private final NotificationService notificationService;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "admin-notification-broadcast");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Run current;

    @Override
    public AdminNotificationAudienceResponse previewAudience(AdminNotificationAudienceRequest request, int sampleSize) {
        AdminAudienceFilter filter = AdminAudienceFilter.of(request);
        String audience = filter.audience().name();
        Integer withinDays = filter.withinDays();
        List<UUID> userIds = filter.userIds();
        int safeSample = Math.min(Math.max(sampleSize, 1), MAX_SAMPLE_SIZE);

        /* The preview always reports both numbers: the operator needs to see how much of the
         * segment is unreachable by push before deciding to send. */
        long totalCount = adminNotificationMapper.countAudience(audience, userIds, withinDays, false);
        long deliverableCount = adminNotificationMapper.countAudience(audience, userIds, withinDays, true);

        boolean onlyWithDevice = Boolean.TRUE.equals(request.getOnlyWithDevice());
        List<AdminNotificationRecipientResponse> sample = adminNotificationMapper.findAudienceRecipients(
                audience, userIds, withinDays, onlyWithDevice, safeSample, 0);

        return AdminNotificationAudienceResponse.builder()
                .totalCount(totalCount)
                .deliverableCount(deliverableCount)
                .sample(sample)
                .build();
    }

    @Override
    public synchronized AdminNotificationBroadcastStatusResponse broadcast(AdminBroadcastNotificationRequest request) {
        if (current != null && current.finishedAt == null) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,
                    "Đang có một đợt thông báo được gửi. Hãy chờ đợt đó xong.");
        }
        AdminAudienceFilter filter = AdminAudienceFilter.of(request.getAudience());
        /* A send defaults to device holders only: a row nobody can be told about is not a send. */
        boolean onlyWithDevice = !Boolean.FALSE.equals(request.getAudience().getOnlyWithDevice());

        /* One more than the limit is enough to know the segment is too large. */
        List<UUID> recipients = adminNotificationMapper.findAudienceUserIds(filter.audience().name(),
                filter.userIds(), filter.withinDays(), onlyWithDevice, MAX_RECIPIENTS_PER_SEND + 1);
        if (recipients.isEmpty()) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS,
                    "Không có người dùng nào khớp với nhóm đã chọn");
        }
        if (recipients.size() > MAX_RECIPIENTS_PER_SEND) {
            throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, String.format(
                    "Nhóm vượt giới hạn %d người cho một lần gửi. Hãy thu hẹp nhóm.", MAX_RECIPIENTS_PER_SEND));
        }

        log.info("Admin announcement '{}' to audience {} resolved to {} recipients",
                request.getTitle(), filter.audience(), recipients.size());

        Run run = new Run(request.getTitle(), recipients.size());
        current = run;
        worker.submit(() -> deliver(run, request, recipients));
        return run.snapshot();
    }

    @Override
    public AdminNotificationBroadcastStatusResponse broadcastStatus() {
        Run run = current;
        return run == null ? AdminNotificationBroadcastStatusResponse.builder().build() : run.snapshot();
    }

    /** One person at a time: each push is a blocking call to Firebase, which paces the run by itself. */
    private void deliver(Run run, AdminBroadcastNotificationRequest request, List<UUID> recipients) {
        Map<String, Object> data = new HashMap<>();
        if (request.getData() != null) data.putAll(request.getData());
        data.put(BROADCAST_ID, run.id.toString());
        try {
            for (UUID recipient : recipients) {
                if (Thread.currentThread().isInterrupted()) {
                    run.lastError = "Stopped";
                    break;
                }
                try {
                    AdminPushNotificationResponse result = notificationService.sendAdminPushNotificationToUsers(
                            List.of(recipient),
                            request.getTitle(),
                            request.getBody(),
                            blankToNull(request.getDeepLink()),
                            data,
                            blankToNull(request.getImageUrl()),
                            request.getPriority());
                    if (result.getSuccessCount() > 0) run.sent.incrementAndGet();
                    else if (result.getNoDeviceCount() > 0) run.noDevice.incrementAndGet();
                    else run.failed.incrementAndGet();
                } catch (Exception exception) {
                    run.failed.incrementAndGet();
                    run.lastError = exception.getMessage();
                    log.warn("Admin announcement to {} failed: {}", recipient, exception.getMessage());
                }
            }
        } finally {
            run.finishedAt = LocalDateTime.now();
            log.info("Admin announcement '{}' finished: {} sent, {} without device, {} failed of {}",
                    run.title, run.sent.get(), run.noDevice.get(), run.failed.get(), run.total);
        }
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    @Override
    public PageResponse<AdminNotificationRecipientResponse> searchRecipients(String search, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String keyword = blankToNull(search);
        return PageResponse.of(
                adminNotificationMapper.searchRecipients(keyword, safeSize, safePage * safeSize),
                adminNotificationMapper.countSearchRecipients(keyword),
                safePage,
                safeSize);
    }

    @Override
    public PageResponse<AdminNotificationHistoryResponse> history(String search, String sort, boolean descending, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        String keyword = blankToNull(search);
        return PageResponse.of(
                adminNotificationMapper.findHistory(keyword, sort, descending, safeSize, safePage * safeSize),
                adminNotificationMapper.countHistory(keyword),
                safePage,
                safeSize);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static final class Run {
        final UUID id = UUID.randomUUID();
        final String title;
        final int total;
        final AtomicInteger sent = new AtomicInteger();
        final AtomicInteger noDevice = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final LocalDateTime startedAt = LocalDateTime.now();
        volatile LocalDateTime finishedAt;
        volatile String lastError;

        Run(String title, int total) {
            this.title = title;
            this.total = total;
        }

        AdminNotificationBroadcastStatusResponse snapshot() {
            return AdminNotificationBroadcastStatusResponse.builder()
                    .running(finishedAt == null)
                    .title(title)
                    .total(total)
                    .sent(sent.get())
                    .noDevice(noDevice.get())
                    .failed(failed.get())
                    .startedAt(startedAt)
                    .finishedAt(finishedAt)
                    .lastError(lastError)
                    .build();
        }
    }
}
