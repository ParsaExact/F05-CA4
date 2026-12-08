package edu.university.enrollment.blackbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.CancelResult;
import edu.university.enrollment.CourseEnrollment.PaymentResult;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.CourseEnrollment.Status;
import edu.university.enrollment.Participant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * FSM tests: one test per transition of the hand-drawn model (T1..T13 in the report), every
 * illegal (state, event) combination, and the capacity / attempt-counter / lock-time guards.
 *
 * The state of one participant is (status, failedAttempts, lockedUntil); the guards of register
 * also read two pieces of course-wide state: the number of occupied seats and the wait-list queue.
 */
class EnrollmentStateMachineTest {

    private static final long T0 = 1_000L;
    private static final long LOCK_MINUTES = 15L;
    private static final String X = "x";

    /** States of the participant under test. ABSENT = no record (getStatus returns null). */
    enum State { ABSENT, PENDING, ENROLLED, WAITLISTED, LOCKED, CANCELLED_PENDING, CANCELLED_REFUNDED, REJECTED }

    private static Participant person(String id) {
        return new Participant(id, 20, 0, false, false);
    }

    /** Builds a one-seat course in which participant "x" is in the requested state. */
    private static CourseEnrollment courseWithXIn(State state) {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        switch (state) {
            case ABSENT -> { }
            case PENDING -> course.register(person(X), T0);
            case ENROLLED -> {
                course.register(person(X), T0);
                course.pay(X, true, T0);
            }
            case WAITLISTED -> {
                course.register(person("holder"), T0);
                course.register(person(X), T0);
            }
            case LOCKED -> {
                course.register(person(X), T0);
                course.pay(X, false, T0);
                course.pay(X, false, T0);
                course.pay(X, false, T0);
            }
            case CANCELLED_PENDING -> {
                course.register(person(X), T0);
                course.cancel(X);
            }
            case CANCELLED_REFUNDED -> {
                course.register(person(X), T0);
                course.pay(X, true, T0);
                course.cancel(X);
            }
            case REJECTED -> course.register(new Participant(X, 20, 0, true, false), T0);
        }
        return course;
    }

    private static Status expectedStatus(State state) {
        return switch (state) {
            case ABSENT -> null;
            case PENDING -> Status.PENDING_PAYMENT;
            case ENROLLED -> Status.ENROLLED;
            case WAITLISTED -> Status.WAITLISTED;
            case LOCKED -> Status.LOCKED;
            case CANCELLED_PENDING, CANCELLED_REFUNDED -> Status.CANCELLED;
            case REJECTED -> Status.REJECTED;
        };
    }

    private static String lastAudit(CourseEnrollment course) {
        List<String> log = course.getAuditLog();
        return log.get(log.size() - 1);
    }

    @ParameterizedTest
    @EnumSource(State.class)
    void fixture_putsXInTheRequestedState(State state) {
        assertEquals(expectedStatus(state), courseWithXIn(state).getStatus(X));
    }

    // ================================================================ legal transitions

    @Test
    void t1_absent_registerInvalid_becomesRejected() {
        CourseEnrollment course = courseWithXIn(State.ABSENT);
        assertEquals(RegistrationResult.REJECTED, course.register(new Participant(X, 20, 0, true, false), T0));
        assertEquals(Status.REJECTED, course.getStatus(X));
        assertEquals(0L, course.getPayableAmount(X));
        assertEquals(List.of("REJECTED:x:BLACKLISTED"), course.getAuditLog());
    }

