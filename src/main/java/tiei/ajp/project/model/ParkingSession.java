/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.model;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Tracks one vehicle's parking visit from space allocation to confirmed exit.
 */
public class ParkingSession {
    public enum Status {
        RESERVED,   // Space reserved, awaiting entry
        ENTERED,    // Vehicle has entered and is driving to its space
        PARKED,     // Vehicle has parked, so billing starts
        LEFT_SPACE, // Vehicle has left the space and may repark or head to the exit
        AT_EXIT,    // Vehicle has reached the exit and is awaiting payment
        PAID,       // Payment confirmed, awaiting exit
        EXITED      // Vehicle has exited and the session is complete
    }

    private final long id;
    private final ParkingRequest request;
    private final Long userId;
    private final UserType userType;
    private final String credential;
    private final long spaceId;      // ID of the assigned space
    private final Instant reservedAt;
    private final List<SpaceOccupancy> occupancies = new ArrayList<>();
    private Status status = Status.RESERVED;
    private boolean assignedSpaceReleased;
    // An Instant records when an event occurred. The field is null until the event happens.
    private Instant enteredAt;       // Time the vehicle passed the entrance barrier
    private Instant arrivedAtExit;
    private String exitGateCode;
    private Instant paidAt;          // Time the simulated payment was confirmed
    private String paymentMethod;
    private Instant exitedAt;        // Time the vehicle passed the exit barrier
    private ParkingCharge settledCharge;
    private ParkingPenalty overstayPenalty;

    public ParkingSession(long id, String plate, long spaceId, Instant reservedAt) {
        this(id, plate, spaceId, reservedAt, null);
    }

    public ParkingSession(long id, String plate, long spaceId, Instant reservedAt, ParkingUser user) {
        this(id, spaceId, reservedAt, user, new ParkingRequest(plate));
    }

    public ParkingSession(long id, long spaceId, Instant reservedAt, ParkingUser user, ParkingRequest request) {
        this.id = id;
        this.request = Objects.requireNonNull(request);
        // Keep the type used for this visit even if the account changes later.
        this.userId = user == null ? null : user.id();
        this.userType = user == null ? UserType.OCCASIONAL : user.type();
        this.credential = user == null ? null : user.credential();
        this.spaceId = spaceId;
        this.reservedAt = Objects.requireNonNull(reservedAt);
    }

    /**
     * Records when the vehicle crosses the entrance.
     *
     * @param at the timestamp of the event or operation
     */
    public void confirmEntry(Instant at) {
        checkEvent(Status.RESERVED, reservedAt, at);
        enteredAt = at;
        status = Status.ENTERED;
    }

    /**
     * Starts an occupancy and determines correctness from the assigned space.
     *
     * @param observedSpaceId the space reported by the parking device
     * @param at              the timestamp of the event or operation
     */
    public void confirmParking(long observedSpaceId, Instant at) {
        confirmParking(observedSpaceId, at, observedSpaceId == spaceId);
    }

    /**
     * Starts an occupancy using the service's classification of the observed space.
     *
     * @param observedSpaceId the space reported by the parking device
     * @param at              the timestamp of the event or operation
     * @param correctlyParked whether the reported occupancy is considered correct
     */
    public void confirmParking(long observedSpaceId, Instant at, boolean correctlyParked) {
        if (correctlyParked && observedSpaceId != spaceId) {
            throw new IllegalArgumentException("Correct parking must be in the assigned space");
        }
        if (status == Status.LEFT_SPACE) {
            checkEvent(Status.LEFT_SPACE, leftSpaceAt(), at);
        } else {
            checkEvent(Status.ENTERED, enteredAt, at);
        }
        occupancies.add(new SpaceOccupancy(observedSpaceId, at, correctlyParked));
        status = Status.PARKED;
    }

    /**
     * Closes the current occupancy and releases the assignment after correct parking.
     *
     * @param at the timestamp of the event or operation
     */
    public void confirmSpaceDeparture(Instant at) {
        SpaceOccupancy occupancy = lastOccupancy();
        checkEvent(Status.PARKED, occupancy == null ? null : occupancy.parkedAt(), at);
        occupancy.leave(at);
        // After leaving the wrong space, the assigned space stays reserved until the vehicle leaves it or exits the facility.
        if (occupancy.correctlyParked()) {
            assignedSpaceReleased = true;
        }
        status = Status.LEFT_SPACE;
    }

    /**
     * Records arrival at the exit before settlement.
     *
     * @param at the timestamp of the event or operation
     */
    public void confirmExitArrival(Instant at) {
        confirmExitArrival(at, null);
    }

    public void confirmExitArrival(Instant at, String gateCode) {
        checkEvent(Status.LEFT_SPACE, leftSpaceAt(), at);
        arrivedAtExit = at;
        exitGateCode = gateCode;
        status = Status.AT_EXIT;
    }

