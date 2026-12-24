package com.ds.goroute.service.moderation;

import com.ds.goroute.entity.ContentTakedown;
import com.ds.goroute.entity.ModerationAppeal;
import com.ds.goroute.entity.User;
import com.ds.goroute.repository.ModerationFlagRepository;
import com.ds.goroute.repository.UserRepository;
import com.ds.goroute.service.NotificationService;
import com.ds.goroute.service.notification.NotificationMessage;
import com.ds.goroute.service.notification.NotificationTemplateRenderer;
import com.ds.goroute.service.notification.TakedownReasonLabels;
import com.ds.goroute.type.ModeratedContentType;
import com.ds.goroute.type.NotificationType;
import com.ds.goroute.type.TakedownReason;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Tells an author that moderation hid their content, and what came of their appeal
 * (E10-S03.3, S03.6). Every takedown path calls this instead of writing its own notice.
 *
 * <p>Runs after the moderation decision commits, in a transaction of its own, and a failure is
 * logged and dropped: a notice must never undo a takedown (the old in-transaction
 * {@code try/catch} could, B43), and the takedown row it reads must be the committed one.
 *
 * <p>The data carries {@code title}/{@code body} pre-rendered in the author's language, because an
 * app that does not know these types shows exactly those two fields, and no {@code deepLink}: an
 * older app follows a push deep link even for a type it does not know, into a route it lacks.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ModerationNotifier {

    public static final String KEY_TAKEDOWN_ID = "takedownId";
    public static final String KEY_REASON_CODE = "reasonCode";

    private final ModerationFlagRepository flagRepository;
    private final UserRepository userRepository;
    private final NotificationTemplateRenderer templateRenderer;
    private final NotificationService notificationService;
    private final PlatformTransactionManager transactionManager;

    /**
     * The content of type {@code contentType} was just taken down. Reads the takedown row after
     * commit (an upsert keeps the first row's id) and skips it when nobody owns it or it was
     * restored in the meantime.
     */
    public void contentHidden(ModeratedContentType contentType, UUID contentId, UUID actorId) {
        afterCommit(() -> flagRepository.findTakedown(contentType.name(), contentId)
                .filter(takedown -> takedown.getOwnerId() != null && takedown.getRestoredAt() == null)
                .ifPresent(takedown -> send(takedown, NotificationType.MODERATION_CONTENT_HIDDEN, null, actorId)),
                contentId);
    }

    /** An operator decided the author's appeal; {@code restored} when the content is back. */
    public void appealDecided(ModerationAppeal appeal, ContentTakedown takedown, boolean restored,
                              String decisionNote, UUID reviewerId) {
        NotificationType type = restored
                ? NotificationType.MODERATION_APPEAL_ACCEPTED
                : NotificationType.MODERATION_APPEAL_REJECTED;
        afterCommit(() -> send(takedown, type, decisionNote, reviewerId), appeal.getContentId());
    }

    void send(ContentTakedown takedown, NotificationType type, String decisionNote, UUID actorId) {
        String language = userRepository.findById(takedown.getOwnerId()).map(User::getLanguage).orElse(null);
        TakedownReason reason = TakedownReason.resolve(takedown.getReasonCode(), takedown.getCategory());
        Map<String, Object> data = new HashMap<>();
        data.put(KEY_TAKEDOWN_ID, takedown.getId().toString());
        data.put("contentType", takedown.getContentType().name());
        data.put("contentId", takedown.getContentId().toString());
        data.put(KEY_REASON_CODE, reason.name());
        if (decisionNote != null && !decisionNote.isBlank()) {
            data.put("decisionNote", decisionNote.trim());
        }
        NotificationMessage message = templateRenderer.render(type, data, language);
        data.put("title", message.title());
        data.put("body", type == NotificationType.MODERATION_CONTENT_HIDDEN
                ? TakedownReasonLabels.reasonLine(reason.name(), language) + oldAppNote(takedown.getAuthorNote())
                : message.body() + oldAppNote(decisionNote));
        notificationService.createNotification(takedown.getOwnerId(), null, type, message.title(),
                message.body(), data, actorId);
    }

    /** Older apps cannot open the takedown screen, so their one line carries the note too. */
    private static String oldAppNote(String note) {
        return note == null || note.isBlank() ? "" : " — " + note.trim();
    }

    private void afterCommit(Runnable step, UUID contentId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            runLogged(step, contentId, false);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                runLogged(step, contentId, true);
            }
        });
    }

    private void runLogged(Runnable step, UUID contentId, boolean ownTransaction) {
        try {
            if (ownTransaction) {
                TransactionTemplate own = new TransactionTemplate(transactionManager);
                own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                own.executeWithoutResult(status -> step.run());
            } else {
                step.run();
            }
        } catch (RuntimeException exception) {
            // A missing notice is a support ticket; an undone takedown is a leak.
            log.warn("Could not send a moderation notice for content {}: {}", contentId,
                    exception.getMessage(), exception);
        }
    }
}
