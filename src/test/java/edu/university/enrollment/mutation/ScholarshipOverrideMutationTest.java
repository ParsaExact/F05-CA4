package edu.university.enrollment.mutation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.Participant;
import edu.university.enrollment.ScholarshipParticipant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Killers for mutants of the inheritance pair Participant / ScholarshipParticipant
 * (overriding methods and their interaction with CourseEnrollment).
 */
class ScholarshipOverrideMutationTest {

    private static final CourseEnrollment COURSE = new CourseEnrollment(5, 1_000L, false);

    private static ScholarshipParticipant scholar(int completed, boolean placement, int percent, boolean waiver) {
        return new ScholarshipParticipant("s", 40, completed, false, placement, percent, waiver);
    }

    // ---------------------------------------------------------------- hasPrerequisiteWaiver()
    //
    // Mutants: ScholarshipParticipant l.17, "replaced boolean return with true" / "... with false".
    // No production code calls this getter (the override on l.26 reads the field), so no test that
    // goes through CourseEnrollment can even REACH the mutated instruction. Only a direct call can.

    @Test
    void kills_hasPrerequisiteWaiver_replacedWithFalse() {
        assertTrue(scholar(0, false, 50, true).hasPrerequisiteWaiver());
    }

    @Test
    void kills_hasPrerequisiteWaiver_replacedWithTrue() {
        assertFalse(scholar(0, false, 50, false).hasPrerequisiteWaiver());
    }

    // ---------------------------------------------------------------- getMaximumDiscountPercent() override
    //
    // Mutant: ScholarshipParticipant l.21, "replaced int return with 0".
    // CourseEnrollment l.93 reads the value into `discount` (infection), but l.100 recomputes
    // max(discount, scholarshipPercent) and repairs it whenever the scholarship is at least as large
    // as the regular tier. The infection only PROPAGATES when the scholarship is below that tier.

    /** Scholarship below the regular tier: original 5% / 15% / 25%, mutant 0% / 0% / 10%. */
    @ParameterizedTest(name = "scholarship {2}% below the tier: completed={0}, placement={1} -> pays {3}")
    @CsvSource({
            "0, false, 0, 950",
            "0, false, 4, 950",
            "2, false, 0, 850",
            "2, false, 14, 850",
            "2, true,  0, 750",
            "2, true,  14, 750"})
    void kills_scholarshipMaximumDiscount_replacedWithZero_throughThePrice(int completed, boolean placement,
                                                                           int percent, long expected) {
        assertEquals(expected, COURSE.calculatePayableAmount(scholar(completed, placement, percent, false)));
    }

    /** The same mutant killed at the source, without relying on propagation through the price. */
    @ParameterizedTest(name = "completed={0}, scholarship {1}% -> maximum discount {2}%")
    @CsvSource({"0, 0, 5", "0, 5, 5", "0, 6, 6", "3, 14, 15", "3, 15, 15", "3, 16, 16", "3, 100, 100", "0, 180, 180"})
    void kills_scholarshipMaximumDiscount_replacedWithZero_directly(int completed, int percent, int expected) {
        assertEquals(expected, scholar(completed, false, percent, false).getMaximumDiscountPercent());
    }

    /**
     * Weak-but-not-strong witness for the same mutant (report section 3-3.1).
     * With a 50% scholarship and no history the mutant sets discount = 0 at l.93 instead of 50
     * (state infected), l.100 restores max(0, 50) = 50, and the returned amount is 500 either way.
     * This test therefore passes on the mutant too: it documents the input, it does not kill.
     */
    @Test
    void weakMutationWitness_infectionAtLine93IsRepairedAtLine100() {
        assertEquals(500L, COURSE.calculatePayableAmount(scholar(0, false, 50, false)));
    }

    /** The base-class behaviour must be untouched by the override. */
    @ParameterizedTest(name = "regular participant, completed={0} -> maximum discount {1}%")
    @CsvSource({"-1, 5", "0, 5", "1, 15", "9, 15"})
    void kills_participantMaximumDiscount_mutants(int completed, int expected) {
        assertEquals(expected, new Participant("p", 20, completed, false, false).getMaximumDiscountPercent());
    }

