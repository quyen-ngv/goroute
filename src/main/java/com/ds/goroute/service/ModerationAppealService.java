package com.ds.goroute.service;

import com.ds.goroute.dto.request.CreateModerationAppealRequest;
import com.ds.goroute.dto.request.DecideModerationAppealRequest;
import com.ds.goroute.dto.response.AdminModerationAppealResponse;
import com.ds.goroute.dto.response.ModerationTakedownResponse;

import java.util.List;
import java.util.UUID;

/** What a takedown's author sees of it, their one appeal, and the console queue (E10-S03.6). */
public interface ModerationAppealService {

    /** The author's view; 404 for anyone else. */
    ModerationTakedownResponse takedownForAuthor(UUID userId, UUID takedownId);

    /** One appeal per takedown, while the content is still hidden. */
    ModerationTakedownResponse appeal(UUID userId, UUID takedownId, CreateModerationAppealRequest request);

    List<AdminModerationAppealResponse> queue(String status, int page, int size);

    long countQueue(String status);

    /** RESTORED brings the content back; UPHELD keeps it hidden. The author is told either way. */
    AdminModerationAppealResponse decide(UUID actorId, UUID appealId, DecideModerationAppealRequest request);
}
