package com.cinema.dao;

import java.util.*;

/** Pure seat-layout validation shared by booking workflows and unit tests. */
public final class SeatValidator {
    private SeatValidator() {}
    public static List<String> normalizeAndValidate(List<String> requested,int rows,int seatsPerRow){
        if(requested==null||requested.isEmpty())throw new IllegalArgumentException("Select at least one seat.");
        List<String> seats=requested.stream().map(x->x==null?"":x.trim().toUpperCase(Locale.ROOT)).toList();
        if(seats.stream().anyMatch(String::isBlank))throw new IllegalArgumentException("Seat number cannot be blank.");
        if(new HashSet<>(seats).size()!=seats.size())throw new IllegalArgumentException("Duplicate seat selected.");
        Set<String> valid=new HashSet<>();for(int row=0;row<rows;row++)for(int n=1;n<=seatsPerRow;n++)valid.add(""+(char)('A'+row)+n);
        if(!valid.containsAll(seats))throw new IllegalArgumentException("One or more seat numbers are invalid for this showtime.");
        return seats;
    }
}
