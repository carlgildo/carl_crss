package com.cinema.ui;

import com.cinema.dao.*;
import com.cinema.model.User;
import com.cinema.security.PasswordHasher;
import java.sql.SQLException;
import java.util.Optional;
import java.util.Scanner;

public class Authentication {
    private final Scanner scanner; private final UserDao userDao; private final ActivityLogDao logDao;
    public Authentication(Scanner scanner, UserDao userDao, ActivityLogDao logDao) { this.scanner=scanner; this.userDao=userDao; this.logDao=logDao; }


    public void registerCashier() {
        System.out.println("\n========== CASHIER REGISTRATION ==========");
        System.out.print("Choose username (4-50 letters/numbers/._-): ");
        String username = scanner.nextLine().trim();
        if (!username.matches("[A-Za-z0-9_.-]{4,50}")) {
            System.out.println("Invalid username. Use 4-50 letters, numbers, dot, underscore, or hyphen.");
            return;
        }
        System.out.print("Choose password (8-128 characters): ");
        String password = scanner.nextLine();
        if (password.length() < 8 || password.length() > 128) {
            System.out.println("Password must be 8-128 characters.");
            return;
        }
        try {
            String hash = PasswordHasher.hashPassword(password);
            if (userDao.registerCashier(username, hash)) {
                System.out.println("Cashier application submitted. Status: PENDING. Wait for Admin approval before logging in.");
                try { logDao.logCashierRegistration(username, "Cashier registration submitted for " + username); }
                catch (SQLException ignored) { /* The registration itself remains valid if the optional audit fails. */ }
            } else {
                System.out.println("Username already exists. Please choose another username.");
            }
        } catch (Exception e) {
            System.out.println("Cashier registration failed: " + e.getMessage());
        }
    }

    public void login() {
        System.out.println("\n========== LOGIN ==========");
        System.out.print("Enter username: "); String username=scanner.nextLine().trim();
        System.out.print("Enter password: "); String password=scanner.nextLine();
        if (username.isEmpty() || password.isEmpty()) { System.out.println("Username and password are required."); return; }
        try {
            Optional<User> found=userDao.findByUsername(username);
            if (found.isEmpty() || !PasswordHasher.verifyPassword(password, found.get().passwordHash())) { logFailed(username); System.out.println("Invalid username or password."); return; }
            User user=found.get();
            if (!java.util.Set.of("ADMIN","MANAGER","CASHIER").contains(user.role())) { logFailed(username); System.out.println("Login denied: only Admin, Manager, and Cashier accounts can sign in. Customers are served at the counter."); return; }
            if (!"APPROVED".equals(user.status())) {
                logFailed(username); System.out.println("Login denied: account status is " + user.status() + ". Please contact the administrator if needed."); return;
            }
            System.out.println("Login successful. Welcome, " + user.username() + " (" + user.role() + ").");
            safeLog(user.id(), "USER_LOGIN", "User " + user.username() + " logged in.");
            route(user);
            safeLog(user.id(), "USER_LOGOUT", "User " + user.username() + " logged out.");
        } catch (SQLException e) { System.out.println("Database error during login: " + e.getMessage()); }
        catch (Exception e) { System.out.println("Authentication error: " + e.getMessage()); }
    }

    private void route(User user) {
        switch (user.role()) {
            case "ADMIN" -> new AdminMenu(scanner, user, userDao, logDao).run();
            case "MANAGER", "CASHIER" -> new RoleDashboard(scanner, new ProductDao(), logDao).run(user);
            default -> System.out.println("Access denied: unsupported account role.");
        }
    }
    private void logFailed(String username) { try { logDao.logFailedLogin(username,"Failed login attempt for username: "+username); } catch(SQLException e) { System.out.println("Warning: failed login could not be logged."); } }
    private void safeLog(int id, String type, String description) {
        try { logDao.logAction(id,type,description); }
        catch (SQLException e) { System.out.println("Warning: activity could not be recorded: " + e.getMessage()); }
    }
}
