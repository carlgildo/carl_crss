package com.cinema.ui;

import java.util.Scanner;

/** Reusable console input validation helpers. */
public final class InputHelper {
    private InputHelper() {}
    public static int readPositiveInt(Scanner scanner,String prompt,boolean allowZero){while(true){System.out.print(prompt);try{int value=Integer.parseInt(scanner.nextLine().trim());if(value>0||(allowZero&&value==0))return value;}catch(NumberFormatException ignored){}System.out.println(allowZero?"Enter a whole number zero or greater.":"Enter a positive whole number.");}}
    public static double readNonNegativeDouble(Scanner scanner,String prompt){while(true){System.out.print(prompt);try{double value=Double.parseDouble(scanner.nextLine().trim());if(Double.isFinite(value)&&value>=0)return value;}catch(NumberFormatException ignored){}System.out.println("Enter a valid amount zero or greater.");}}
    public static String readRequired(Scanner scanner,String prompt){while(true){System.out.print(prompt);String value=scanner.nextLine().trim();if(!value.isEmpty())return value;System.out.println("This field is required.");}}
}