    @Test
    void t2_absent_registerValidWithFreeSeat_becomesPendingPayment() {
        CourseEnrollment course = courseWithXIn(State.ABSENT);
        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person(X), T0));
        assertEquals(Status.PENDING_PAYMENT, course.getStatus(X));
        assertEquals(0, course.getFailedAttempts(X));
        assertEquals(0L, course.getLockedUntil(X));
        assertEquals(List.of(), course.getWaitlistSnapshot());
        assertEquals(List.of("PAYMENT_REQUIRED:x:950:1000"), course.getAuditLog());
    }

    @Test
    void t3_absent_registerValidWithoutFreeSeat_becomesWaitlisted() {
        CourseEnrollment course = courseWithXIn(State.ABSENT);
        course.register(person("holder"), T0);
        assertEquals(RegistrationResult.WAITLISTED, course.register(person(X), T0));
        assertEquals(Status.WAITLISTED, course.getStatus(X));
        assertEquals(List.of(X), course.getWaitlistSnapshot());
        assertEquals("WAITLISTED:x", lastAudit(course));
    }

    @Test
    void t4_pending_payAccepted_becomesEnrolled() {
        CourseEnrollment course = courseWithXIn(State.PENDING);
        assertEquals(PaymentResult.PAID, course.pay(X, true, T0 + 1));
        assertEquals(Status.ENROLLED, course.getStatus(X));
        assertEquals("PAYMENT_ACCEPTED:x", lastAudit(course));
    }

    @Test
    void t4_pendingWithEarlierFailures_payAccepted_resetsTheCounter() {
        CourseEnrollment course = courseWithXIn(State.PENDING);
        course.pay(X, false, T0);
        course.pay(X, false, T0);
        assertEquals(PaymentResult.PAID, course.pay(X, true, T0));
        assertEquals(Status.ENROLLED, course.getStatus(X));
        assertEquals(0, course.getFailedAttempts(X));
    }

    /** T5: failures below the limit keep the participant in PENDING_PAYMENT and count up. */
    @ParameterizedTest(name = "after {0} failed payment(s) the participant is still PENDING_PAYMENT")
    @ValueSource(ints = {1, 2})
    void t5_pending_payRejectedBelowLimit_staysPendingAndCounts(int failures) {
        CourseEnrollment course = courseWithXIn(State.PENDING);
        PaymentResult last = null;
        for (int i = 0; i < failures; i++) last = course.pay(X, false, T0 + i);
        assertEquals(PaymentResult.FAILED, last);
        assertEquals(Status.PENDING_PAYMENT, course.getStatus(X));
        assertEquals(failures, course.getFailedAttempts(X));
        assertEquals(0L, course.getLockedUntil(X));
        assertEquals("PAYMENT_FAILED:x:" + failures, lastAudit(course));
    }

    /** T6: the third failure (boundary 2 | 3) locks the participant for 15 minutes from that payment. */
    @Test
    void t6_pending_thirdRejectedPayment_becomesLocked() {
        CourseEnrollment course = courseWithXIn(State.PENDING);
        course.pay(X, false, T0);
        course.pay(X, false, T0 + 5);
        assertEquals(PaymentResult.LOCKED, course.pay(X, false, T0 + 7));
        assertEquals(Status.LOCKED, course.getStatus(X));
        assertEquals(3, course.getFailedAttempts(X));
        assertEquals(T0 + 7 + LOCK_MINUTES, course.getLockedUntil(X));
        List<String> log = course.getAuditLog();
        assertEquals(List.of("PAYMENT_FAILED:x:3", "LOCKED:x:1022"), log.subList(log.size() - 2, log.size()));
    }

    /** T7: while the lock is running every payment is refused, whatever the gateway says. */
    @ParameterizedTest(name = "pay(accepted={0}) at lock start + {1} min is refused")
    @CsvSource({"true, 0", "false, 0", "true, 14", "false, 14"})
    void t7_locked_payBeforeExpiry_staysLockedAndChangesNothing(boolean accepted, long minutesAfterLock) {
        CourseEnrollment course = courseWithXIn(State.LOCKED);
        int auditSize = course.getAuditLog().size();
        assertEquals(PaymentResult.LOCKED, course.pay(X, accepted, T0 + minutesAfterLock));
        assertEquals(Status.LOCKED, course.getStatus(X));
        assertEquals(3, course.getFailedAttempts(X));
        assertEquals(T0 + LOCK_MINUTES, course.getLockedUntil(X));
        assertEquals(auditSize, course.getAuditLog().size());
    }

    /** T8: from the expiry minute on (boundary B = lockedUntil, B+1) an accepted payment enrolls. */
    @ParameterizedTest(name = "accepted payment at lock start + {0} min enrolls")
    @ValueSource(longs = {15, 16, 500})
    void t8_locked_payAcceptedAtOrAfterExpiry_becomesEnrolled(long minutesAfterLock) {
        CourseEnrollment course = courseWithXIn(State.LOCKED);
        assertEquals(PaymentResult.PAID, course.pay(X, true, T0 + minutesAfterLock));
        assertEquals(Status.ENROLLED, course.getStatus(X));
        assertEquals(0, course.getFailedAttempts(X));
        List<String> log = course.getAuditLog();
        assertEquals(List.of("UNLOCKED:x", "PAYMENT_ACCEPTED:x"), log.subList(log.size() - 2, log.size()));
    }

    /**
     * T9: the counter is NOT reset when the lock expires, so one more rejected payment locks the
     * participant again immediately, with a new 15-minute window.
     */
    @Test
    void t9_locked_payRejectedAfterExpiry_isLockedAgainAtOnce() {
        CourseEnrollment course = courseWithXIn(State.LOCKED);
        long retryAt = T0 + LOCK_MINUTES;
        assertEquals(PaymentResult.LOCKED, course.pay(X, false, retryAt));
        assertEquals(Status.LOCKED, course.getStatus(X));
        assertEquals(4, course.getFailedAttempts(X));
        assertEquals(retryAt + LOCK_MINUTES, course.getLockedUntil(X));
        List<String> log = course.getAuditLog();
        assertEquals(List.of("UNLOCKED:x", "PAYMENT_FAILED:x:4", "LOCKED:x:1030"),
                log.subList(log.size() - 3, log.size()));
    }

    @Test
    void t10_pending_cancel_becomesCancelledWithoutRefund() {
        CourseEnrollment course = courseWithXIn(State.PENDING);
        assertEquals(CancelResult.CANCELLED, course.cancel(X));
        assertEquals(Status.CANCELLED, course.getStatus(X));
        assertEquals("CANCELLED:x", lastAudit(course));
    }

    @Test
    void t11_enrolled_cancel_becomesCancelledWithRefund() {
        CourseEnrollment course = courseWithXIn(State.ENROLLED);
        assertEquals(CancelResult.REFUNDED, course.cancel(X));
        assertEquals(Status.CANCELLED, course.getStatus(X));
        assertEquals("REFUNDED:x", lastAudit(course));
    }

    @Test
    void t12_waitlisted_cancel_becomesCancelledAndLeavesTheQueue() {
        CourseEnrollment course = courseWithXIn(State.WAITLISTED);
        assertEquals(CancelResult.CANCELLED, course.cancel(X));
        assertEquals(Status.CANCELLED, course.getStatus(X));
        assertEquals(List.of(), course.getWaitlistSnapshot());
        assertEquals("CANCELLED:x", lastAudit(course));
        assertEquals(Status.PENDING_PAYMENT, course.getStatus("holder"));
    }

    @Test
    void t13_waitlisted_refundOfAnEnrolledParticipant_promotesToPendingPayment() {
        CourseEnrollment course = courseWithXIn(State.WAITLISTED);
        course.pay("holder", true, T0);
        assertEquals(CancelResult.REFUNDED, course.cancel("holder"));
        assertEquals(Status.PENDING_PAYMENT, course.getStatus(X));
        assertEquals(List.of(), course.getWaitlistSnapshot());
        assertEquals(0, course.getFailedAttempts(X));
        assertEquals(950L, course.getPayableAmount(X));
        List<String> log = course.getAuditLog();
        assertEquals(List.of("REFUNDED:holder", "PROMOTED:x"), log.subList(log.size() - 2, log.size()));
    }

    // ================================================================ illegal transitions

    /** register is only legal from ABSENT; anywhere else it must change nothing. */
    @ParameterizedTest(name = "register in state {0} -> ALREADY_PROCESSED")
    @EnumSource(value = State.class, names = "ABSENT", mode = EnumSource.Mode.EXCLUDE)
    void illegal_registerOnAnExistingRecord_changesNothing(State state) {
        CourseEnrollment course = courseWithXIn(state);
        List<String> auditBefore = List.copyOf(course.getAuditLog());
        long amountBefore = course.getPayableAmount(X);

        // a different person object with the same id and a different price
        assertEquals(RegistrationResult.ALREADY_PROCESSED,
                course.register(new Participant(X, 25, 3, false, true), T0 + 50));

        assertEquals(expectedStatus(state), course.getStatus(X));
        assertEquals(amountBefore, course.getPayableAmount(X));
        assertEquals(auditBefore, course.getAuditLog());
    }

    /** pay is only legal from PENDING_PAYMENT and LOCKED. */
    @ParameterizedTest(name = "pay(accepted={1}) in state {0} -> NOT_PAYABLE")
    @CsvSource({
            "ABSENT, true", "ABSENT, false",
            "ENROLLED, true", "ENROLLED, false",
            "WAITLISTED, true", "WAITLISTED, false",
            "CANCELLED_PENDING, true", "CANCELLED_PENDING, false",
            "CANCELLED_REFUNDED, true", "CANCELLED_REFUNDED, false",
            "REJECTED, true", "REJECTED, false"})
    void illegal_payOutsidePendingOrLocked_changesNothing(State state, boolean accepted) {
        CourseEnrollment course = courseWithXIn(state);
        List<String> auditBefore = List.copyOf(course.getAuditLog());
        List<String> queueBefore = course.getWaitlistSnapshot();

        assertEquals(PaymentResult.NOT_PAYABLE, course.pay(X, accepted, T0 + 100));

        assertEquals(expectedStatus(state), course.getStatus(X));
        assertEquals(0, course.getFailedAttempts(X));
        assertEquals(0L, course.getLockedUntil(X));
        assertEquals(auditBefore, course.getAuditLog());
        assertEquals(queueBefore, course.getWaitlistSnapshot());
    }

    /** cancel is only legal from PENDING_PAYMENT, ENROLLED and WAITLISTED -- notably not from LOCKED. */
    @ParameterizedTest(name = "cancel in state {0} -> NOT_CANCELLABLE")
    @EnumSource(value = State.class, names = {"ABSENT", "LOCKED", "CANCELLED_PENDING", "CANCELLED_REFUNDED", "REJECTED"})
    void illegal_cancelOutsidePendingEnrolledWaitlisted_changesNothing(State state) {
        CourseEnrollment course = courseWithXIn(state);
        List<String> auditBefore = List.copyOf(course.getAuditLog());

        assertEquals(CancelResult.NOT_CANCELLABLE, course.cancel(X));

        assertEquals(expectedStatus(state), course.getStatus(X));
        assertEquals(auditBefore, course.getAuditLog());
    }

    @Test
    void illegal_eventsOnAnUnknownId_leaveNoTrace() {
        CourseEnrollment course = courseWithXIn(State.PENDING);
        assertEquals(PaymentResult.NOT_PAYABLE, course.pay("ghost", true, T0));
        assertEquals(CancelResult.NOT_CANCELLABLE, course.cancel("ghost"));
        assertNull(course.getStatus("ghost"));
        assertEquals(0, course.getFailedAttempts("ghost"));
        assertEquals(0L, course.getLockedUntil("ghost"));
        assertEquals(Status.PENDING_PAYMENT, course.getStatus(X));
    }

    // ================================================================ capacity guard of register

    /** Boundary on occupied seats: capacity-1 | capacity | capacity+1 registrations. */
    @Test
    void capacity_registrationsUpToCapacityGetASeat_theNextOneWaits() {
        CourseEnrollment course = new CourseEnrollment(2, 1_000L, false);
        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person("a"), T0));
        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person("b"), T0));
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("c"), T0));
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("d"), T0));
        assertEquals(List.of("c", "d"), course.getWaitlistSnapshot());
    }

    /** A seat is held by PENDING_PAYMENT, ENROLLED and LOCKED participants. */
    @ParameterizedTest(name = "a {0} participant holds the only seat")
    @EnumSource(value = State.class, names = {"PENDING", "ENROLLED", "LOCKED"})
    void capacity_seatIsHeldBy(State state) {
        CourseEnrollment course = courseWithXIn(state);
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("late"), T0));
    }

    /** No seat is held by REJECTED, CANCELLED or WAITLISTED participants. */
    @ParameterizedTest(name = "a {0} participant holds no seat")
    @EnumSource(value = State.class, names = {"ABSENT", "REJECTED", "CANCELLED_PENDING", "CANCELLED_REFUNDED"})
    void capacity_seatIsNotHeldBy(State state) {
        CourseEnrollment course = courseWithXIn(state);
        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person("late"), T0));
    }

    @Test
    void capacity_waitlistedParticipantsDoNotCountAsOccupiedSeats() {
        CourseEnrollment course = new CourseEnrollment(2, 1_000L, false);
        course.register(person("a"), T0);
        course.register(person("b"), T0);
        course.register(person("w1"), T0);
        course.register(person("w2"), T0);
        course.cancel("a");            // PENDING -> CANCELLED: one seat is free, nobody is promoted
        course.cancel("b");            // second seat free; two people are still waiting
        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person("n1"), T0));
        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person("n2"), T0));
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("n3"), T0));
        assertEquals(List.of("w1", "w2", "n3"), course.getWaitlistSnapshot());
    }

    // ================================================================ independence of records

    @Test
    void failureCounterAndLockArePerParticipant() {
        CourseEnrollment course = new CourseEnrollment(2, 1_000L, false);
        course.register(person("a"), T0);
        course.register(person("b"), T0);
        course.pay("a", false, T0);
        course.pay("a", false, T0);
        course.pay("a", false, T0);
        assertEquals(Status.LOCKED, course.getStatus("a"));
        assertEquals(0, course.getFailedAttempts("b"));
        assertEquals(PaymentResult.FAILED, course.pay("b", false, T0));
        assertEquals(PaymentResult.PAID, course.pay("b", true, T0));
        assertEquals(Status.LOCKED, course.getStatus("a"));
    }
}
