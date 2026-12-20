package com.ds.goroute.service.notification;

import com.ds.goroute.entity.Trip;
import com.ds.goroute.entity.TripMember;
import com.ds.goroute.entity.TripNoteTodoAssignee;
import com.ds.goroute.entity.TripNoteTodoItem;
import com.ds.goroute.repository.TripMemberRepository;
import com.ds.goroute.repository.TripNoteTodoRepository;
import com.ds.goroute.repository.TripRepository;
import com.ds.goroute.type.MemberStatus;
import com.ds.goroute.type.NotificationType;
import com.ds.goroute.type.TripStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * TODO_REMINDER: an open todo item whose reminder time has come is pushed once to the people it is
 * assigned to, or to everyone on the trip when nobody is. A reminder that came more than
 * {@link #DELIVERY_GRACE} ago (the server was down) is skipped rather than sent late; one moved
 * to a new time is a new delivery.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TodoReminderService {

    static final Duration DELIVERY_GRACE = Duration.ofMinutes(10);

    private final TripNoteTodoRepository todos;
    private final TripRepository trips;
    private final TripMemberRepository members;
    private final ScheduledNotificationSender sender;

    public int sendDue(Instant now) {
        OffsetDateTime to = now.atOffset(ZoneOffset.UTC);
        List<TripNoteTodoItem> due = todos.findDueReminders(to.minus(DELIVERY_GRACE), to);
        if (due.isEmpty()) return 0;
        Map<UUID, Set<UUID>> assignees = todos.findAssignees(due.stream().map(TripNoteTodoItem::getId).toList())
                .stream().collect(Collectors.groupingBy(TripNoteTodoAssignee::getItemId,
                        Collectors.mapping(TripNoteTodoAssignee::getUserId, Collectors.toSet())));
        Map<UUID, Trip> tripById = new HashMap<>();
        int delivered = 0;
        for (TripNoteTodoItem item : due) {
            try {
                Trip trip = tripById.computeIfAbsent(item.getTripId(), id -> trips.findById(id).orElse(null));
                if (trip == null || trip.getStatus() == TripStatus.CANCELLED) continue;
                Set<UUID> recipients = assignees.getOrDefault(item.getId(), Set.of());
                if (recipients.isEmpty()) recipients = everyone(trip);
                Map<String, Object> data = new HashMap<>();
                data.put("tripName", trip.getName());
                data.put("todoText", item.getText());
                data.put("noteId", item.getNoteId().toString());
                data.put("todoItemId", item.getId().toString());
                data.put("deepLink", "/trip/" + trip.getId() + "/notes");
                String key = String.join(":", trip.getId().toString(), NotificationType.TODO_REMINDER.name(),
                        item.getId().toString(), String.valueOf(item.getRemindAt().toEpochSecond()));
                for (UUID recipient : recipients) {
                    if (sender.sendOnce(recipient, trip.getId(), NotificationType.TODO_REMINDER, key,
                            item.getRemindAt().atZoneSameInstant(ZoneOffset.UTC), data)) {
                        delivered++;
                    }
                }
            } catch (RuntimeException e) {
                log.error("Todo reminder failed for item {}", item.getId(), e);
            }
        }
        return delivered;
    }

    private Set<UUID> everyone(Trip trip) {
        Set<UUID> out = new LinkedHashSet<>();
        if (trip.getOwnerId() != null) out.add(trip.getOwnerId());
        for (TripMember member : members.findByTripId(trip.getId())) {
            if (member.getUserId() != null && member.getStatus() == MemberStatus.ACCEPTED) out.add(member.getUserId());
        }
        return out;
    }
}
