package edu.university.enrollment.baseline_ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.CancelResult;
import edu.university.enrollment.CourseEnrollment.PaymentResult;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.CourseEnrollment.Status;
import edu.university.enrollment.Participant;
import edu.university.enrollment.ScholarshipParticipant;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CourseEnrollmentTest {

    private static final int CAPACITY = 2;
    private static final long BASE = 1000;

    private static Participant regular(String id) {
        return regular(id, 25, 0, false);
    }

    private static Participant regular(String id, int age, int completed, boolean placement) {
        return new Participant(id, age, completed, false, placement);
    }

    private static Participant scholar(String id, int age, int completed, boolean placement,
                                       int percent, boolean waiver) {
        return new ScholarshipParticipant(id, age, completed, false, placement, percent, waiver);
    }

    private static CourseEnrollment course(int capacity) {
        return new CourseEnrollment(capacity, BASE, false);
    }

    /** Registers a regular participant at minute 100; result is PENDING_PAYMENT. */
    private static CourseEnrollment pending(String id) {
        CourseEnrollment ce = course(CAPACITY);
        ce.register(regular(id), 100);
        return ce;
    }

    /** Pending participant with three declined payments at minute 100; LOCKED until 115. */
    private static CourseEnrollment locked(String id) {
        CourseEnrollment ce = pending(id);
        ce.pay(id, false, 100);
        ce.pay(id, false, 100);
        ce.pay(id, false, 100);
        return ce;
    }

    @Nested
    class Registration {

        @Test
        void validRegularParticipantIsPendingPaymentWithDiscountedAmount() {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.PAYMENT_REQUIRED, ce.register(regular("s1"), 100));
            assertEquals(Status.PENDING_PAYMENT, ce.getStatus("s1"));
            assertEquals(950, ce.getPayableAmount("s1"));
            assertEquals(List.of("PAYMENT_REQUIRED:s1:950:100"), ce.getAuditLog());
        }

        @ParameterizedTest
        @ValueSource(ints = {16, 30, 100})
        void ageInsideRangeIsAccepted(int age) {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.PAYMENT_REQUIRED, ce.register(regular("s1", age, 0, false), 0));
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 0, 15, 101, 150})
        void ageOutsideRangeIsRejected(int age) {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.REJECTED, ce.register(regular("s1", age, 0, false), 0));
            assertEquals(Status.REJECTED, ce.getStatus("s1"));
            assertTrue(ce.getAuditLog().contains("REJECTED:s1:AGE_OUT_OF_RANGE"));
        }

        @Test
        void blacklistedParticipantIsRejected() {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.REJECTED, ce.register(new Participant("s1", 25, 0, true, false), 0));
            assertEquals(List.of("REJECTED:s1:BLACKLISTED"), ce.getAuditLog());
        }

        @Test
        void negativeCompletedCoursesAreRejected() {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.REJECTED, ce.register(regular("s1", 25, -1, false), 0));
            assertTrue(ce.getAuditLog().contains("REJECTED:s1:INVALID_HISTORY"));
        }

        @Test
        void zeroCompletedCoursesAreAccepted() {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.PAYMENT_REQUIRED, ce.register(regular("s1", 25, 0, false), 0));
        }

        @Test
        void advancedCourseWithoutPlacementIsRejected() {
            CourseEnrollment ce = new CourseEnrollment(CAPACITY, BASE, true);
            assertEquals(RegistrationResult.REJECTED, ce.register(regular("s1", 25, 0, false), 0));
            assertTrue(ce.getAuditLog().contains("REJECTED:s1:PREREQUISITE"));
        }

        @Test
        void advancedCourseWithPlacementIsAccepted() {
            CourseEnrollment ce = new CourseEnrollment(CAPACITY, BASE, true);
            assertEquals(RegistrationResult.PAYMENT_REQUIRED, ce.register(regular("s1", 25, 0, true), 0));
        }

        @Test
        void advancedCourseWithPrerequisiteWaiverIsAccepted() {
            CourseEnrollment ce = new CourseEnrollment(CAPACITY, BASE, true);
            assertEquals(RegistrationResult.PAYMENT_REQUIRED,
                    ce.register(scholar("s1", 25, 0, false, 0, true), 0));
        }

        @ParameterizedTest
        @ValueSource(ints = {-1, 101})
        void scholarshipOutsideZeroToHundredIsRejected(int percent) {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.REJECTED, ce.register(scholar("s1", 25, 0, false, percent, false), 0));
            assertTrue(ce.getAuditLog().contains("REJECTED:s1:INVALID_SCHOLARSHIP"));
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 100})
        void scholarshipBoundsAreAccepted(int percent) {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.PAYMENT_REQUIRED, ce.register(scholar("s1", 25, 0, false, percent, false), 0));
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "   "})
        void blankIdIsRejectedWithEmptyIdReason(String id) {
            CourseEnrollment ce = course(CAPACITY);
            assertEquals(RegistrationResult.REJECTED, ce.register(regular(id), 0));
            assertTrue(ce.getAuditLog().contains("REJECTED::EMPTY_ID"));
        }

        @Test
        void ageIsCheckedBeforeBlacklist() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(new Participant("s1", 10, 0, true, false), 0);
            assertTrue(ce.getAuditLog().contains("REJECTED:s1:AGE_OUT_OF_RANGE"));
        }

        @Test
        void prerequisiteIsCheckedBeforeScholarshipPercent() {
            CourseEnrollment ce = new CourseEnrollment(CAPACITY, BASE, true);
            ce.register(scholar("s1", 25, 0, false, 150, false), 0);
            assertTrue(ce.getAuditLog().contains("REJECTED:s1:PREREQUISITE"));
        }

        @Test
        void rejectedParticipantIsStoredWithZeroPayable() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(new Participant("s1", 25, 0, true, false), 0);
            assertEquals(0, ce.getPayableAmount("s1"));
        }

        @Test
        void duplicateActiveRegistrationIsAlreadyProcessedAndNotLogged() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(regular("s1"), 0);
            int logSize = ce.getAuditLog().size();
            assertEquals(RegistrationResult.ALREADY_PROCESSED, ce.register(regular("s1"), 5));
            assertEquals(logSize, ce.getAuditLog().size());
            assertEquals(Status.PENDING_PAYMENT, ce.getStatus("s1"));
        }

        @Test
        void rejectedIdCannotBeReRegistered() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(new Participant("s1", 25, 0, true, false), 0);
            assertEquals(RegistrationResult.ALREADY_PROCESSED, ce.register(regular("s1"), 0));
            assertEquals(Status.REJECTED, ce.getStatus("s1"));
        }

        @Test
        void idIsMatchedAfterTrimming() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(regular(" s1 "), 0);
            assertEquals(RegistrationResult.ALREADY_PROCESSED, ce.register(regular("s1"), 0));
        }

        @Test
        void nullParticipantIsRejectedWithNullPointerException() {
            CourseEnrollment ce = course(CAPACITY);
            assertThrows(NullPointerException.class, () -> ce.register(null, 0));
        }
    }

    @Nested
    class Pricing {

        @Test
        void regularWithoutHistoryGetsFivePercent() {
            assertEquals(950, course(CAPACITY).calculatePayableAmount(regular("s1", 25, 0, true)));
        }

        @Test
        void regularWithHistoryGetsFifteenPercentWhenLoyaltyDoesNotApply() {
            assertEquals(850, course(CAPACITY).calculatePayableAmount(regular("s1", 25, 1, false)));
        }

        @Test
        void loyaltyBonusAppliesAtAgeThirtyWithHistoryAndPlacement() {
            assertEquals(750, course(CAPACITY).calculatePayableAmount(regular("s1", 30, 1, true)));
        }

        @Test
        void loyaltyBonusDoesNotApplyAtAgeThirtyOne() {
            assertEquals(850, course(CAPACITY).calculatePayableAmount(regular("s1", 31, 1, true)));
        }

        @Test
        void loyaltyBonusNeedsCompletedCourses() {
            assertEquals(950, course(CAPACITY).calculatePayableAmount(regular("s1", 25, 0, true)));
        }

        @Test
        void loyaltyBonusNeedsPassedPlacement() {
            assertEquals(850, course(CAPACITY).calculatePayableAmount(regular("s1", 25, 1, false)));
        }

        @Test
        void scholarshipOverThirtyStillGetsLoyaltyBonus() {
            // scholarship clause makes loyalty true at age 35: 15 + 10 = 25
            assertEquals(750, course(CAPACITY).calculatePayableAmount(scholar("s1", 35, 1, true, 0, false)));
        }

        @Test
        void scholarshipLargerThanBaselineDominates() {
            assertEquals(600, course(CAPACITY).calculatePayableAmount(scholar("s1", 35, 0, false, 40, false)));
        }

        @Test
        void scholarshipBelowLoyaltyKeepsLoyaltyDiscount() {
            // max(15, 20) = 20, loyalty -> 30, scholarship max(30, 20) = 30
            assertEquals(700, course(CAPACITY).calculatePayableAmount(scholar("s1", 25, 1, true, 20, false)));
        }

        @Test
        void scholarshipPlusLoyaltyIsCappedAtOneHundredPercent() {
            assertEquals(0, course(CAPACITY).calculatePayableAmount(scholar("s1", 25, 1, true, 95, false)));
        }

        @Test
        void hundredPercentScholarshipIsFree() {
            assertEquals(0, course(CAPACITY).calculatePayableAmount(scholar("s1", 25, 0, false, 100, false)));
        }

        @Test
        void directCalculationCapsScholarshipAboveHundredPercent() {
            // register() rejects this, but calculatePayableAmount does not validate
            assertEquals(0, course(CAPACITY).calculatePayableAmount(scholar("s1", 25, 0, false, 150, false)));
        }

        @Test
        void directCalculationIgnoresNegativeScholarship() {
            // max(5, -50) = 5
            assertEquals(950, course(CAPACITY).calculatePayableAmount(scholar("s1", 25, 0, false, -50, false)));
        }

        @Test
        void discountIsTruncatedSoPayableRoundsUp() {
            // 999 * 15 / 100 = 149 (truncated), payable 850
            CourseEnrollment ce = new CourseEnrollment(CAPACITY, 999, false);
            assertEquals(850, ce.calculatePayableAmount(regular("s1", 25, 1, false)));
        }

        @Test
        void zeroBasePriceIsFree() {
            CourseEnrollment ce = new CourseEnrollment(CAPACITY, 0, false);
            assertEquals(0, ce.calculatePayableAmount(regular("s1", 25, 1, true)));
        }

        @Test
        void calculatePayableRejectsNullParticipant() {
            assertThrows(NullPointerException.class, () -> course(CAPACITY).calculatePayableAmount(null));
        }
    }

    @Nested
    class Payment {

        @Test
        void acceptedPaymentEnrollsParticipant() {
            CourseEnrollment ce = pending("s1");
            assertEquals(PaymentResult.PAID, ce.pay("s1", true, 100));
            assertEquals(Status.ENROLLED, ce.getStatus("s1"));
            assertEquals(0, ce.getFailedAttempts("s1"));
        }

        @Test
        void firstAndSecondDeclinedPaymentsStayPending() {
            CourseEnrollment ce = pending("s1");
            assertEquals(PaymentResult.FAILED, ce.pay("s1", false, 100));
            assertEquals(PaymentResult.FAILED, ce.pay("s1", false, 101));
            assertEquals(Status.PENDING_PAYMENT, ce.getStatus("s1"));
            assertEquals(2, ce.getFailedAttempts("s1"));
        }

        @Test
        void thirdDeclinedPaymentLocksForFifteenMinutes() {
            CourseEnrollment ce = pending("s1");
            ce.pay("s1", false, 100);
            ce.pay("s1", false, 100);
            assertEquals(PaymentResult.LOCKED, ce.pay("s1", false, 100));
            assertEquals(Status.LOCKED, ce.getStatus("s1"));
            assertEquals(115, ce.getLockedUntil("s1"));
            assertEquals(3, ce.getFailedAttempts("s1"));
        }

        @Test
        void paymentBeforeLockExpiryIsRefusedWithoutCountingAttempts() {
            CourseEnrollment ce = locked("s1");
            assertEquals(PaymentResult.LOCKED, ce.pay("s1", true, 114));
            assertEquals(PaymentResult.LOCKED, ce.pay("s1", false, 114));
            assertEquals(Status.LOCKED, ce.getStatus("s1"));
            assertEquals(3, ce.getFailedAttempts("s1"));
        }

        @Test
        void acceptedPaymentAtLockExpiryUnlocksAndEnrolls() {
            CourseEnrollment ce = locked("s1");
            assertEquals(PaymentResult.PAID, ce.pay("s1", true, 115));
            assertEquals(Status.ENROLLED, ce.getStatus("s1"));
            assertTrue(ce.getAuditLog().contains("UNLOCKED:s1"));
        }

        @Test
        void declinedPaymentAfterUnlockRelocksImmediately() {
            // Current behaviour: the failed-attempt counter is not reset on unlock,
            // so the first decline after expiry makes it 4 (>= 3) and locks again.
            CourseEnrollment ce = locked("s1");
            assertEquals(PaymentResult.LOCKED, ce.pay("s1", false, 115));
            assertEquals(Status.LOCKED, ce.getStatus("s1"));
            assertEquals(4, ce.getFailedAttempts("s1"));
            assertEquals(130, ce.getLockedUntil("s1"));
        }

        @Test
        void unknownParticipantIsNotPayable() {
            assertEquals(PaymentResult.NOT_PAYABLE, course(CAPACITY).pay("nobody", true, 0));
        }

        @Test
        void enrolledParticipantIsNotPayableAgain() {
            CourseEnrollment ce = pending("s1");
            ce.pay("s1", true, 100);
            assertEquals(PaymentResult.NOT_PAYABLE, ce.pay("s1", true, 100));
        }

        @Test
        void waitlistedParticipantIsNotPayable() {
            CourseEnrollment ce = course(1);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            assertEquals(PaymentResult.NOT_PAYABLE, ce.pay("b", true, 0));
        }

        @Test
        void rejectedParticipantIsNotPayable() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(new Participant("s1", 25, 0, true, false), 0);
            assertEquals(PaymentResult.NOT_PAYABLE, ce.pay("s1", true, 0));
        }

        @Test
        void cancelledParticipantIsNotPayable() {
            CourseEnrollment ce = pending("s1");
            ce.cancel("s1");
            assertEquals(PaymentResult.NOT_PAYABLE, ce.pay("s1", true, 100));
        }
    }

    @Nested
    class Cancellation {

        @Test
        void enrolledCancellationIsRefunded() {
            CourseEnrollment ce = pending("s1");
            ce.pay("s1", true, 100);
            assertEquals(CancelResult.REFUNDED, ce.cancel("s1"));
            assertEquals(Status.CANCELLED, ce.getStatus("s1"));
            assertTrue(ce.getAuditLog().contains("REFUNDED:s1"));
        }

        @Test
        void pendingCancellationIsCancelledWithoutRefund() {
            CourseEnrollment ce = pending("s1");
            assertEquals(CancelResult.CANCELLED, ce.cancel("s1"));
            assertEquals(Status.CANCELLED, ce.getStatus("s1"));
            assertTrue(ce.getAuditLog().contains("CANCELLED:s1"));
        }

        @Test
        void lockedParticipantCannotBeCancelled() {
            CourseEnrollment ce = locked("s1");
            assertEquals(CancelResult.NOT_CANCELLABLE, ce.cancel("s1"));
            assertEquals(Status.LOCKED, ce.getStatus("s1"));
        }

        @Test
        void cancellingTwiceIsNotCancellableSecondTime() {
            CourseEnrollment ce = pending("s1");
            ce.cancel("s1");
            assertEquals(CancelResult.NOT_CANCELLABLE, ce.cancel("s1"));
        }

        @Test
        void rejectedParticipantCannotBeCancelled() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(new Participant("s1", 25, 0, true, false), 0);
            assertEquals(CancelResult.NOT_CANCELLABLE, ce.cancel("s1"));
        }

        @Test
        void unknownParticipantCannotBeCancelled() {
            assertEquals(CancelResult.NOT_CANCELLABLE, course(CAPACITY).cancel("nobody"));
        }
    }

    @Nested
    class CapacityAndWaitlist {

        @Test
        void fullCourseWaitlistsInArrivalOrder() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            assertEquals(RegistrationResult.WAITLISTED, ce.register(regular("c"), 0));
            assertEquals(RegistrationResult.WAITLISTED, ce.register(regular("d"), 0));
            assertEquals(Status.WAITLISTED, ce.getStatus("c"));
            assertEquals(List.of("c", "d"), ce.getWaitlistSnapshot());
            assertEquals(950, ce.getPayableAmount("c"));
        }

        @Test
        void rejectedParticipantsDoNotConsumeCapacity() {
            CourseEnrollment ce = course(1);
            ce.register(new Participant("x", 25, 0, true, false), 0);
            assertEquals(RegistrationResult.PAYMENT_REQUIRED, ce.register(regular("a"), 0));
        }

        @Test
        void cancellingWaitlistedParticipantRemovesFromQueue() {
            CourseEnrollment ce = course(CAPACITY);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            ce.register(regular("c"), 0);
            ce.register(regular("d"), 0);
            assertEquals(CancelResult.CANCELLED, ce.cancel("c"));
            assertEquals(List.of("d"), ce.getWaitlistSnapshot());
        }

        @Test
        void refundPromotesHeadOfWaitlist() {
            CourseEnrollment ce = course(1);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            ce.register(regular("c"), 0);
            ce.pay("a", true, 0);
            assertEquals(CancelResult.REFUNDED, ce.cancel("a"));
            assertEquals(Status.PENDING_PAYMENT, ce.getStatus("b"));
            assertEquals(Status.WAITLISTED, ce.getStatus("c"));
            assertEquals(List.of("c"), ce.getWaitlistSnapshot());
            assertTrue(ce.getAuditLog().contains("PROMOTED:b"));
        }

        @Test
        void refundPromotesNextRemainingWaiterAfterWaiterCancelled() {
            CourseEnrollment ce = course(1);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            ce.register(regular("c"), 0);
            ce.cancel("b");
            ce.pay("a", true, 0);
            ce.cancel("a");
            assertEquals(Status.PENDING_PAYMENT, ce.getStatus("c"));
            assertEquals(List.of(), ce.getWaitlistSnapshot());
        }

        @Test
        void pendingCancellationDoesNotPromoteWaitlistCurrentBehaviour() {
            // Current behaviour, possibly a defect: the freed seat is not offered to the waitlist.
            CourseEnrollment ce = course(1);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            ce.cancel("a");
            assertEquals(Status.WAITLISTED, ce.getStatus("b"));
            assertEquals(List.of("b"), ce.getWaitlistSnapshot());
        }

        @Test
        void newRegistrationTakesFreedSeatAheadOfWaitlistCurrentBehaviour() {
            // Current behaviour, possibly a defect: queue jumping after a pending cancellation.
            CourseEnrollment ce = course(1);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            ce.cancel("a");
            assertEquals(RegistrationResult.PAYMENT_REQUIRED, ce.register(regular("c"), 0));
            assertEquals(Status.WAITLISTED, ce.getStatus("b"));
        }
    }

    @Nested
    class ConstructionAndAccessors {

        @Test
        void nonPositiveCapacityIsRejected() {
            assertThrows(IllegalArgumentException.class, () -> new CourseEnrollment(0, BASE, false));
            assertThrows(IllegalArgumentException.class, () -> new CourseEnrollment(-1, BASE, false));
        }

        @Test
        void negativeBasePriceIsRejected() {
            assertThrows(IllegalArgumentException.class, () -> new CourseEnrollment(CAPACITY, -1, false));
        }

        @Test
        void minimalValidConstructorArgumentsAreAccepted() {
            CourseEnrollment ce = new CourseEnrollment(1, 0, false);
            assertEquals(1, ce.getCapacity());
        }

        @Test
        void unknownParticipantQueries() {
            CourseEnrollment ce = course(CAPACITY);
            assertNull(ce.getStatus("nobody"));
            assertEquals(0, ce.getFailedAttempts("nobody"));
            assertEquals(0, ce.getLockedUntil("nobody"));
            assertThrows(IllegalArgumentException.class, () -> ce.getPayableAmount("nobody"));
        }

        @Test
        void auditLogRecordsEventsInOrder() {
            CourseEnrollment ce = pending("s1");
            ce.pay("s1", true, 100);
            assertEquals(List.of("PAYMENT_REQUIRED:s1:950:100", "PAYMENT_ACCEPTED:s1"), ce.getAuditLog());
        }

        @Test
        void auditLogIsReadOnly() {
            CourseEnrollment ce = pending("s1");
            assertThrows(UnsupportedOperationException.class, () -> ce.getAuditLog().add("x"));
        }

        @Test
        void waitlistSnapshotIsReadOnly() {
            CourseEnrollment ce = course(1);
            ce.register(regular("a"), 0);
            ce.register(regular("b"), 0);
            assertThrows(UnsupportedOperationException.class, () -> ce.getWaitlistSnapshot().add("x"));
        }
    }
}
