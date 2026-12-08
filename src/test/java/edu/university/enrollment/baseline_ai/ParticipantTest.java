package edu.university.enrollment.baseline_ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.university.enrollment.Participant;
import org.junit.jupiter.api.Test;

class ParticipantTest {

    @Test
    void idIsTrimmedOnConstruction() {
        assertEquals("s-1", new Participant("  s-1 ", 20, 0, false, false).getId());
    }

    @Test
    void blankIdIsTrimmedToEmptyString() {
        assertEquals("", new Participant("   ", 20, 0, false, false).getId());
    }

    @Test
    void nullIdIsRejected() {
        assertThrows(NullPointerException.class,
                () -> new Participant(null, 20, 0, false, false));
    }

    @Test
    void gettersReturnConstructorValues() {
        Participant p = new Participant("s1", 42, 3, true, true);
        assertEquals(42, p.getAge());
        assertEquals(3, p.getCompletedCourses());
        assertTrue(p.isBlacklisted());
        assertTrue(p.hasPassedPlacementTest());
    }

    @Test
    void maxDiscountIsFivePercentWithoutCompletedCourses() {
        assertEquals(5, new Participant("s1", 25, 0, false, false).getMaximumDiscountPercent());
    }

    @Test
    void maxDiscountIsFifteenPercentWithOneCompletedCourse() {
        assertEquals(15, new Participant("s1", 25, 1, false, false).getMaximumDiscountPercent());
    }

    @Test
    void nonAdvancedCourseHasNoPrerequisiteRequirement() {
        assertTrue(new Participant("s1", 25, 0, false, false).satisfiesCoursePrerequisite(false));
    }

    @Test
    void advancedCourseRequiresPassedPlacementTest() {
        Participant failed = new Participant("s1", 25, 0, false, false);
        Participant passed = new Participant("s2", 25, 0, false, true);
        assertFalse(failed.satisfiesCoursePrerequisite(true));
        assertTrue(passed.satisfiesCoursePrerequisite(true));
    }
}
