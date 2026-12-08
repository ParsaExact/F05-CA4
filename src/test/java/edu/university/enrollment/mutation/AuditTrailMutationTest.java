package edu.university.enrollment.mutation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.CancelResult;
import edu.university.enrollment.CourseEnrollment.PaymentResult;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.Participant;
import edu.university.enrollment.ScholarshipParticipant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Killers for mutants whose only effect is a side effect: the audit log.
 *
 * Every "removed call to CourseEnrollment::audit" mutant (and every reason-code mutant in
 * validateParticipant) is reached and infects the state, but the infection never reaches a
 * return value or a status. A test that asserts only results and statuses cannot REVEAL it.
 * Each test below asserts the complete log, so a missing, extra, reordered or altered entry fails.
 */
class AuditTrailMutationTest {

    private static Participant person(String id) {
        return new Participant(id, 20, 0, false, false);
    }

    /** l.72: removed audit(PAYMENT_REQUIRED); the entry carries the amount and the registration time. */
    @Test
    void kills_removedAudit_paymentRequired_line72() {
        CourseEnrollment course = new CourseEnrollment(1, 2_000L, false);
        assertEquals(RegistrationResult.PAYMENT_REQUIRED,
                course.register(new Participant("ann", 30, 2, false, true), 77L));
        assertEquals(List.of("PAYMENT_REQUIRED:ann:1500:77"), course.getAuditLog());
    }

