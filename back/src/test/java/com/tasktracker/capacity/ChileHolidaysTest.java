package com.tasktracker.capacity;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChileHolidaysTest {
    private static List<String> days(int year){
        return ChileHolidays.national(year).keySet().stream().map(d->d.toString().substring(5)).collect(Collectors.toList());
    }
    private static boolean holiday(String date){ return ChileHolidays.label(LocalDate.parse(date),"CL")!=null; }

    @Test void calculatesTheFullCalendarFor2026And2027(){
        assertEquals(List.of("01-01","04-03","04-04","05-01","05-21","06-21","06-29","07-16","08-15","09-18","09-19","10-12","10-31","11-01","12-08","12-25"),days(2026));
        assertEquals(List.of("01-01","03-26","03-27","05-01","05-21","06-21","06-28","07-16","08-15","09-17","09-18","09-19","10-11","10-31","11-01","12-08","12-25"),days(2027));
    }
    @Test void appliesTheMovingRulesInOtherYears(){
        assertTrue(holiday("2028-06-20"));
        assertTrue(holiday("2023-01-02"));
        assertTrue(holiday("2023-10-27"));
        assertTrue(holiday("2024-09-20"));
        assertTrue(holiday("2028-04-14"));
        assertFalse(holiday("2028-06-21"));
    }
    @Test void regionalHolidaysOnlyApplyToTheirRegion(){
        assertNotNull(ChileHolidays.label(LocalDate.parse("2027-06-07"),"CL-AP"));
        assertNull(ChileHolidays.label(LocalDate.parse("2027-06-07"),"CL-RM"));
    }
}
