/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import tiei.ajp.project.model.EntryQueueRequest;

/**
 * Keeps scan order and the indexes used to admit waiting vehicles and open entry barriers.
 */
public class ParkingEntryQueue {
    private final List<EntryQueueRequest> requests = new ArrayList<>();
    private final Set<String> waitingPlates = new HashSet<>();
    private final Map<Long, Integer> waiting = new LinkedHashMap<>();
    private final Map<Long, EntryQueueRequest> reserved = new HashMap<>();
    private long nextRequestId = 1;

    long nextRequestId() {
        return nextRequestId++;
    }

    List<EntryQueueRequest> requests() {
        return List.copyOf(requests);
    }

    EntryQueueRequest lastRequest() {
        return requests.getLast();
    }

    List<EntryQueueRequest> reserved() {
        if (reserved.size() <= 1) return List.copyOf(reserved.values());
        return reserved.values().stream().sorted(Comparator.comparingLong(EntryQueueRequest::id)).toList();
    }

    boolean hasWaitingRequests() {
        return !waiting.isEmpty();
    }

    boolean waiting(String plate) {
        return waitingPlates.contains(plate);
    }

    void add(EntryQueueRequest entry, boolean hasReservation) {
        if (entry.waiting()) {
            waitingPlates.add(entry.request().licensePlate());
            waiting.put(entry.id(), requests.size());
        } else if (hasReservation) {
            reserved.put(entry.sessionId(), entry);
        }
        requests.add(entry);
    }

    void assignWaiting(Instant at, Function<EntryQueueRequest, Long> reserve) {
        var iterator = waiting.values().iterator();
        while (iterator.hasNext()) {
            int index = iterator.next();
            EntryQueueRequest entry = requests.get(index);
            if (entry.requestedAt().isAfter(at)) continue;
            Long session = reserve.apply(entry);
            if (session == null) continue;
            var assigned = entry.assign(session, at);
            requests.set(index, assigned);
            reserved.put(session, assigned);
            waitingPlates.remove(entry.request().licensePlate());
            iterator.remove();
        }
    }

    void entered(long session) {
        reserved.remove(session);
    }

    void clear() {
        requests.clear();
        waitingPlates.clear();
        waiting.clear();
        reserved.clear();
    }
}
