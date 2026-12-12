/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.application;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import tiei.ajp.project.repository.ParkingDatabase.CurrencyTotal;
import tiei.ajp.project.repository.ParkingDatabase.ReportPayment;

public record FinanceReport(List<ReportPayment> payments, Map<String, BigDecimal> collected,
                            Map<String, BigDecimal> outstanding, Map<String, Map<String, BigDecimal>> byType,
                            Map<String, Map<Integer, BigDecimal>> timeline) {
    static FinanceReport calculate(ReportWindow window, List<ReportPayment> payments, List<CurrencyTotal> unpaid) {
        var totals = new TreeMap<String, BigDecimal>();
        var byType = new HashMap<String, Map<String, BigDecimal>>();
        var timeline = new TreeMap<String, Map<Integer, BigDecimal>>();
        var due = new TreeMap<String, BigDecimal>();
        for (var payment : payments) {
            totals.merge(payment.currency(), payment.amount(), BigDecimal::add);
            byType.computeIfAbsent(payment.type(), ignored -> new TreeMap<>())
                    .merge(payment.currency(), payment.amount(), BigDecimal::add);
            timeline.computeIfAbsent(payment.currency(), ignored -> new HashMap<>())
                    .merge(window.index(payment.at()), payment.amount(), BigDecimal::add);
        }
        unpaid.forEach(total -> due.put(total.currency(), total.amount()));
        return new FinanceReport(payments, totals, due, byType, timeline);
    }
}
