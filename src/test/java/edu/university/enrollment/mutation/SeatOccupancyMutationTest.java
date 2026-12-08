package edu.university.enrollment.mutation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.PaymentResult;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.CourseEnrollment.Status;
import edu.university.enrollment.Participant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Killers for the two mutants of activeEnrollmentCount() (CourseEnrollment l.158-159) that the
 * baseline left alive:
 *
 *     if (status == PENDING_PAYMENT || status == ENROLLED || status == LOCKED) count++;
 *
 *   - 2nd clause removed: an ENROLLED record is no longer counted as an occupied seat;
 *   - 3rd clause removed: a LOCKED record is no longer counted as an occupied seat.
 *
 * Both mutated instructions are executed by every registration, but they only compute a different
 * value when the record being inspected is ENROLLED (resp. LOCKED) at the moment ANOTHER participant
 * registers. The baseline always registered everybody first and paid afterwards, so the clause
 * never evaluated differently: reached, not infected.
 */
class SeatOccupancyMutationTest {

    private static Participant person(String id) {
        return new Participant(id, 20, 0, false, false);
    }

    /** Kills "ENROLLED not counted": the only seat is held by a participant who has already paid. */
    @Test
    void kills_line158_enrolledRecordNotCounted_registrationAfterPaymentMustWait() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("paid"), 0L);
        assertEquals(PaymentResult.PAID, course.pay("paid", true, 1L));

        assertEquals(RegistrationResult.WAITLISTED, course.register(person("late"), 2L));
        assertEquals(Status.WAITLISTED, course.getStatus("late"));
        assertEquals(List.of("late"), course.getWaitlistSnapshot());
    }

    /** Kills "LOCKED not counted": the only seat is held by a participant locked out of payment. */
    @Test
    void kills_line158_lockedRecordNotCounted_registrationDuringLockMustWait() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(person("locked"), 0L);
        course.pay("locked", false, 1L);
        course.pay("locked", false, 2L);
        assertEquals(PaymentResult.LOCKED, course.pay("locked", false, 3L));

        assertEquals(RegistrationResult.WAITLISTED, course.register(person("late"), 4L));
        assertEquals(Status.WAITLISTED, course.getStatus("late"));
        assertEquals(List.of("late"), course.getWaitlistSnapshot());
    }

    /**
     * Both clauses at once, with one free seat left over: one ENROLLED and one LOCKED holder in a
     * three-seat course leave exactly one seat, so the fourth registrant waits. A mutant that drops
     * either clause hands out a seat too many.
     */
    @Test
    void kills_line158_mixedHolders_countIsExact() {
        CourseEnrollment course = new CourseEnrollment(3, 1_000L, false);
        course.register(person("paid"), 0L);
        course.pay("paid", true, 0L);
        course.register(person("locked"), 0L);
        course.pay("locked", false, 0L);
        course.pay("locked", false, 0L);
        course.pay("locked", false, 0L);

        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(person("third"), 1L));
        assertEquals(RegistrationResult.WAITLISTED, course.register(person("fourth"), 1L));
    }
}
