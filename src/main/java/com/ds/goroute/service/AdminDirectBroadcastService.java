package com.ds.goroute.service;

import com.ds.goroute.constant.ErrorConstant;
import com.ds.goroute.dto.request.AdminDirectBroadcastPreviewRequest;
import com.ds.goroute.dto.request.AdminDirectBroadcastRequest;
import com.ds.goroute.dto.request.SendMarketplaceMessageRequest;
import com.ds.goroute.dto.request.StartMarketplaceConversationRequest;
import com.ds.goroute.dto.response.AdminDirectBroadcastPreviewResponse;
import com.ds.goroute.dto.response.AdminDirectBroadcastStatusResponse;
import com.ds.goroute.dto.response.MarketplaceConversationResponse;
import com.ds.goroute.entity.User;
import com.ds.goroute.exception.BusinessException;
import com.ds.goroute.mapper.AdminDirectBroadcastMapper;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.type.AdminDirectContactFilter;
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.MarketplaceConversationType;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends one direct message from a chosen account to a segment of users, narrowed by when that
 * account last wrote to each of them (console page "Nhắn tin hàng loạt").
 *
 * <p>Each recipient goes through the ordinary chat path ({@link MarketplaceChatService#start}
 * then {@link MarketplaceChatService#send}), one transaction per person, so they get the same
 * thread, inbox update, realtime event and push as a message typed in the app. It runs on its
 * own single thread, one broadcast at a time, and waits whenever the push queue it shares with live
 * chat fills up. Progress lives in memory (the backend is a single instance) and a restart stops
 * the run — starting again only reaches the people not yet sent to, because every
 * {@link AdminDirectContactFilter} leaves out someone the account has just written to.
 */
@Service
@Slf4j
public class AdminDirectBroadcastService {

    /** Pause between recipients, so a large run does not crowd out live chat and push traffic. */
    private static final long PAUSE_MS = 100;
    /** Pushes waiting for a thread above which the run holds back, so chat pushes stay quick. */
    private static final int MAX_QUEUED_PUSHES = 20;

    private final AdminDirectBroadcastMapper mapper;
    private final UserRepository userRepository;
    private final MarketplaceChatService chatService;
    private final BusinessConfigService businessConfig;
    private final ThreadPoolTaskExecutor notificationExecutor;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "admin-direct-broadcast");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Run current;

    public AdminDirectBroadcastService(AdminDirectBroadcastMapper mapper,
                                       UserRepository userRepository,
                                       MarketplaceChatService chatService,
                                       BusinessConfigService businessConfig,
                                       @Qualifier("notificationExecutor") ThreadPoolTaskExecutor notificationExecutor) {
        this.mapper = mapper;
        this.userRepository = userRepository;
        this.chatService = chatService;
        this.businessConfig = businessConfig;
        this.notificationExecutor = notificationExecutor;
    }

    public AdminDirectBroadcastPreviewResponse preview(AdminDirectBroadcastPreviewRequest request) {
        User sender = sender(request.getSenderUsername());
        Recipients recipients = Recipients.of(sender.getId(), request);
        return AdminDirectBroadcastPreviewResponse.builder()
                .senderId(sender.getId())
                .senderUsername(sender.getUsername())
                .senderName(sender.getFullName())
                .senderAvatarUrl(sender.getAvatarUrl())
                .recipientCount(mapper.countRecipients(recipients.senderId, recipients.contactFilter.name(),
                        recipients.notMessagedDays, recipients.audience.audience().name(), recipients.audience.userIds(),
                        recipients.audience.withinDays(), recipients.onlyWithDevice))
                .build();
    }

    public synchronized AdminDirectBroadcastStatusResponse start(UUID adminUserId, AdminDirectBroadcastRequest request) {
        if (current != null && current.finishedAt == null) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "A broadcast is already running");
        }
        if (!businessConfig.getBoolean(BusinessConfigKey.CHAT_DIRECT_ENABLED)) {
            throw new BusinessException(ErrorConstant.CHAT_DIRECT_DISABLED);
        }
        User sender = sender(request.getSenderUsername());
        Recipients recipients = Recipients.of(sender.getId(), request);
        Run run = new Run(sender, request.getContent().trim());
        current = run;
        log.info("Admin {} started a direct broadcast from {} to {}, contact filter {} ({} days)", adminUserId,
                sender.getUsername(), recipients.audience.audience(), recipients.contactFilter, recipients.notMessagedDays);
        worker.submit(() -> deliver(run, recipients));
        return run.snapshot();
    }

    public AdminDirectBroadcastStatusResponse status() {
        Run run = current;
        return run == null ? AdminDirectBroadcastStatusResponse.builder().build() : run.snapshot();
    }

    private void deliver(Run run, Recipients recipients) {
        String clientMessageId = "admin-broadcast-" + run.id;
        try {
            // Resolved here, not in the request, so the console never waits for this query.
            List<UUID> recipientIds = mapper.findRecipientIds(recipients.senderId, recipients.contactFilter.name(),
                    recipients.notMessagedDays, recipients.audience.audience().name(), recipients.audience.userIds(),
                    recipients.audience.withinDays(), recipients.onlyWithDevice);
            run.total = recipientIds.size();
            for (UUID recipient : recipientIds) {
                while (notificationExecutor.getThreadPoolExecutor().getQueue().size() > MAX_QUEUED_PUSHES) {
                    Thread.sleep(PAUSE_MS);
                }
                try {
                    StartMarketplaceConversationRequest start = new StartMarketplaceConversationRequest();
                    start.setConversationType(MarketplaceConversationType.DIRECT);
                    start.setParticipantUserIds(List.of(recipient));
                    MarketplaceConversationResponse conversation = chatService.start(run.sender.getId(), start);
                    SendMarketplaceMessageRequest message = new SendMarketplaceMessageRequest();
                    message.setClientMessageId(clientMessageId);
                    message.setContent(run.content);
                    chatService.send(run.sender.getId(), conversation.getId(), message);
                    run.sent.incrementAndGet();
                } catch (Exception exception) {
                    run.failed.incrementAndGet();
                    run.lastError = exception.getMessage();
                    log.warn("Direct broadcast to {} failed: {}", recipient, exception.getMessage());
                }
                Thread.sleep(PAUSE_MS);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            run.lastError = "Stopped";
        } catch (Exception exception) {
            run.lastError = exception.getMessage();
            log.error("Direct broadcast from {} could not run", run.sender.getUsername(), exception);
        } finally {
            run.finishedAt = LocalDateTime.now();
            log.info("Direct broadcast from {} finished: {} sent, {} failed of {}",
                    run.sender.getUsername(), run.sent.get(), run.failed.get(), run.total);
        }
    }

    private User sender(String username) {
        User sender = userRepository.findByUsername(username == null ? "" : username.trim())
                .orElseThrow(() -> new BusinessException(ErrorConstant.USER_NOT_FOUND));
        if (!"ACTIVE".equals(sender.getAccountStatus())) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "The sender account is not active");
        }
        return sender;
    }

    @PreDestroy
    void shutdown() {
        worker.shutdownNow();
    }

    /** Who a run reaches, checked while the console is still waiting for an answer. */
    private record Recipients(UUID senderId, AdminDirectContactFilter contactFilter, Integer notMessagedDays,
                              AdminAudienceFilter audience, boolean onlyWithDevice) {

        static Recipients of(UUID senderId, AdminDirectBroadcastPreviewRequest request) {
            boolean needsDays = request.getContactFilter().requiresDays();
            if (needsDays && request.getNotMessagedDays() == null) {
                throw new BusinessException(ErrorConstant.INVALID_PARAMETERS, "notMessagedDays is required");
            }
            return new Recipients(senderId, request.getContactFilter(),
                    needsDays ? request.getNotMessagedDays() : null,
                    AdminAudienceFilter.of(request.getAudience()),
                    Boolean.TRUE.equals(request.getAudience().getOnlyWithDevice()));
        }
    }

    private static final class Run {
        final UUID id = UUID.randomUUID();
        final User sender;
        final String content;
        final AtomicInteger sent = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final LocalDateTime startedAt = LocalDateTime.now();
        /** Zero until the recipients are resolved. */
        volatile int total;
        volatile LocalDateTime finishedAt;
        volatile String lastError;

        Run(User sender, String content) {
            this.sender = sender;
            this.content = content;
        }

        AdminDirectBroadcastStatusResponse snapshot() {
            return AdminDirectBroadcastStatusResponse.builder()
                    .running(finishedAt == null)
                    .senderUsername(sender.getUsername())
                    .senderName(sender.getFullName())
                    .content(content)
                    .total(total)
                    .sent(sent.get())
                    .failed(failed.get())
                    .startedAt(startedAt)
                    .finishedAt(finishedAt)
                    .lastError(lastError)
                    .build();
        }
    }
}
