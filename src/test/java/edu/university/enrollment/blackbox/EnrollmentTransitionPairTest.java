package edu.university.enrollment.blackbox;

import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.CancelResult;
import edu.university.enrollment.CourseEnrollment.PaymentResult;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.CourseEnrollment.Status;
import edu.university.enrollment.Participant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Critical transition pairs (two consecutive transitions through one state) on the multi-step
 * scenarios where a fault in the first transition only shows up in the second one.
 * The T-numbers refer to the FSM in the report.
 */
class EnrollmentTransitionPairTest {

    private static final long T0 = 1_000L;

    private static Participant person(String id) {
        return new Participant(id, 20, 0, false, false);
    }

    private static void failThreeTimes(CourseEnrollment course, String id, long at) {
        course.pay(id, false, at);
        course.pay(id, false, at);
        course.pay(id, false, at);
    }

    /**
     * Pair 1: (T6 lock) -> (T8 pay accepted exactly at expiry).
     * Risk: a wrong lock end (computed at the wrong payment, or off by one) or a counter that
     * survives the successful payment.
     */
    @Test
    void pair1_lock_thenAcceptedPaymentExactlyAtExpiry_enrollsAndResetsTheCounter() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("x"), T0);
        course.pay("x", false, T0);
        course.pay("x", false, T0 + 10);
        assertEquals(PaymentResult.LOCKED, course.pay("x", false, T0 + 20));     // T6, lock ends at T0+35

        assertEquals(PaymentResult.LOCKED, course.pay("x", true, T0 + 34));      // still inside the window
        assertEquals(PaymentResult.PAID, course.pay("x", true, T0 + 35));        // T8 at the boundary

        assertEquals(Status.ENROLLED, course.getStatus("x"));
        assertEquals(0, course.getFailedAttempts("x"));
        assertEquals(CancelResult.REFUNDED, course.cancel("x"));
    }

    /**
     * Pair 2: (T9 rejected payment after expiry) -> (T7 payment inside the NEW window).
     * Risk: the hidden counter. After the lock expires the participant looks payable again, but
     * one single rejection re-locks them, and the new window starts at the retry, not at the
     * first lock.
     */
    @Test
    void pair2_relockAfterExpiry_thenPaymentInsideTheNewWindow_isStillRefused() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("x"), T0);
        failThreeTimes(course, "x", T0);                                           // locked until T0+15

        assertEquals(PaymentResult.LOCKED, course.pay("x", false, T0 + 40));       // T9, locked until T0+55
        assertEquals(T0 + 55, course.getLockedUntil("x"));
        assertEquals(4, course.getFailedAttempts("x"));

        assertEquals(PaymentResult.LOCKED, course.pay("x", true, T0 + 54));        // T7 inside the new window
        assertEquals(Status.LOCKED, course.getStatus("x"));
        assertEquals(PaymentResult.PAID, course.pay("x", true, T0 + 55));          // and free again at its end
        assertEquals(Status.ENROLLED, course.getStatus("x"));
    }

    /**
     * Pair 3: (T11 refund of an enrolled participant, which fires T13 for the head of the queue)
     * -> (T4 the promoted participant pays).
     * Risk: the freed seat is lost, given to the wrong person, or the promoted record is not payable.
     */
    @Test
    void pair3_refund_thenPromotedParticipantPays_takesOverTheSeat() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("owner"), T0);
        course.pay("owner", true, T0);
        course.register(person("w1"), T0);
        course.register(person("w2"), T0);

        assertEquals(CancelResult.REFUNDED, course.cancel("owner"));               // T11 + T13(w1)
        assertEquals(Status.PENDING_PAYMENT, course.getStatus("w1"));
        assertEquals(Status.WAITLISTED, course.getStatus("w2"));
        assertEquals(List.of("w2"), course.getWaitlistSnapshot());

        assertEquals(PaymentResult.PAID, course.pay("w1", true, T0 + 1));          // T4
        assertEquals(Status.ENROLLED, course.getStatus("w1"));
        // the seat is taken again: a newcomer queues behind w2
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("late"), T0 + 2));
        assertEquals(List.of("w2", "late"), course.getWaitlistSnapshot());
    }

    /**
     * Pair 4: (T12 a waiting participant cancels) -> (T11/T13 the next refund promotes).
     * Risk: the cancelled participant is still in the queue and "wins" the seat, or FIFO order
     * is broken for the people behind them.
     */
    @Test
    void pair4_waitlistedCancels_thenRefund_promotesTheNextInLineNotTheCancelledOne() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("owner"), T0);
        course.pay("owner", true, T0);
        course.register(person("w1"), T0);
        course.register(person("w2"), T0);
        course.register(person("w3"), T0);

        assertEquals(CancelResult.CANCELLED, course.cancel("w1"));                 // T12
        assertEquals(List.of("w2", "w3"), course.getWaitlistSnapshot());

        assertEquals(CancelResult.REFUNDED, course.cancel("owner"));               // T11 + T13(w2)
        assertEquals(Status.CANCELLED, course.getStatus("w1"));
        assertEquals(Status.PENDING_PAYMENT, course.getStatus("w2"));
        assertEquals(Status.WAITLISTED, course.getStatus("w3"));
        assertEquals(List.of("w3"), course.getWaitlistSnapshot());
    }

    /**
     * Pair 5: (T10 a pending participant cancels) -> (T2 a newcomer registers).
     * Risk / documented behaviour: only a refund promotes. Cancelling an unpaid seat frees it
     * without promoting anyone, so a newcomer overtakes the people already waiting.
     */
    @Test
    void pair5_pendingCancels_thenNewcomerRegisters_newcomerOvertakesTheQueue() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("owner"), T0);
        course.register(person("w1"), T0);

        assertEquals(CancelResult.CANCELLED, course.cancel("owner"));              // T10: no promotion
        assertEquals(Status.WAITLISTED, course.getStatus("w1"));
        assertEquals(List.of("w1"), course.getWaitlistSnapshot());

        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person("newcomer"), T0 + 1)); // T2
        assertEquals(Status.PENDING_PAYMENT, course.getStatus("newcomer"));
        assertEquals(Status.WAITLISTED, course.getStatus("w1"));
    }

    /**
     * Pair 6: (T13 promotion) -> (T10 the promoted participant cancels before paying).
     * Risk: the promoted participant was already removed from the queue, so the cancellation must
     * not disturb the queue, must not be a refund, and must not promote the next one.
     */
    @Test
    void pair6_promoted_thenCancelsBeforePaying_doesNotPromoteTheNextOne() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("owner"), T0);
        course.pay("owner", true, T0);
        course.register(person("w1"), T0);
        course.register(person("w2"), T0);
        course.cancel("owner");                                                    // T13(w1)

        assertEquals(CancelResult.CANCELLED, course.cancel("w1"));                 // T10
        assertEquals(Status.CANCELLED, course.getStatus("w1"));
        assertEquals(Status.WAITLISTED, course.getStatus("w2"));
        assertEquals(List.of("w2"), course.getWaitlistSnapshot());
    }

    /**
     * Pair 7: (T6 lock) -> (illegal cancel) -> (T3 newcomer).
     * Risk: a locked participant cannot give the seat back and keeps blocking it.
     */
    @Test
    void pair7_locked_thenCancelIsRefused_andTheSeatStaysBlocked() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("x"), T0);
        failThreeTimes(course, "x", T0);

        assertEquals(CancelResult.NOT_CANCELLABLE, course.cancel("x"));
        assertEquals(Status.LOCKED, course.getStatus("x"));
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("late"), T0 + 100));
    }
}
