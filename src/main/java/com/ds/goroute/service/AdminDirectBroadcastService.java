package com.ds.goroute.service;

import com.ds.goroute.constant.ErrorConstant;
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
import com.ds.goroute.type.BusinessConfigKey;
import com.ds.goroute.type.MarketplaceConversationType;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends one direct message from a chosen account to everyone that account has no 1:1 thread
 * with yet (console page "Nhắn tin hàng loạt").
 *
 * <p>Each recipient goes through the ordinary chat path ({@link MarketplaceChatService#start}
 * then {@link MarketplaceChatService#send}), one transaction per person, so they get the same
 * thread, inbox update, realtime event and push as a message typed in the app. It runs on its
 * own single thread, one broadcast at a time; progress lives in memory (the backend is a single
 * instance) and a restart stops the run — starting again only reaches the people not yet sent to,
 * because they now have a thread.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminDirectBroadcastService {

    /** Pause between recipients, so a large run does not crowd out live chat and push traffic. */
    private static final long PAUSE_MS = 100;

    private final AdminDirectBroadcastMapper mapper;
    private final UserRepository userRepository;
    private final MarketplaceChatService chatService;
    private final BusinessConfigService businessConfig;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "admin-direct-broadcast");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Run current;

    public AdminDirectBroadcastPreviewResponse preview(String senderUsername) {
        User sender = sender(senderUsername);
        return AdminDirectBroadcastPreviewResponse.builder()
                .senderId(sender.getId())
                .senderUsername(sender.getUsername())
                .senderName(sender.getFullName())
                .senderAvatarUrl(sender.getAvatarUrl())
                .recipientCount(mapper.countRecipients(sender.getId()))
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
        List<UUID> recipients = mapper.findRecipientIds(sender.getId());
        if (recipients.isEmpty()) {
            throw new BusinessException(ErrorConstant.BAD_REQUEST, "Nobody left to message from this account");
        }
        Run run = new Run(sender, request.getContent().trim(), recipients.size());
        current = run;
        log.info("Admin {} started a direct broadcast from {} to {} people", adminUserId, sender.getUsername(), recipients.size());
        worker.submit(() -> deliver(run, recipients));
        return run.snapshot();
    }

    public AdminDirectBroadcastStatusResponse status() {
        Run run = current;
        return run == null ? AdminDirectBroadcastStatusResponse.builder().build() : run.snapshot();
    }

    private void deliver(Run run, List<UUID> recipients) {
        String clientMessageId = "admin-broadcast-" + run.id;
        try {
            for (UUID recipient : recipients) {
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

    private static final class Run {
        final UUID id = UUID.randomUUID();
        final User sender;
        final String content;
        final int total;
        final AtomicInteger sent = new AtomicInteger();
        final AtomicInteger failed = new AtomicInteger();
        final LocalDateTime startedAt = LocalDateTime.now();
        volatile LocalDateTime finishedAt;
        volatile String lastError;

        Run(User sender, String content, int total) {
            this.sender = sender;
            this.content = content;
            this.total = total;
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
