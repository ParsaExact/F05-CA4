package edu.university.enrollment.baseline_ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.university.enrollment.ScholarshipParticipant;
import org.junit.jupiter.api.Test;

class ScholarshipParticipantTest {

    @Test
    void gettersReturnConstructorValues() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 0, false, false, 30, true);
        assertEquals(30, p.getScholarshipPercent());
        assertTrue(p.hasPrerequisiteWaiver());
    }

    @Test
    void lowScholarshipKeepsBaselineDiscount() {
        // no completed courses -> baseline 5%; scholarship 3% does not lower it
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 0, false, false, 3, false);
        assertEquals(5, p.getMaximumDiscountPercent());
    }

    @Test
    void highScholarshipOverridesBaselineDiscount() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 0, false, false, 20, false);
        assertEquals(20, p.getMaximumDiscountPercent());
    }

    @Test
    void scholarshipEqualToBaselineGivesBaseline() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 1, false, false, 15, false);
        assertEquals(15, p.getMaximumDiscountPercent());
    }

    @Test
    void scholarshipBelowBaselineWithCompletedCoursesKeepsFifteen() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 2, false, false, 10, false);
        assertEquals(15, p.getMaximumDiscountPercent());
    }

    @Test
    void waiverSatisfiesAdvancedPrerequisiteWithoutPlacementTest() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 0, false, false, 0, true);
        assertTrue(p.satisfiesCoursePrerequisite(true));
    }

    @Test
    void withoutWaiverFailedPlacementDoesNotSatisfyAdvancedCourse() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 0, false, false, 0, false);
        assertFalse(p.satisfiesCoursePrerequisite(true));
    }

    @Test
    void nonAdvancedCourseIsAlwaysSatisfied() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 0, false, false, 0, false);
        assertTrue(p.satisfiesCoursePrerequisite(false));
    }

    @Test
    void passedPlacementSatisfiesAdvancedCourseWithoutWaiver() {
        ScholarshipParticipant p = new ScholarshipParticipant("s1", 25, 0, false, true, 0, false);
        assertTrue(p.satisfiesCoursePrerequisite(true));
    }
}
