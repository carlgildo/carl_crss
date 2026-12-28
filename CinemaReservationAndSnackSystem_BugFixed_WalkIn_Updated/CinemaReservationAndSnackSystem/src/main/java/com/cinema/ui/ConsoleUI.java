package com.cinema.ui;

import com.cinema.dao.*;
import java.util.Scanner;

/** Physical cinema entry menu: staff login and Cashier-only registration; customers are served at the counter. */
public class ConsoleUI {
    private final Scanner scanner; private final Authentication authentication;
    public ConsoleUI(Scanner scanner, UserDao userDao, ActivityLogDao logDao) { this.scanner=scanner; this.authentication=new Authentication(scanner,userDao,logDao); }
    public void run() { boolean running=true; while(running) { System.out.println("\n==============================================\n       CINEMA RESERVATION AND SNACK SYSTEM\n             WALK-IN COUNTER SYSTEM\n=============================================="); System.out.println("1. Staff Login (Admin / Manager / Cashier)\n2. Register as Cashier (requires Admin approval)\n3. Exit"); System.out.print("Enter your choice: "); switch(scanner.nextLine().trim()) { case "1" -> authentication.login(); case "2" -> authentication.registerCashier(); case "3" -> {running=false;System.out.println("Application exited safely. Goodbye!");} default -> System.out.println("Invalid choice. Enter 1, 2, or 3."); } } }
}