    /**
     * Records payment and fills in the exit-arrival time if it has not been recorded.
     *
     * @param at the timestamp of the event or operation
     */
    public void confirmPayment(Instant at) {
        if (status == Status.LEFT_SPACE) {
            confirmExitArrival(at);
        }
        checkEvent(Status.AT_EXIT, arrivedAtExit, at);
        paidAt = at;
        status = Status.PAID;
    }

    /**
     * Records the simulated settlement and preserves the final charges for this visit.
     *
     * @param charge the amounts being settled
     * @param at     the settlement time
     */
    public void confirmSettlement(ParkingCharge charge, Instant at) {
        confirmSettlement(charge, at, null);
    }

    public void confirmSettlement(ParkingCharge charge, Instant at, String method) {
        Objects.requireNonNull(charge, "Parking charge is required");
        confirmPayment(at);
        settledCharge = charge;
        paymentMethod = method == null ? switch (charge.settlement()) {
            case ELECTRONIC_PAYMENT_AT_EXIT -> "UNSPECIFIED_ELECTRONIC_PAYMENT";
            case AUTOMATIC_DEBIT_PER_VISIT -> "AUTOMATIC_DEBIT";
            case MONTHLY_AUTOMATIC_DEBIT -> "MONTHLY_AUTOMATIC_DEBIT";
            case MONTHLY_PASS -> "MONTHLY_PASS";
        } : method;
    }

    public ParkingCharge settledCharge() {
        return settledCharge;
    }

    /**
     * Records the final crossing of the exit barrier.
     *
     * @param at the timestamp of the event or operation
     */
    public void confirmExit(Instant at) {
        checkEvent(Status.PAID, paidAt, at);
        exitedAt = at;
        status = Status.EXITED;
    }

    /**
     * Validates the required session status and chronological order.
     *
     * @param expected the session status required before the event
     * @param previous the time of the previous event
     * @param at       the timestamp of the event or operation
     */
    private void checkEvent(Status expected, Instant previous, Instant at) {
        // Each event requires a prior state and a timestamp no earlier than the previous event.
        if (status != expected) {
            throw new IllegalStateException("Expected " + expected + " but session is " + status);
        }
        if (at.isBefore(previous)) {
            throw new IllegalArgumentException("Event time precedes the previous event");
        }
    }

    /**
     * Checks whether the assigned space is still reserved for the session.
     *
     * @return whether the session holds its assigned space
     */
    public boolean holdsSpace() {
        return !assignedSpaceReleased && status != Status.EXITED;
    }

    /**
     * Restores the hold after the service has verified the assigned space is still available.
     */
    public void retainAssignedSpace() {
        assignedSpaceReleased = false;
    }

    /**
     * Adds the completed occupancy periods, excluding travel between spaces.
     *
     * @return the total time spent in parking spaces
     */
    public Duration billableDuration() {
        if (leftSpaceAt() == null || status == Status.PARKED) {
            throw new IllegalStateException("Vehicle has not left the parking space");
        }
        return occupiedDurationThrough(leftSpaceAt());
    }

    /**
     * Measures the portions of occupancy periods up to the supplied time.
     *
     * @param at the time through which parking is measured
     * @return the accumulated actual occupancy
     */
    public Duration occupiedDurationThrough(Instant at) {
        Duration total = Duration.ZERO;
        for (SpaceOccupancy occupancy : occupancies) {
            Instant end = occupancy.leftAt();
            if (end == null || end.isAfter(at)) {
                end = at;
            }
            if (end.isAfter(occupancy.parkedAt())) {
                total = total.plus(Duration.between(occupancy.parkedAt(), end));
            }
        }
        return total;
    }

    public ParkingPenalty overstayPenalty() {
        return overstayPenalty;
    }

    public void recordOverstayPenalty(ParkingPenalty penalty) {
        if (overstayPenalty == null) {
            overstayPenalty = penalty;
        }
    }

    public ParkingPenalty recordAccessibleSpaceViolation(ParkingPenalty penalty) {
        return lastOccupancy().confirmAccessibleSpaceViolation(penalty);
    }

    /**
     * Lists the actual parking periods recorded for this visit.
     *
     * @return a snapshot of the occupancy list in event order
     */
    public List<SpaceOccupancy> occupancies() {
        return List.copyOf(occupancies);
    }

    /**
     * Checks whether the vehicle is currently parked in the reported space.
     *
     * @param observedSpaceId the space reported by the parking device
     * @return whether the reported space is currently occupied by this session
     */
    public boolean occupiesSpace(long observedSpaceId) {
        return status == Status.PARKED && lastOccupancy().spaceId() == observedSpaceId;
    }