    // ---------------------------------------------------------------- satisfiesCoursePrerequisite() override
    //
    // Mutants: ScholarshipParticipant l.26 (negated / removed conditionals, true / false returns) and
    // Participant l.33. Full truth table of both versions; the rows where the two classes disagree
    // (advanced, not passed, waiver) are the ones an override-unaware suite misses.

    @ParameterizedTest(name = "regular: advanced={0}, placement={1} -> {2}")
    @CsvSource({"false, false, true", "false, true, true", "true, false, false", "true, true, true"})
    void kills_participantPrerequisite_mutants(boolean advanced, boolean placement, boolean expected) {
        assertEquals(expected, new Participant("p", 20, 0, false, placement).satisfiesCoursePrerequisite(advanced));
    }

    @ParameterizedTest(name = "scholarship: advanced={0}, placement={1}, waiver={2} -> {3}")
    @CsvSource({
            "false, false, false, true",
            "false, false, true,  true",
            "false, true,  false, true",
            "true,  false, false, false",
            "true,  false, true,  true",
            "true,  true,  false, true",
            "true,  true,  true,  true"})
    void kills_scholarshipPrerequisite_mutants(boolean advanced, boolean placement, boolean waiver,
                                               boolean expected) {
        assertEquals(expected, scholar(0, placement, 50, waiver).satisfiesCoursePrerequisite(advanced));
    }

    /** The override must be the method that register() dispatches to (static type is Participant). */
    @Test
    void kills_scholarshipPrerequisite_mutants_throughRegistration() {
        CourseEnrollment advanced = new CourseEnrollment(5, 1_000L, true);
        Participant withWaiver = new ScholarshipParticipant("w", 20, 0, false, false, 50, true);
        Participant withoutWaiver = new ScholarshipParticipant("n", 20, 0, false, false, 50, false);
        Participant regular = new Participant("r", 20, 0, false, false);

        assertEquals(RegistrationResult.PAYMENT_REQUIRED, advanced.register(withWaiver, 0));
        assertEquals(RegistrationResult.REJECTED, advanced.register(withoutWaiver, 0));
        assertEquals(RegistrationResult.REJECTED, advanced.register(regular, 0));
    }

    // ---------------------------------------------------------------- equivalent mutant on l.99
    //
    // Mutant: CourseEnrollment l.99, "removed conditional - replaced equality check with false"
    // (the scholarship block on l.99-100 is skipped). It is equivalent: after l.93 and l.98 the
    // discount is already >= min(scholarshipPercent, 100), so l.100 never changes it.
    // This test is the executable half of that proof: it compares the method with a reference
    // formula that has NO scholarship block, over every scholarship percent from -50 to 250 and
    // every combination of the other inputs that the formula reads.

    private static long referenceWithoutLine100(long basePrice, Participant p) {
        int discount = Math.min(p.getMaximumDiscountPercent(), 100);
        boolean loyal = p.getCompletedCourses() > 0 && p.hasPassedPlacementTest()
                && (p.getAge() <= 30 || p instanceof ScholarshipParticipant);
        if (loyal) discount = Math.min(100, discount + 10);
        return basePrice - (basePrice * discount / 100);
    }

    @Test
    void equivalentMutant_line99_scholarshipBlockNeverChangesTheDiscount() {
        long basePrice = 9_973L;
        CourseEnrollment course = new CourseEnrollment(1, basePrice, false);
        for (int percent = -50; percent <= 250; percent++) {
            for (int completed : new int[] {-1, 0, 1, 4}) {
                for (boolean placement : new boolean[] {false, true}) {
                    for (int age : new int[] {30, 31}) {
                        Participant p = new ScholarshipParticipant("s", age, completed, false, placement, percent, false);
                        assertEquals(referenceWithoutLine100(basePrice, p), course.calculatePayableAmount(p),
                                "percent=" + percent + ", completed=" + completed + ", placement=" + placement
                                        + ", age=" + age);
                    }
                }
            }
        }
    }
}
