package edu.university.enrollment.whitebox;

import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.CourseEnrollment.Status;
import edu.university.enrollment.Participant;
import edu.university.enrollment.ScholarshipParticipant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Edge-Pair coverage of CourseEnrollment.validateParticipant (the "TARGET: CFG" method, lines 79-88).
 *
 * CFG nodes (one node per short-circuit clause, one per return):
 *   N1  l.79  id.isBlank()            N2  l.79  return "EMPTY_ID"
 *   N3  l.80  age < 16                N4  l.80  age > 100          N5  l.80  return "AGE_OUT_OF_RANGE"
 *   N6  l.81  isBlacklisted()         N7  l.81  return "BLACKLISTED"
 *   N8  l.82  completedCourses < 0    N9  l.82  return "INVALID_HISTORY"
 *   N10 l.83  !satisfiesPrerequisite  N11 l.83  return "PREREQUISITE"
 *   N12 l.84  p instanceof Scholarship
 *   N13 l.85  percent < 0             N14 l.85  percent > 100      N15 l.86  return "INVALID_SCHOLARSHIP"
 *   N16 l.88  return null
 *
 * Test requirements: the 16 paths of length 2 plus the edge [1,2], which is on no longer path.
 * Ten of the 17 requirements end in a return node, and no test path can end in two return nodes,
 * so ten test paths is the minimum. validateParticipant is private; each path is driven through
 * register and identified by the reason code it writes to the audit log.
 */
class ValidateParticipantEdgePairTest {

    private static final long NOW = 100L;

    private static CourseEnrollment advancedCourse() {
        return new CourseEnrollment(5, 1_000L, true);
    }

    private static void assertRejected(Participant p, String reason) {
        CourseEnrollment course = advancedCourse();
        assertEquals(RegistrationResult.REJECTED, course.register(p, NOW));
        assertEquals(Status.REJECTED, course.getStatus(p.getId()));
        assertEquals(List.of("REJECTED:" + p.getId() + ":" + reason), course.getAuditLog());
    }

    private static void assertAccepted(Participant p) {
        CourseEnrollment course = advancedCourse();
        assertEquals(RegistrationResult.PAYMENT_REQUIRED, course.register(p, NOW));
        assertEquals(Status.PENDING_PAYMENT, course.getStatus(p.getId()));
    }

    /** P1 = [1,2]. TR: [1,2]. */
    @Test
    void p1_path_1_2_blankId() {
        assertRejected(new Participant("   ", 20, 0, false, true), "EMPTY_ID");
    }

    /** P2 = [1,3,5]. TR: [1,3,5]. */
    @Test
    void p2_path_1_3_5_ageBelowMinimum() {
        assertRejected(new Participant("p", 15, 0, false, true), "AGE_OUT_OF_RANGE");
    }

    /** P3 = [1,3,4,5]. TRs: [1,3,4], [3,4,5]. The second clause of line 80 decides. */
    @Test
    void p3_path_1_3_4_5_ageAboveMaximum() {
        assertRejected(new Participant("p", 101, 0, false, true), "AGE_OUT_OF_RANGE");
    }

    /** P4 = [1,3,4,6,7]. TRs: [3,4,6], [4,6,7]. */
    @Test
    void p4_path_1_3_4_6_7_blacklisted() {
        assertRejected(new Participant("p", 16, 0, true, true), "BLACKLISTED");
    }

    /** P5 = [1,3,4,6,8,9]. TRs: [4,6,8], [6,8,9]. */
    @Test
    void p5_path_1_3_4_6_8_9_negativeHistory() {
        assertRejected(new Participant("p", 100, -1, false, true), "INVALID_HISTORY");
    }

    /** P6 = [1,3,4,6,8,10,11]. TRs: [6,8,10], [8,10,11]. */
    @Test
    void p6_path_1_3_4_6_8_10_11_prerequisiteMissing() {
        assertRejected(new Participant("p", 20, 0, false, false), "PREREQUISITE");
    }

    /** P7 = [1,3,4,6,8,10,12,16]. TRs: [8,10,12], [10,12,16]. Regular participant skips lines 85-86. */
    @Test
    void p7_path_1_3_4_6_8_10_12_16_validRegularParticipant() {
        assertAccepted(new Participant("p", 20, 0, false, true));
    }

    /** P8 = [1,3,4,6,8,10,12,13,15]. TRs: [10,12,13], [12,13,15]. First clause of line 85 decides. */
    @Test
    void p8_path_1_3_4_6_8_10_12_13_15_negativeScholarship() {
        assertRejected(new ScholarshipParticipant("s", 20, 0, false, true, -1, false), "INVALID_SCHOLARSHIP");
    }

    /** P9 = [1,3,4,6,8,10,12,13,14,15]. TRs: [12,13,14], [13,14,15]. Second clause of line 85 decides. */
    @Test
    void p9_path_1_3_4_6_8_10_12_13_14_15_scholarshipAboveHundred() {
        assertRejected(new ScholarshipParticipant("s", 20, 0, false, true, 101, false), "INVALID_SCHOLARSHIP");
    }

    /** P10 = [1,3,4,6,8,10,12,13,14,16]. TR: [13,14,16]. */
    @Test
    void p10_path_1_3_4_6_8_10_12_13_14_16_validScholarshipParticipant() {
        assertAccepted(new ScholarshipParticipant("s", 20, 0, false, true, 100, false));
    }

    /**
     * Same path as P10, but the edge 10 -> 12 is taken through the overriding
     * ScholarshipParticipant.satisfiesCoursePrerequisite (waiver instead of placement test).
     * The CFG edge is the same; the dispatched method behind node N10 is not.
     */
    @Test
    void p10b_path_1_3_4_6_8_10_12_13_14_16_prerequisiteSatisfiedByWaiver() {
        assertAccepted(new ScholarshipParticipant("s", 20, 0, false, false, 0, true));
    }
}
