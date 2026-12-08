package edu.university.enrollment.blackbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import edu.university.enrollment.CourseEnrollment;
import edu.university.enrollment.CourseEnrollment.RegistrationResult;
import edu.university.enrollment.CourseEnrollment.Status;
import edu.university.enrollment.Participant;
import edu.university.enrollment.ScholarshipParticipant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * EP / BVA for the inputs that decide whether a registration is accepted:
 * course construction, id, age, history, blacklist, prerequisite and scholarship percent.
 *
 * Every boundary B is exercised as B-1, B, B+1. Each test varies exactly one input and keeps
 * all the others inside a valid partition, so a rejection can only be caused by the varied input.
 */
class RegistrationInputPartitionTest {

    private static final long NOW = 500L;
    private static final long PRICE = 1_000L;

    private static CourseEnrollment basicCourse() {
        return new CourseEnrollment(10, PRICE, false);
    }

    private static CourseEnrollment advancedCourse() {
        return new CourseEnrollment(10, PRICE, true);
    }

    /** Last audit entry; rejections are logged as REJECTED:id:reason. */
    private static String lastAudit(CourseEnrollment course) {
        List<String> log = course.getAuditLog();
        return log.get(log.size() - 1);
    }

    // ---------------------------------------------------------------- course construction

    @ParameterizedTest(name = "capacity {0} is invalid")
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void constructor_capacityBelowOne_isRejected(int capacity) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new CourseEnrollment(capacity, PRICE, false));
        assertEquals("capacity must be positive", e.getMessage());
    }

    @ParameterizedTest(name = "capacity {0} is valid")
    @ValueSource(ints = {1, 2, Integer.MAX_VALUE})
    void constructor_capacityOneOrMore_isAccepted(int capacity) {
        assertEquals(capacity, new CourseEnrollment(capacity, PRICE, false).getCapacity());
    }

    @ParameterizedTest(name = "base price {0} is invalid")
    @ValueSource(longs = {-1L, Long.MIN_VALUE})
    void constructor_negativeBasePrice_isRejected(long basePrice) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new CourseEnrollment(1, basePrice, false));
        assertEquals("basePrice cannot be negative", e.getMessage());
    }

    @ParameterizedTest(name = "base price {0} is valid, a newcomer pays {1}")
    @CsvSource({"0, 0", "1, 1", "1000, 950"})
    void constructor_zeroOrPositiveBasePrice_isAccepted(long basePrice, long expectedPayable) {
        CourseEnrollment course = new CourseEnrollment(1, basePrice, false);
        assertEquals(RegistrationResult.PAYMENT_REQUIRED,
                course.register(new Participant("p", 20, 0, false, false), NOW));
        assertEquals(expectedPayable, course.getPayableAmount("p"));
    }

    // ---------------------------------------------------------------- id

    @Test
    void id_null_isRejectedWhenTheParticipantIsBuilt() {
        NullPointerException e = assertThrows(NullPointerException.class,
                () -> new Participant(null, 20, 0, false, false));
        assertEquals("id", e.getMessage());
    }

    @Test
    void register_nullParticipant_throws() {
        NullPointerException e = assertThrows(NullPointerException.class,
                () -> basicCourse().register(null, NOW));
        assertEquals("participant", e.getMessage());
    }

    @ParameterizedTest(name = "blank id [{0}]")
    @ValueSource(strings = {"", " ", "   ", "\t", "\n \t"})
    void id_blank_isRejectedAsEmptyId(String id) {
        CourseEnrollment course = basicCourse();
        assertEquals(RegistrationResult.REJECTED,
                course.register(new Participant(id, 20, 0, false, false), NOW));
        // the id is trimmed by Participant, so every blank id collapses to the same key ""
        assertEquals(Status.REJECTED, course.getStatus(""));
        assertEquals("REJECTED::EMPTY_ID", lastAudit(course));
    }

    @ParameterizedTest(name = "id [{0}] is stored as [{1}]")
    @CsvSource(value = {"'a','a'", "' a ','a'", "'  ali reza\t','ali reza'"})
    void id_nonBlank_isAcceptedAndTrimmed(String rawId, String storedId) {
        CourseEnrollment course = basicCourse();
        assertEquals(RegistrationResult.PAYMENT_REQUIRED,
                course.register(new Participant(rawId, 20, 0, false, false), NOW));
        assertEquals(Status.PENDING_PAYMENT, course.getStatus(storedId));
    }

    @Test
    void id_paddedAndUnpaddedAreTheSameParticipant() {
        CourseEnrollment course = basicCourse();
        course.register(new Participant("s1", 20, 0, false, false), NOW);
        assertEquals(RegistrationResult.ALREADY_PROCESSED,
                course.register(new Participant("  s1 ", 40, 3, false, true), NOW));
    }

    // ---------------------------------------------------------------- age: [16, 100]

    @ParameterizedTest(name = "age {0} -> {1}")
    @CsvSource({
            // invalid low partition and its boundary
            "-2147483648, REJECTED", "-1, REJECTED", "0, REJECTED", "15, REJECTED",
            // valid partition: B, B+1 on the low side, B-1, B on the high side, one interior value
            "16, PAYMENT_REQUIRED", "17, PAYMENT_REQUIRED", "50, PAYMENT_REQUIRED",
            "99, PAYMENT_REQUIRED", "100, PAYMENT_REQUIRED",
            // invalid high partition and its boundary
            "101, REJECTED", "150, REJECTED", "2147483647, REJECTED"})
    void age_partitionsAndBoundaries(int age, RegistrationResult expected) {
        CourseEnrollment course = basicCourse();
        assertEquals(expected, course.register(new Participant("p", age, 0, false, false), NOW));
        if (expected == RegistrationResult.REJECTED) {
            assertEquals(Status.REJECTED, course.getStatus("p"));
            assertEquals("REJECTED:p:AGE_OUT_OF_RANGE", lastAudit(course));
            assertEquals(0L, course.getPayableAmount("p"));
        } else {
            assertEquals(Status.PENDING_PAYMENT, course.getStatus("p"));
        }
    }

    // ---------------------------------------------------------------- completed courses: >= 0

    @ParameterizedTest(name = "completedCourses {0} -> {1}")
    @CsvSource({
            "-2147483648, REJECTED", "-1, REJECTED",
            "0, PAYMENT_REQUIRED", "1, PAYMENT_REQUIRED", "40, PAYMENT_REQUIRED"})
    void completedCourses_partitionsAndBoundaries(int completed, RegistrationResult expected) {
        CourseEnrollment course = basicCourse();
        assertEquals(expected, course.register(new Participant("p", 20, completed, false, false), NOW));
        if (expected == RegistrationResult.REJECTED) {
            assertEquals("REJECTED:p:INVALID_HISTORY", lastAudit(course));
        }
    }

    // ---------------------------------------------------------------- blacklist

    @Test
    void blacklisted_isRejected() {
        CourseEnrollment course = basicCourse();
        assertEquals(RegistrationResult.REJECTED,
                course.register(new Participant("p", 20, 0, true, true), NOW));
        assertEquals("REJECTED:p:BLACKLISTED", lastAudit(course));
    }

    @Test
    void notBlacklisted_isAccepted() {
        assertEquals(RegistrationResult.PAYMENT_REQUIRED,
                basicCourse().register(new Participant("p", 20, 0, false, true), NOW));
    }

    // ---------------------------------------------------------------- prerequisite (dependent on subclass)

    /**
     * Decision table: advancedCourse x placementTestPassed x participant kind.
     * kind = R (regular), S (scholarship without waiver), W (scholarship with waiver).
     * The waiver only exists on the subclass, so the partition "advanced AND not passed" is
     * split by participant type -- an AI table that lists it once is not disjoint.
     */
    @ParameterizedTest(name = "advanced={0}, placementPassed={1}, kind={2} -> {3}")
    @CsvSource({
            "false, false, R, PAYMENT_REQUIRED",
            "false, true,  R, PAYMENT_REQUIRED",
            "true,  true,  R, PAYMENT_REQUIRED",
            "true,  false, R, REJECTED",
            "false, false, S, PAYMENT_REQUIRED",
            "true,  true,  S, PAYMENT_REQUIRED",
            "true,  false, S, REJECTED",
            "false, false, W, PAYMENT_REQUIRED",
            "true,  true,  W, PAYMENT_REQUIRED",
            "true,  false, W, PAYMENT_REQUIRED"})
    void prerequisite_decisionTable(boolean advanced, boolean placementPassed, String kind,
                                    RegistrationResult expected) {
        CourseEnrollment course = advanced ? advancedCourse() : basicCourse();
        Participant p = switch (kind) {
            case "R" -> new Participant("p", 20, 0, false, placementPassed);
            case "S" -> new ScholarshipParticipant("p", 20, 0, false, placementPassed, 50, false);
            default -> new ScholarshipParticipant("p", 20, 0, false, placementPassed, 50, true);
        };
        assertEquals(expected, course.register(p, NOW));
        if (expected == RegistrationResult.REJECTED) {
            assertEquals("REJECTED:p:PREREQUISITE", lastAudit(course));
        }
    }

    // ---------------------------------------------------------------- scholarship percent: [0, 100]

    @ParameterizedTest(name = "scholarshipPercent {0} -> {1}")
    @CsvSource({
            "-2147483648, REJECTED", "-50, REJECTED", "-1, REJECTED",
            "0, PAYMENT_REQUIRED", "1, PAYMENT_REQUIRED", "50, PAYMENT_REQUIRED",
            "99, PAYMENT_REQUIRED", "100, PAYMENT_REQUIRED",
            "101, REJECTED", "250, REJECTED", "2147483647, REJECTED"})
    void scholarshipPercent_partitionsAndBoundaries(int percent, RegistrationResult expected) {
        CourseEnrollment course = basicCourse();
        Participant p = new ScholarshipParticipant("p", 20, 0, false, false, percent, false);
        assertEquals(expected, course.register(p, NOW));
        if (expected == RegistrationResult.REJECTED) {
            assertEquals(Status.REJECTED, course.getStatus("p"));
            assertEquals("REJECTED:p:INVALID_SCHOLARSHIP", lastAudit(course));
        }
    }

    // ---------------------------------------------------------------- several invalid inputs at once

    /**
     * When more than one input is invalid the first failing rule wins, in the order
     * id, age, blacklist, history, prerequisite, scholarship.
     */
    @ParameterizedTest(name = "[{index}] {7}")
    @CsvSource({
            // id,  age, completed, blacklisted, placement, percent, waiver, expected reason
            "' ',  10,  -1, true,  false, 500, false, EMPTY_ID",
            "'p',  10,  -1, true,  false, 500, false, AGE_OUT_OF_RANGE",
            "'p',  20,  -1, true,  false, 500, false, BLACKLISTED",
            "'p',  20,  -1, false, false, 500, false, INVALID_HISTORY",
            "'p',  20,   0, false, false, 500, false, PREREQUISITE",
            "'p',  20,   0, false, false, 500, true,  INVALID_SCHOLARSHIP"})
    void validation_firstFailingRuleWins(String id, int age, int completed, boolean blacklisted,
                                         boolean placement, int percent, boolean waiver, String reason) {
        CourseEnrollment course = advancedCourse();
        Participant p = new ScholarshipParticipant(id, age, completed, blacklisted, placement, percent, waiver);
        assertEquals(RegistrationResult.REJECTED, course.register(p, NOW));
        assertEquals("REJECTED:" + id.trim() + ":" + reason, lastAudit(course));
    }

    @Test
    void rejectedParticipant_takesNoSeatAndIsNotQueued() {
        CourseEnrollment course = new CourseEnrollment(1, PRICE, false);
        course.register(new Participant("bad", 15, 0, false, false), NOW);
        assertEquals(RegistrationResult.PAYMENT_REQUIRED,
                course.register(new Participant("good", 16, 0, false, false), NOW));
        assertEquals(List.of(), course.getWaitlistSnapshot());
    }

    @Test
    void unknownParticipant_hasNoStatus() {
        assertNull(basicCourse().getStatus("nobody"));
    }
}
