package edu.university.enrollment.blackbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.Participant;
import edu.university.enrollment.ScholarshipParticipant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * EP / BVA for the payable amount.
 *
 * discount% = base tier (5 for a newcomer, 15 with history; for a scholarship holder the larger of
 * that tier and the scholarship percent) + 10 loyalty points when the participant has history AND
 * passed the placement test AND (is at most 30 OR holds a scholarship), capped at 100.
 * payable = basePrice - floor(basePrice * discount / 100).
 *
 * With basePrice = 1000 the payable amount is simply 10 * (100 - discount).
 */
class PricingPartitionTest {

    private static final long NOW = 500L;
    private static final CourseEnrollment COURSE = new CourseEnrollment(5, 1_000L, false);

    // ---------------------------------------------------------------- regular participant

    @ParameterizedTest(name = "regular: completed={0}, placement={1}, age={2} -> pays {3}")
    @CsvSource({
            // newcomer tier (5%): loyalty is impossible without history
            "0, false, 20, 950",
            "0, true,  20, 950",
            "0, true,  45, 950",
            // history tier (15%) without loyalty
            "1, false, 20, 850",
            "1, false, 45, 850",
            "1, true,  45, 850",
            // history tier + loyalty (25%)
            "1, true,  20, 750",
            "7, true,  20, 750"})
    void regular_discountPartitions(int completed, boolean placement, int age, long expected) {
        assertEquals(expected, COURSE.calculatePayableAmount(new Participant("p", age, completed, false, placement)));
    }

    /** Boundary on completedCourses for the price: 0 | 1 (B-1 = -1 is rejected at registration). */
    @ParameterizedTest(name = "completedCourses={0} -> pays {1}")
    @CsvSource({"0, 950", "1, 750", "2, 750"})
    void regular_completedCoursesBoundary(int completed, long expected) {
        assertEquals(expected, COURSE.calculatePayableAmount(new Participant("p", 25, completed, false, true)));
    }

    /** Dependent boundary: age 30 only matters for a regular participant with history and placement. */
    @ParameterizedTest(name = "regular, loyal otherwise, age={0} -> pays {1}")
    @CsvSource({"16, 750", "29, 750", "30, 750", "31, 850", "100, 850"})
    void regular_loyaltyAgeBoundary(int age, long expected) {
        assertEquals(expected, COURSE.calculatePayableAmount(new Participant("p", age, 2, false, true)));
    }

    /** The same age boundary disappears when one of the other loyalty conditions is missing. */
    @ParameterizedTest(name = "regular, completed={0}, placement={1}: age 30 and 31 both pay {2}")
    @CsvSource({"0, true, 950", "2, false, 850"})
    void regular_ageBoundaryIsIrrelevantWithoutTheOtherLoyaltyConditions(int completed, boolean placement,
                                                                         long expected) {
        assertEquals(expected, COURSE.calculatePayableAmount(new Participant("p", 30, completed, false, placement)));
        assertEquals(expected, COURSE.calculatePayableAmount(new Participant("p", 31, completed, false, placement)));
    }

    // ---------------------------------------------------------------- scholarship participant

    /**
     * Dependent boundaries: the scholarship percent only matters above the regular tier, and that
     * tier itself depends on completedCourses (5 or 15). B-1, B, B+1 around both tiers.
     */
    @ParameterizedTest(name = "scholarship {1}% with completed={0} (no loyalty) -> pays {2}")
    @CsvSource({
            "0, 0, 950", "0, 4, 950", "0, 5, 950", "0, 6, 940",
            "3, 0, 850", "3, 14, 850", "3, 15, 850", "3, 16, 840",
            "0, 50, 500", "3, 50, 500",
            "0, 99, 10", "0, 100, 0"})
    void scholarship_percentAgainstRegularTier(int completed, int percent, long expected) {
        Participant p = new ScholarshipParticipant("s", 40, completed, false, false, percent, false);
        assertEquals(expected, COURSE.calculatePayableAmount(p));
    }