    /**
     * Looks up the most recent occupancy period.
     *
     * @return the latest period, or {@code null} before parking
     */
    public SpaceOccupancy lastOccupancy() {
        return occupancies.isEmpty() ? null : occupancies.getLast();
    }

    /**
     * Identifies the parking session.
     *
     * @return the session ID
     */
    public long id() {
        return id;
    }

    /**
     * Provides the normalized vehicle registration plate.
     *
     * @return the normalized license plate
     */
    public String plate() {
        return request.licensePlate();
    }

    /**
     * Provides the request used for allocation.
     *
     * @return the parking request recorded for this visit
     */
    public ParkingRequest request() {
        return request;
    }

    /**
     * Identifies the account used for the visit.
     *
     * @return the account ID, or {@code null} for a visit without an account
     */
    public Long userId() {
        return userId;
    }

    /**
     * Provides the user category recorded when the session was created.
     *
     * @return the user category for this visit
     */
    public UserType userType() {
        return userType;
    }

    public String credential() {
        return credential;
    }

    /**
     * Identifies the space assigned to the vehicle.
     *
     * @return the assigned space ID
     */
    public long spaceId() {
        return spaceId;
    }

    /**
     * Provides the current stage of the visit.
     *
     * @return the session status
     */
    public Status status() {
        return status;
    }

    /**
     * Provides the confirmed entrance-crossing time.
     *
     * @return the entry time, or {@code null} before entry
     */
    public Instant enteredAt() {
        return enteredAt;
    }

    public Instant reservedAt() {
        return reservedAt;
    }

    /**
     * Provides the start time of the first occupancy.
     *
     * @return the first parking time, or {@code null} before parking
     */
    public Instant parkedAt() {
        return occupancies.isEmpty() ? null : occupancies.getFirst().parkedAt();
    }

    /**
     * Provides the departure time of the latest occupancy period.
     *
     * @return the departure time, or {@code null} if there is no completed departure for that period
     */
    public Instant leftSpaceAt() {
        return lastOccupancy() == null ? null : lastOccupancy().leftAt();
    }

    /**
     * Provides the confirmed exit-crossing time.
     *
     * @return the exit time, or {@code null} before exit
     */
    public Instant exitedAt() {
        return exitedAt;
    }

    /**
     * Provides the time the vehicle reached the exit for settlement.
     *
     * @return the exit-arrival time, or {@code null} before arrival
     */
    public Instant arrivedAtExit() {
        return arrivedAtExit;
    }

    public String exitGateCode() {
        return exitGateCode;
    }

    public String paymentMethod() {
        return paymentMethod;
    }

    public Instant paidAt() {
        return paidAt;
    }

    /**
     * Copies the current visit for a dashboard refresh.
     *
     * @return an independent snapshot of the visit and its occupancy periods
     */
    public ParkingSession snapshot() {
        var copy = new ParkingSession(id, spaceId, reservedAt,
                userId == null ? null : new ParkingUser(userId, plate(), userType, credential), request);
        var periods = occupancies.stream().map(period -> SpaceOccupancy.restore(period.spaceId(),
                period.parkedAt(), period.leftAt(), period.correctlyParked(), period.accessibleSpacePenalty())).toList();
        copy.restoreState(status, assignedSpaceReleased, enteredAt, arrivedAtExit, exitGateCode, paidAt,
                paymentMethod, exitedAt, periods, settledCharge, overstayPenalty);
        return copy;
    }

    /**
     * Rehydrates a stored visit with its occupancy history, settlement and lifecycle timestamps.
     *
     * @param status the saved lifecycle status
     * @param released whether the assigned space has been released
     * @param enteredAt the entrance crossing time, or {@code null} before entry
     * @param arrivedAtExit the exit terminal arrival time, or {@code null} before arrival
     * @param gate the exit gate code, or {@code null} before the exit scan
     * @param paidAt the settlement time, or {@code null} while payment is pending
     * @param method the recorded payment method
     * @param exitedAt the exit crossing time, or {@code null} before exit
     * @param periods the saved space occupancies in visit order
     * @param charge the recorded parking charge, or {@code null} if unsettled
     * @param overstay the overstay penalty, if one was assessed
     */
    public void restoreState(Status status, boolean released, Instant enteredAt, Instant arrivedAtExit,
                             String gate, Instant paidAt, String method, Instant exitedAt,
                             List<SpaceOccupancy> periods, ParkingCharge charge, ParkingPenalty overstay) {
        this.status = status;
        assignedSpaceReleased = released;
        this.enteredAt = enteredAt;
        this.arrivedAtExit = arrivedAtExit;
        exitGateCode = gate;
        this.paidAt = paidAt;
        paymentMethod = method;
        this.exitedAt = exitedAt;
        occupancies.addAll(periods);
        settledCharge = charge;
        overstayPenalty = overstay;
    }
}