    /** l.67: removed audit(WAITLISTED). */
    @Test
    void kills_removedAudit_waitlisted_line67() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("a"), 1L);
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("b"), 2L));
        assertEquals(List.of("PAYMENT_REQUIRED:a:950:1", "WAITLISTED:b"), course.getAuditLog());
    }

    /**
     * l.58: removed audit(REJECTED), and l.79-86: "replaced return value with """ on each reason.
     * The reason-code mutants keep the registration rejected (the empty string is still non-null),
     * so only the text after the last colon tells them apart from the original.
     */
    @ParameterizedTest(name = "[{index}] reason {6}")
    @CsvSource({
            "'  ', 20,  0, false, true,   50, EMPTY_ID,            'REJECTED::EMPTY_ID'",
            "'p',  15,  0, false, true,   50, AGE_OUT_OF_RANGE,    'REJECTED:p:AGE_OUT_OF_RANGE'",
            "'p',  101, 0, false, true,   50, AGE_OUT_OF_RANGE,    'REJECTED:p:AGE_OUT_OF_RANGE'",
            "'p',  20,  0, true,  true,   50, BLACKLISTED,         'REJECTED:p:BLACKLISTED'",
            "'p',  20, -1, false, true,   50, INVALID_HISTORY,     'REJECTED:p:INVALID_HISTORY'",
            "'p',  20,  0, false, false,  50, PREREQUISITE,        'REJECTED:p:PREREQUISITE'",
            "'p',  20,  0, false, true,   -1, INVALID_SCHOLARSHIP, 'REJECTED:p:INVALID_SCHOLARSHIP'",
            "'p',  20,  0, false, true,  101, INVALID_SCHOLARSHIP, 'REJECTED:p:INVALID_SCHOLARSHIP'"})
    void kills_removedAudit_rejected_line58_and_emptyReasonCodes(String id, int age, int completed,
                                                                boolean blacklisted, boolean placement,
                                                                int percent, String reason, String expectedEntry) {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, true);
        Participant p = new ScholarshipParticipant(id, age, completed, blacklisted, placement, percent, false);
        assertEquals(RegistrationResult.REJECTED, course.register(p, 5L));
        assertEquals(List.of(expectedEntry), course.getAuditLog());
    }

    /** l.117: removed audit(PAYMENT_ACCEPTED); l.121: removed audit(PAYMENT_FAILED). */
    @Test
    void kills_removedAudit_paymentFailedAndAccepted_lines117_121() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("a"), 0L);
        assertEquals(PaymentResult.FAILED, course.pay("a", false, 1L));
        assertEquals(PaymentResult.FAILED, course.pay("a", false, 2L));
        assertEquals(PaymentResult.PAID, course.pay("a", true, 3L));
        assertEquals(List.of(
                "PAYMENT_REQUIRED:a:950:0",
                "PAYMENT_FAILED:a:1",
                "PAYMENT_FAILED:a:2",
                "PAYMENT_ACCEPTED:a"), course.getAuditLog());
    }

    /**
     * l.125: removed audit(LOCKED); l.112: removed audit(UNLOCKED); l.124: "+ 15" replaced with "- 15"
     * (the lock end is part of the LOCKED entry).
     */
    @Test
    void kills_removedAudit_lockedAndUnlocked_lines112_125() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("a"), 0L);
        course.pay("a", false, 10L);
        course.pay("a", false, 20L);
        assertEquals(PaymentResult.LOCKED, course.pay("a", false, 30L));
        assertEquals(PaymentResult.LOCKED, course.pay("a", true, 44L));     // refused: leaves no entry
        assertEquals(PaymentResult.LOCKED, course.pay("a", false, 45L));    // expired, declined: re-locked
        assertEquals(PaymentResult.PAID, course.pay("a", true, 60L));
        assertEquals(List.of(
                "PAYMENT_REQUIRED:a:950:0",
                "PAYMENT_FAILED:a:1",
                "PAYMENT_FAILED:a:2",
                "PAYMENT_FAILED:a:3",
                "LOCKED:a:45",
                "UNLOCKED:a",
                "PAYMENT_FAILED:a:4",
                "LOCKED:a:60",
                "UNLOCKED:a",
                "PAYMENT_ACCEPTED:a"), course.getAuditLog());
    }

    /**
     * l.138: removed audit(REFUNDED/CANCELLED) and the negated / removed ternary that chooses the
     * word; l.149: removed audit(PROMOTED). The return value of cancel() comes from a different
     * ternary (l.140), so asserting it does not protect the text written on l.138.
     */
    @Test
    void kills_removedAudit_cancelRefundAndPromotion_lines138_149() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("owner"), 0L);
        course.pay("owner", true, 1L);
        course.register(person("w1"), 2L);
        course.register(person("w2"), 3L);

        assertEquals(CancelResult.CANCELLED, course.cancel("w1"));          // waiting -> CANCELLED:
        assertEquals(CancelResult.REFUNDED, course.cancel("owner"));        // enrolled -> REFUNDED: + PROMOTED:
        assertEquals(CancelResult.CANCELLED, course.cancel("w2"));          // pending -> CANCELLED:

        assertEquals(List.of(
                "PAYMENT_REQUIRED:owner:950:0",
                "PAYMENT_ACCEPTED:owner",
                "WAITLISTED:w1",
                "WAITLISTED:w2",
                "CANCELLED:w1",
                "REFUNDED:owner",
                "PROMOTED:w2",
                "CANCELLED:w2"), course.getAuditLog());
    }

    /** Events that change nothing must not be logged (a mutant that logs on a refused call fails here). */
    @Test
    void refusedCalls_leaveNoAuditEntry() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("a"), 0L);
        course.register(person("a"), 1L);                                    // ALREADY_PROCESSED
        course.pay("ghost", true, 2L);                                       // NOT_PAYABLE
        course.cancel("ghost");                                              // NOT_CANCELLABLE
        assertEquals(List.of("PAYMENT_REQUIRED:a:950:0"), course.getAuditLog());
    }

    /** getAuditLog(): "replaced return value with Collections.emptyList", and the view must be read-only. */
    @Test
    void kills_getAuditLog_replacedWithEmptyList() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        assertEquals(List.of(), course.getAuditLog());
        course.register(person("a"), 0L);
        List<String> log = course.getAuditLog();
        assertEquals(1, log.size());
        assertThrows(UnsupportedOperationException.class, () -> log.add("FORGED"));
    }
}