    /** Loyalty adds 10 points on top of the scholarship, and the sum is capped at 100 (boundary 90). */
    @ParameterizedTest(name = "loyal scholarship {0}% -> pays {1}")
    @CsvSource({"0, 750", "15, 750", "16, 740", "50, 400", "89, 10", "90, 0", "91, 0", "100, 0"})
    void scholarship_loyaltyBonusAndCap(int percent, long expected) {
        Participant p = new ScholarshipParticipant("s", 25, 2, false, true, percent, false);
        assertEquals(expected, COURSE.calculatePayableAmount(p));
    }

    /** A scholarship holder keeps the loyalty bonus above 30; a regular participant does not. */
    @ParameterizedTest(name = "age {0}: scholarship pays 750, regular pays {1}")
    @CsvSource({"30, 750", "31, 850", "70, 850"})
    void scholarship_isExemptFromTheLoyaltyAgeLimit(int age, long regularPays) {
        assertEquals(750L, COURSE.calculatePayableAmount(
                new ScholarshipParticipant("s", age, 2, false, true, 0, false)));
        assertEquals(regularPays, COURSE.calculatePayableAmount(new Participant("r", age, 2, false, true)));
    }

    @ParameterizedTest(name = "scholarship, completed={0}, placement={1} -> pays {2}")
    @CsvSource({"0, true, 800", "2, false, 800", "2, true, 700"})
    void scholarship_loyaltyStillNeedsHistoryAndPlacement(int completed, boolean placement, long expected) {
        Participant p = new ScholarshipParticipant("s", 50, completed, false, placement, 20, false);
        assertEquals(expected, COURSE.calculatePayableAmount(p));
    }

    /** Invalid partition for pricing in isolation: percentages that registration would reject. */
    @ParameterizedTest(name = "unvalidated scholarship {0}% -> pays {1}")
    @CsvSource({"101, 0", "500, 0", "-1, 950", "-300, 950"})
    void scholarship_outOfRangePercentIsClampedByThePriceCalculation(int percent, long expected) {
        Participant p = new ScholarshipParticipant("s", 40, 0, false, false, percent, false);
        assertEquals(expected, COURSE.calculatePayableAmount(p));
    }

    // ---------------------------------------------------------------- base price and rounding

    /** The discount amount is truncated, so the participant never gains from rounding. */
    @ParameterizedTest(name = "basePrice={0}, newcomer (5%) -> pays {1}")
    @CsvSource({"0, 0", "1, 1", "19, 19", "20, 19", "21, 20", "999, 950", "1000, 950", "1001, 951"})
    void basePrice_truncation(long basePrice, long expected) {
        CourseEnrollment course = new CourseEnrollment(1, basePrice, false);
        assertEquals(expected, course.calculatePayableAmount(new Participant("p", 20, 0, false, false)));
    }

    @Test
    void basePrice_largeValueKeepsFullPrecision() {
        CourseEnrollment course = new CourseEnrollment(1, 40_000_000_000L, false);
        assertEquals(30_000_000_000L,
                course.calculatePayableAmount(new Participant("p", 20, 1, false, true)));
    }

    @Test
    void calculatePayableAmount_nullParticipant_throws() {
        assertThrows(NullPointerException.class, () -> COURSE.calculatePayableAmount(null));
    }

    // ---------------------------------------------------------------- amount stored at registration

    @Test
    void registration_storesTheCalculatedAmount() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(new Participant("loyal", 30, 1, false, true), NOW);
        assertEquals(750L, course.getPayableAmount("loyal"));
    }

    @Test
    void registration_storesTheAmountForAWaitlistedParticipantToo() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(new Participant("first", 20, 0, false, false), NOW);
        assertEquals(RegistrationResult.WAITLISTED,
                course.register(new ScholarshipParticipant("second", 20, 0, false, false, 60, false), NOW));
        assertEquals(400L, course.getPayableAmount("second"));
    }

    @Test
    void registration_storesZeroForARejectedParticipant() {
        CourseEnrollment course = new CourseEnrollment(1, 1_000L, false);
        course.register(new Participant("banned", 20, 0, true, false), NOW);
        assertEquals(0L, course.getPayableAmount("banned"));
    }

    @Test
    void getPayableAmount_unknownParticipant_throws() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> COURSE.getPayableAmount("nobody"));
        assertEquals("unknown participant: nobody", e.getMessage());
    }
}
