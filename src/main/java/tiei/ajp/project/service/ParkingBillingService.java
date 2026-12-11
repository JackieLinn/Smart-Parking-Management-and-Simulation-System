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
import tiei.ajp.project.repository.ParkingSessionRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Maintains simulated monthly payments. Calls are coordinated by the parking service.
 */
class ParkingBillingService {
    private final ParkingPricing pricing;
    private final ParkingSessionRepository sessions;
    private final ZoneId billingZone;
    private final Map<YearMonth, Map<Long, Instant>> employeeDebits = new HashMap<>();
    private final Map<YearMonth, Map<String, TransportPassPayment>> transportPasses = new LinkedHashMap<>();

    ParkingBillingService(ParkingPricing pricing, ParkingSessionRepository sessions, ZoneId billingZone) {
        this.pricing = pricing;
        this.sessions = sessions;
        this.billingZone = Objects.requireNonNull(billingZone, "Billing time zone is required");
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

    MonthlyParkingBill monthlyBill(long userId, YearMonth month) {
        Objects.requireNonNull(month, "Billing month is required");
        List<ParkingSession> visits = sessions.findAll().stream()
                .filter(session -> Objects.equals(session.userId(), userId) && session.exitedAt() != null)
                .filter(session -> session.settledCharge() != null && isMonthlyEmployee(session))
                .filter(session -> month.equals(monthOf(session.exitedAt())))
                .sorted(Comparator.comparingLong(ParkingSession::id)).toList();
        BigDecimal total = visits.stream().map(session -> session.settledCharge().monthlyParkingFee())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new MonthlyParkingBill(userId, month, visits.stream().map(ParkingSession::id).toList(),
                total, debitedAt(userId, month));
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
