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

import tiei.ajp.project.repository.ReportingStore.CurrencyTotal;
import tiei.ajp.project.repository.ReportingStore.ReportPayment;

/**
 * Aggregates completed transactions by currency, payment type and time bucket for the finance page.
 *
 * @param payments the approved payment records
 * @param collected the collected totals keyed by currency
 * @param outstanding the outstanding employee balances keyed by currency
 * @param byType the collected amounts keyed by payment type and currency
 * @param timeline the collected amounts keyed by currency and time bucket
 */
public record FinanceReport(List<ReportPayment> payments, Map<String, BigDecimal> collected,
                            Map<String, BigDecimal> outstanding, Map<String, Map<String, BigDecimal>> byType,
                            Map<String, Map<Integer, BigDecimal>> timeline) {
    /**
     * Builds chart and ledger totals from the same payments and retains unpaid balances by currency.
     *
     * @param window the reporting interval and bucket width
     * @param payments the approved payment records
     * @param unpaid the outstanding monthly balances by currency
     * @return the aggregated report for the selected time window
     */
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
