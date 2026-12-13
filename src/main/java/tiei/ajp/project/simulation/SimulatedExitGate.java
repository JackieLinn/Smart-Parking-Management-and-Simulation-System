/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.simulation;

import tiei.ajp.project.device.ParkingDeviceController;
import tiei.ajp.project.model.ParkingCharge;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Simulates the exit camera, digital payment terminal and barrier.
 */
public class SimulatedExitGate implements TrafficDevices.Exit {
    public enum PaymentMethod {BANK_CARD, MOBILE, SUBSCRIPTION_CARD}

    private final String code;
    private final ParkingDeviceController controller;
    private final SimulationClock clock;
    private final SimulatedBarrier barrier = new SimulatedBarrier();
    private final SimulatedCamera camera = new SimulatedCamera();

    SimulatedExitGate(String code, ParkingDeviceController controller, SimulationClock clock) {
        this.code = code;
        this.controller = controller;
        this.clock = clock;
    }

    public long scan(String plate) {
        return controller.scanExit(code, camera.capturePlate(plate), clock.instant());
    }

    public ParkingCharge charge() {
        return controller.exitCharge(code);
    }

    /**
     * Sends an approved electronic payment. A declined card leaves the barrier closed.
     *
     * @param method the recorded payment method
     * @param amount the monetary amount in the stated currency
     * @param approved whether the payment provider approved the transaction
     */
    public void pay(PaymentMethod method, BigDecimal amount, boolean approved) {
        Objects.requireNonNull(method, "A digital payment method is required");
        if (approved) {
            controller.settleExit(code, amount, clock.instant(), method.name());
        }
    }

    /**
     * Confirms a visit covered by automatic debit, monthly settlement or a pass.
     */
    public void settleWithoutElectronicPayment() {
        controller.settleExit(code, BigDecimal.ZERO, clock.instant());
    }

    @Override
    public void payByBankCard(BigDecimal amount) {
        pay(PaymentMethod.BANK_CARD, amount, true);
    }

    public boolean isOpen() {
        return barrier.isOpen();
    }

    public void cross(String plate) {
        String reading = camera.capturePlate(plate);
        barrier.requirePassage(reading);
        controller.crossExit(code, reading, clock.instant());
    }

    SimulatedBarrier barrier() {
        return barrier;
    }
}
