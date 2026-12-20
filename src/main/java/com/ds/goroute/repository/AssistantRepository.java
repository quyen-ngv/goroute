package com.ds.goroute.repository;

import com.ds.goroute.entity.AssistantHistoryMessage;
import com.ds.goroute.entity.AssistantProposal;
import com.ds.goroute.entity.AssistantTurn;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence of Pengoo's turns and proposals (V228). */
public interface AssistantRepository {

    void insertTurn(AssistantTurn turn);

    Optional<AssistantTurn> findTurn(UUID turnId);

    /** Row-locks the turn for the rest of the transaction. */
    Optional<AssistantTurn> lockTurn(UUID turnId);

    Optional<AssistantTurn> findRunningTurn(UUID conversationId);

    Optional<AssistantTurn> findNextQueuedTurn(UUID conversationId);

    boolean hasOpenTurn(UUID conversationId);

    /** The asker has a question queued or running in another conversation. */
    boolean hasOpenTurnOfUserElsewhere(UUID userId, UUID conversationId);

    boolean markTurnRunning(UUID turnId, LocalDateTime startedAt);

    boolean appendTurnStep(UUID turnId, String stepAsJsonArray);

    boolean completeTurn(UUID turnId, UUID replyMessageId, Integer inputTokens, Integer outputTokens,
                         LocalDateTime finishedAt);

    boolean failTurn(UUID turnId, String error, UUID replyMessageId, LocalDateTime finishedAt);

    List<UUID> findStaleTurnIds(LocalDateTime runningBefore, LocalDateTime queuedBefore, int limit);

    /** Recent readable lines before a sequence number, oldest first. */
    List<AssistantHistoryMessage> findRecentMessages(UUID conversationId, long beforeSequence, int limit);

    Optional<AssistantHistoryMessage> findMessage(UUID messageId);

    Optional<UUID> findMessageSender(UUID messageId);

    Optional<Long> findMessageSequence(UUID messageId);

    void insertProposal(AssistantProposal proposal);

    Optional<AssistantProposal> findProposal(UUID proposalId);

    Optional<AssistantProposal> lockProposal(UUID proposalId);

    /** @param createdTripId NEW_TRIP: the trip applying created; null leaves the proposal's trip as it is */
    boolean resolveProposal(UUID proposalId, String status, UUID resolvedBy, LocalDateTime resolvedAt,
                            UUID resultActivityId, String failureReason, UUID createdTripId);

    void updateProposalPayload(UUID proposalId, String payload);

    /** APPLIED to UNDONE; false when the proposal was not applied (another person undid it first). */
    boolean undoProposal(UUID proposalId, UUID undoneBy, LocalDateTime undoneAt);

    /** NEW_TRIP and PLAN_DAYS proposals shown under the given messages. */
    List<AssistantProposal> findPlanProposalsOfMessages(List<UUID> messageIds);

    void attachProposalsToMessage(UUID turnId, UUID messageId);

    /** Pengoo's running notes for a conversation, if it kept any. */
    Optional<String> findMemory(UUID conversationId);

    void saveMemory(UUID conversationId, String content, UUID turnId, LocalDateTime updatedAt);

    /** What Pengoo keeps about a person across their 1:1 threads (V261), one fact per line. */
    Optional<String> findProfile(UUID userId);

    /** Replaces the person's profile; {@code turnId} is null when they edited it themselves. */
    void saveProfile(UUID userId, String content, UUID turnId, LocalDateTime updatedAt);

    void deleteProfile(UUID userId);
}
