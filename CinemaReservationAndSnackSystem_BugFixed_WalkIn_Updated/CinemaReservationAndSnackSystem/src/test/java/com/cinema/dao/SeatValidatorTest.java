package com.cinema.dao;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SeatValidatorTest {
    @Test void acceptsMultipleValidSeats(){assertEquals(List.of("A1","A2"),SeatValidator.normalizeAndValidate(List.of("a1","A2"),5,10));}
    @Test void rejectsDuplicateSeats(){assertThrows(IllegalArgumentException.class,()->SeatValidator.normalizeAndValidate(List.of("A1","a1"),5,10));}
    @Test void rejectsSeatOutsideLayout(){assertThrows(IllegalArgumentException.class,()->SeatValidator.normalizeAndValidate(List.of("Z99"),5,10));}
}
