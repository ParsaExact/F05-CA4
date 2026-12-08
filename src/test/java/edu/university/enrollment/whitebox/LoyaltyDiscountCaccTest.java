package edu.university.enrollment.whitebox;

import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.Participant;
import edu.university.enrollment.ScholarshipParticipant;
import org.junit.jupiter.api.Test;

/**
 * CACC for the loyalty predicate in CourseEnrollment.calculatePayableAmount (the "TARGET: CACC"
 * expression, lines 95-97):
 *
 *     P = a && b && (c || d)
 *     a: completedCourses > 0      b: hasPassedPlacementTest()
 *     c: age <= 30                 d: participant instanceof ScholarshipParticipant
 *
 * A clause determines P when:  a: b && (c || d)   b: a && (c || d)   c: a && b && !d   d: a && b && !c
 *
 *   row | a b c d | P | participant                                   | pays (base price 1000)
 *   R1  | T T T F | T | regular,      1 course,  passed, age 30       | 750
 *   R2  | F T T F | F | regular,      0 courses, passed, age 30       | 950
 *   R3  | T F T F | F | regular,      1 course,  failed, age 30       | 850
 *   R4  | T T F F | F | regular,      1 course,  passed, age 31       | 850
 *   R5  | T T F T | T | scholarship 0%, 1 course, passed, age 31      | 750
 *
 * Pairs: a = (R1,R2), b = (R1,R3), c = (R1,R4), d = (R5,R4). In every pair only the major clause
 * changes, so the pairs also satisfy RACC.
 *
 * P is not returned; it is observed through the price. With 1 completed course the base discount is
 * 15%, so P = true gives 25% (750) and P = false gives 15% (850). The scholarship in R5 is 0% so that
 * the subclass changes nothing but clause d.
 */
class LoyaltyDiscountCaccTest {

    private static final CourseEnrollment COURSE = new CourseEnrollment(5, 1_000L, false);

    private static final long WITH_LOYALTY = 750L;
    private static final long WITHOUT_LOYALTY = 850L;

    private static long price(Participant p) {
        return COURSE.calculatePayableAmount(p);
    }

    private static Participant r1() { return new Participant("r1", 30, 1, false, true); }
    private static Participant r2() { return new Participant("r2", 30, 0, false, true); }
    private static Participant r3() { return new Participant("r3", 30, 1, false, false); }
    private static Participant r4() { return new Participant("r4", 31, 1, false, true); }
    private static Participant r5() { return new ScholarshipParticipant("r5", 31, 1, false, true, 0, false); }

    /** Major clause a (completedCourses > 0): R1 (a=T, P=T) against R2 (a=F, P=F). */
    @Test
    void cacc_majorClauseA_completedCourses_R1_vs_R2() {
        assertEquals(WITH_LOYALTY, price(r1()));
        // a also selects the base tier, so P=false shows as the newcomer price: 5%, not 5% + 10%
        assertEquals(950L, price(r2()));
    }

    /** Major clause b (placement test passed): R1 (b=T, P=T) against R3 (b=F, P=F). */
    @Test
    void cacc_majorClauseB_placementTest_R1_vs_R3() {
        assertEquals(WITH_LOYALTY, price(r1()));
        assertEquals(WITHOUT_LOYALTY, price(r3()));
    }

    /** Major clause c (age <= 30) with d=F: R1 (c=T, P=T) against R4 (c=F, P=F). */
    @Test
    void cacc_majorClauseC_ageAtMostThirty_R1_vs_R4() {
        assertEquals(WITH_LOYALTY, price(r1()));
        assertEquals(WITHOUT_LOYALTY, price(r4()));
    }

    /** Major clause d (scholarship participant) with c=F: R5 (d=T, P=T) against R4 (d=F, P=F). */
    @Test
    void cacc_majorClauseD_scholarshipParticipant_R5_vs_R4() {
        assertEquals(WITH_LOYALTY, price(r5()));
        assertEquals(WITHOUT_LOYALTY, price(r4()));
    }

    /**
     * Not a CACC requirement: with c=T clause d does not determine P, so (T T T T) cannot be used
     * as the "d = true" half of a pair. It is kept to show why branch coverage is weaker -- this
     * row and R4 cover both outcomes of every branch of (c || d) without ever showing that d matters.
     */
    @Test
    void masking_whenAgeIsAtMostThirty_theScholarshipClauseDoesNotDetermineThePredicate() {
        Participant youngScholar = new ScholarshipParticipant("s", 30, 1, false, true, 0, false);
        assertEquals(WITH_LOYALTY, price(youngScholar));
        assertEquals(WITH_LOYALTY, price(r1()));
    }
}
