/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.service;

import tiei.ajp.project.model.MonthlyParkingBill;
import tiei.ajp.project.model.ParkingPricing;
import tiei.ajp.project.model.ParkingSession;
import tiei.ajp.project.model.TransportPassPayment;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Maintains simulated monthly payments. Calls are coordinated by the parking service.
 */
class ParkingBillingService {
    private final ParkingPricing pricing;
    private final ZoneId billingZone;
    private final Map<YearMonth, Map<Long, Map<Long, ParkingSession>>> employeeVisits = new HashMap<>();
    private final Map<YearMonth, Map<Long, Instant>> employeeDebits = new HashMap<>();
    private final Map<YearMonth, Map<String, TransportPassPayment>> transportPasses = new LinkedHashMap<>();

    ParkingBillingService(ParkingPricing pricing, List<ParkingSession> sessions, ZoneId billingZone) {
        this.pricing = pricing;
        this.billingZone = Objects.requireNonNull(billingZone, "Billing time zone is required");
        sessions.forEach(this::recordExit);
    }

    /**
     * Purchases or reuses the vehicle's pass when it first enters during a billing month.
     */
    TransportPassPayment activatePass(ParkingSession session, Instant at) {
        YearMonth month = monthOf(at);
        return transportPasses.computeIfAbsent(month, ignored -> new LinkedHashMap<>())
                .computeIfAbsent(session.plate(), plate -> new TransportPassPayment(session.userId(), plate, month,
                        pricing.monthlyPassPricePerVehicle(), at));
    }

    List<TransportPassPayment> transportPassPayments() {
        return transportPasses.values().stream().flatMap(vehicles -> vehicles.values().stream()).toList();
    }

    void restore(List<MonthlyParkingBill> bills, List<TransportPassPayment> passes) {
        employeeDebits.clear();
        transportPasses.clear();
        for (var bill : bills) {
            employeeDebits.computeIfAbsent(bill.month(), ignored -> new HashMap<>()).put(bill.userId(), bill.debitedAt());
        }
        for (var pass : passes) {
            transportPasses.computeIfAbsent(pass.month(), ignored -> new LinkedHashMap<>()).put(pass.plate(), pass);
        }
    }

    void clearVisits() {
        employeeVisits.clear();
    }

    void recordExit(ParkingSession session) {
        if (session.userId() == null || session.exitedAt() == null || session.settledCharge() == null
                || !isMonthlyEmployee(session)) return;
        employeeVisits.computeIfAbsent(monthOf(session.exitedAt()), month -> new HashMap<>())
                .computeIfAbsent(session.userId(), user -> new TreeMap<>()).put(session.id(), session);
    }

    MonthlyParkingBill monthlyBill(long userId, YearMonth month) {
        Objects.requireNonNull(month, "Billing month is required");
        var visits = employeeVisits.getOrDefault(month, Map.of()).getOrDefault(userId, Map.of());
        BigDecimal total = visits.values().stream().map(session -> session.settledCharge().monthlyParkingFee())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new MonthlyParkingBill(userId, month, List.copyOf(visits.keySet()), total, debitedAt(userId, month));
    }

    MonthlyParkingBill debitMonthlyBill(long userId, YearMonth month, Instant at) {
        MonthlyParkingBill bill = monthlyBill(userId, month);
        if (!month.isBefore(monthOf(at))) {
            throw new IllegalArgumentException("The billing month has not ended");
        }
        if (bill.debitedAt() != null || bill.total().signum() == 0) {
            return bill;
        }
        employeeDebits.computeIfAbsent(month, ignored -> new HashMap<>()).put(userId, at);
        return new MonthlyParkingBill(userId, month, bill.sessionIds(), bill.total(), at);
    }

    void checkExitMonth(ParkingSession session, Instant at) {
        if (isMonthlyEmployee(session) && debitedAt(session.userId(), monthOf(at)) != null) {
            throw new IllegalArgumentException("The employee bill for that exit month has already been debited");
        }
    }

    private boolean isMonthlyEmployee(ParkingSession session) {
        return pricing.policy(session.userType()).settlement() == ParkingPricing.Settlement.MONTHLY_AUTOMATIC_DEBIT;
    }

    private Instant debitedAt(long userId, YearMonth month) {
        return employeeDebits.getOrDefault(month, Map.of()).get(userId);
    }

    private YearMonth monthOf(Instant at) {
        return YearMonth.from(at.atZone(billingZone));
    }
}
