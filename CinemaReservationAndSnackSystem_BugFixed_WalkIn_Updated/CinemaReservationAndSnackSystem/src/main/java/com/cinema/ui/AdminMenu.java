package com.cinema.ui;

import com.cinema.dao.*;
import com.cinema.model.*;
import com.cinema.security.PasswordHasher;
import java.sql.SQLException;
import java.util.List;
import java.util.Scanner;

public class AdminMenu {
    private final Scanner scanner;
    private final User currentAdmin;
    private final UserDao userDao;
    private final ActivityLogDao logDao;
    private final RoleDashboard fullManagement;

    public AdminMenu(Scanner scanner, User currentAdmin, UserDao userDao, ActivityLogDao logDao) {
        this.scanner = scanner; this.currentAdmin = currentAdmin; this.userDao = userDao; this.logDao = logDao;
        this.fullManagement = new RoleDashboard(scanner, new ProductDao(), logDao);
    }

    public void run() {
        boolean running = true;
        while (running) {
            System.out.println("\n========== ADMIN MENU ==========");
            System.out.println("1. View All System Users");
            System.out.println("2. View Pending Cashier Registrations");
            System.out.println("3. Approve Pending Cashier Registration");
            System.out.println("4. Reject Pending Cashier Registration");
            System.out.println("5. Full System Management (Product / Movie / Showtime CRUD)");
            System.out.println("6. Staff Account Management (Add / View / Update / Deactivate / Reactivate)");
            System.out.println("7. View Activity Logs");
            System.out.println("8. Review Refund Requests");
            System.out.println("9. Change Admin Password");
            System.out.println("0. Logout");
            System.out.print("Enter your choice: ");
            switch (scanner.nextLine().trim()) {
                case "1" -> displayUsers(false);
                case "2" -> displayPendingStaff();
                case "3" -> approvePendingUser();
                case "4" -> rejectPendingUser();
                case "5" -> { try { fullManagement.runAdminFullManagement(currentAdmin); } catch (SQLException e) { System.out.println("Admin management operation failed: " + e.getMessage()); } }
                case "6" -> staffManagementMenu();
                case "7" -> auditMenu();
                case "8" -> reviewRefundRequests();
                case "9" -> changeAdminPassword();
                case "0" -> running = false;
                default -> System.out.println("Invalid choice. Enter 0 to 9.");
            }
        }
        System.out.println("Administrator logout successful.");
    }

    private void displayUsers(boolean pendingOnly) {
        try {
            List<User> users = pendingOnly ? userDao.getPendingUsers() : userDao.getAllUsers();
            System.out.println(pendingOnly ? "\n========== PENDING REGISTRATIONS ==========" : "\n========== ALL SYSTEM USERS ==========");
            printUsers(users);
        } catch (SQLException e) { System.out.println("Could not retrieve users: " + e.getMessage()); }
    }

    private void approvePendingUser() {
        try {
            List<User> pending = userDao.getPendingUsers().stream().filter(u -> u.role().equals("CASHIER")).toList();
            if (pending.isEmpty()) { System.out.println("There are no pending Cashier registrations."); return; }
            printUsers(pending);
            System.out.print("Enter pending Cashier ID to approve (0 to cancel): ");
            String raw = scanner.nextLine().trim();
            if ("0".equals(raw)) return;
            int id;
            try { id = Integer.parseInt(raw); } catch (NumberFormatException e) { System.out.println("Enter a numeric User ID."); return; }
            boolean isPending = pending.stream().anyMatch(u -> u.id() == id);
            if (!isPending) { System.out.println("That ID is not in the pending list."); return; }
            if (userDao.approveUser(id)) {
                safeLog("USER_APPROVED", "Admin " + currentAdmin.id() + " approved user " + id);
                System.out.println("User account " + id + " approved.");
            } else System.out.println("Approval was not completed.");
        } catch (SQLException e) { System.out.println("Could not approve user: " + e.getMessage()); }
    }

    private void displayPendingStaff() {
        try {
            List<User> pending = userDao.getPendingUsers().stream()
                    .filter(u -> u.role().equals("MANAGER") || u.role().equals("CASHIER")).toList();
            System.out.println("\n========== PENDING STAFF REGISTRATIONS ==========");
            printUsers(pending);
        } catch (SQLException e) { System.out.println("Could not retrieve pending staff: " + e.getMessage()); }
    }

    private void rejectPendingUser() {
        try {
            List<User> pending = userDao.getPendingUsers().stream()
                    .filter(u -> u.role().equals("CASHIER")).toList();
            if (pending.isEmpty()) { System.out.println("No pending Cashier registrations."); return; }
            printUsers(pending);
            System.out.print("Cashier ID to reject (0 to cancel): ");
            int id = readPositiveId();
            if (id == 0) return;
            if (userDao.rejectUser(id)) {
                safeLog("USER_REJECTED", "Admin " + currentAdmin.id() + " rejected Cashier registration ID " + id);
                System.out.println("Cashier registration rejected.");
            } else System.out.println("No matching pending Cashier registration.");
        } catch (SQLException e) { System.out.println("Could not reject registration: " + e.getMessage()); }
    }

    private void changeAdminPassword(){System.out.print("Current password: ");String current=scanner.nextLine();System.out.print("New password (8-128 chars): ");String next=scanner.nextLine();if(next.length()<8||next.length()>128){System.out.println("Password must be 8-128 characters.");return;}try{if(userDao.updatePassword(currentAdmin.id(),current,next)){safeLog("PASSWORD_CHANGED","Administrator changed password.");System.out.println("Password changed successfully.");}else System.out.println("Current password is incorrect.");}catch(SQLException e){System.out.println("Password change failed: "+e.getMessage());}}

    private void reviewRefundRequests() {
        try {
            com.cinema.dao.BookingDao dao=new com.cinema.dao.BookingDao();
            var requests=dao.refundRequests();
            if(requests.isEmpty()){System.out.println("No refund requests require review.");return;}
            for(var b:requests){
                System.out.printf("ID %d | %s | %s | %s | Seats %s | %.2f | %s%n",b.id(),b.reference(),b.customer(),b.movie(),b.seats(),b.total(),b.refundStatus());
                System.out.println("  Reason: " + b.refundReason());
            }
            System.out.print("Booking ID to resolve (0 to cancel): "); int id=readPositiveId(); if(id==0)return;
            System.out.print("1. Approve refund  2. Reject refund: "); String choice=scanner.nextLine().trim();
            if(!choice.equals("1")&&!choice.equals("2")){System.out.println("Invalid choice.");return;}
            if(dao.resolveRefund(id,choice.equals("1"))){safeLog(choice.equals("1")?"REFUND_APPROVED":"REFUND_REJECTED","Admin "+currentAdmin.id()+" resolved refund for booking "+id);System.out.println("Refund status updated.");}
            else System.out.println("Refund request not found or already resolved.");
        } catch(SQLException e){System.out.println("Refund review failed: "+e.getMessage());}
    }

    private void createStaffAccount() {
        System.out.println("\n========== CREATE STAFF ACCOUNT ==========");
        System.out.print("Enter username (4-50 characters): ");
        String username = scanner.nextLine().trim();
        if (!validUsername(username)) { System.out.println("Invalid username format or length."); return; }
        System.out.print("Enter password (8-128 characters): ");
        String password = scanner.nextLine();
        if (password.length() < 8 || password.length() > 128) { System.out.println("Password must be 8-128 characters."); return; }
        System.out.println("1. MANAGER\n2. CASHIER");
        System.out.print("Select staff role: ");
        String role = switch (scanner.nextLine().trim()) { case "1" -> "MANAGER"; case "2" -> "CASHIER"; default -> null; };
        if (role == null) { System.out.println("Invalid role."); return; }
        try {
            String hash = PasswordHasher.hashPassword(password);
            if (userDao.createStaffAccount(username, hash, role)) {
                safeLog("STAFF_ACCOUNT_CREATED", "Admin " + currentAdmin.id() + " created " + role + " account " + username);
                System.out.println(role + " account created and APPROVED.");
            } else System.out.println("Username already exists.");
        } catch (Exception e) { System.out.println("Could not create staff account: " + e.getMessage()); }
    }

    private void staffManagementMenu() {
        boolean open = true;
        while (open) {
            System.out.println("\n========== STAFF ACCOUNT MANAGEMENT ==========");
            System.out.println("1. View Staff Accounts");
            System.out.println("2. Add Staff Account");
            System.out.println("3. Update Staff Username / Role");
            System.out.println("4. Deactivate Staff Account");
            System.out.println("5. Reactivate Staff Account");
            System.out.println("0. Return");
            System.out.print("Enter choice: ");
            switch (scanner.nextLine().trim()) {
                case "1" -> displayStaff();
                case "2" -> createStaffAccount();
                case "3" -> updateStaffAccount();
                case "4" -> changeStaffStatus(false);
                case "5" -> changeStaffStatus(true);
                case "0" -> open = false;
                default -> System.out.println("Invalid choice.");
            }
        }
    }

    private void displayStaff() {
        try {
            List<User> staff = userDao.getAllUsers().stream()
                    .filter(u -> u.role().equals("MANAGER") || u.role().equals("CASHIER")).toList();
            System.out.println("\n--- STAFF ACCOUNTS ---");
            printUsers(staff);
        } catch (SQLException e) { System.out.println("Could not retrieve staff: " + e.getMessage()); }
    }

    private void updateStaffAccount() {
        displayStaff();
        System.out.print("Staff User ID to update (0 to cancel): ");
        int id = readPositiveId(); if (id == 0) return;
        try {
            User old = userDao.getAllUsers().stream().filter(u -> u.id() == id &&
                    (u.role().equals("MANAGER") || u.role().equals("CASHIER"))).findFirst().orElse(null);
            if (old == null) { System.out.println("Staff account not found."); return; }
            System.out.print("New username [" + old.username() + "]: ");
            String username = scanner.nextLine().trim(); if (username.isEmpty()) username = old.username();
            if (!validUsername(username)) { System.out.println("Invalid username format or length."); return; }
            System.out.println("1. MANAGER  2. CASHIER");
            System.out.print("New role [" + old.role() + "] (ENTER to keep): ");
            String choice = scanner.nextLine().trim();
            String role = choice.isEmpty() ? old.role() : choice.equals("1") ? "MANAGER" : choice.equals("2") ? "CASHIER" : null;
            if (role == null) { System.out.println("Invalid role."); return; }
            if (userDao.updateStaffAccount(id, username, role)) {
                safeLog("STAFF_ACCOUNT_UPDATED", "Admin " + currentAdmin.id() + " updated staff ID " + id + " to " + username + "/" + role);
                System.out.println("Staff account updated. Existing password was not changed.");
            } else System.out.println("Staff account was not updated. It may be inactive or no longer exist.");
        } catch (SQLException | IllegalArgumentException e) { System.out.println("Could not update staff account: " + e.getMessage()); }
    }

    private void changeStaffStatus(boolean active) {
        displayStaff();
        System.out.print("Staff User ID (0 to cancel): ");
        int id = readPositiveId(); if (id == 0) return;
        try {
            if (userDao.setStaffActive(id, active)) {
                safeLog(active ? "STAFF_ACCOUNT_REACTIVATED" : "STAFF_ACCOUNT_DEACTIVATED",
                        "Admin " + currentAdmin.id() + (active ? " reactivated" : " deactivated") + " staff ID " + id);
                System.out.println(active ? "Staff account reactivated. Login is allowed again." : "Staff account deactivated. Login is blocked; transaction history is preserved.");
            } else System.out.println("No matching staff account in the required status was found.");
        } catch (SQLException e) { System.out.println("Could not change staff status: " + e.getMessage()); }
    }

    private int readPositiveId() {
        String raw = scanner.nextLine().trim();
        if (raw.equals("0")) return 0;
        try { int id = Integer.parseInt(raw); if (id > 0) return id; }
        catch (NumberFormatException ignored) { }
        System.out.println("Enter a positive numeric ID or 0 to cancel."); return 0;
    }

    private void auditMenu() {
        boolean open = true;
        while (open) {
            System.out.println("\n========== ACTIVITY LOGS ==========");
            System.out.println("1. View All Logs\n2. Filter Logs by User ID\n3. Clear All Logs\n4. Return");
            System.out.print("Enter choice: ");
            switch (scanner.nextLine().trim()) {
                case "1" -> showLogs(null);
                case "2" -> {
                    System.out.print("Enter numeric User ID: ");
                    try { showLogs(Integer.parseInt(scanner.nextLine().trim())); }
                    catch (NumberFormatException e) { System.out.println("User ID must be numeric."); }
                }
                case "3" -> {
                    System.out.print("Are you sure you want to clear all logs? (Y/N): ");
                    if ("Y".equalsIgnoreCase(scanner.nextLine().trim())) {
                        try { int count = logDao.clearAllLogs(); safeLog("LOGS_CLEARED", "Admin " + currentAdmin.id() + " cleared " + count + " activity log(s)."); System.out.println(count + " log(s) deleted; LOGS_CLEARED event recorded."); }
                        catch (SQLException e) { System.out.println("Could not clear logs: " + e.getMessage()); }
                    } else System.out.println("Clear action cancelled.");
                }
                case "4" -> open = false;
                default -> System.out.println("Invalid choice.");
            }
        }
    }

    private void showLogs(Integer userId) {
        try {
            List<ActivityLog> logs = userId == null ? logDao.getAllLogs() : logDao.getLogsByUserId(userId);
            System.out.printf("%-5s | %-8s | %-22s | %-45s | %-20s%n", "ID", "USER ID", "ACTION TYPE", "DESCRIPTION", "TIMESTAMP");
            for (ActivityLog l : logs) System.out.printf("%-5d | %-8d | %-22s | %-45s | %-20s%n", l.id(), l.userId(), fit(l.actionType(),22), fit(l.description(),45), l.timestamp());
            if (logs.isEmpty()) System.out.println("No activity logs found.");
        } catch (SQLException e) { System.out.println("Could not retrieve logs: " + e.getMessage()); }
    }

    private void printUsers(List<User> users) {
        System.out.printf("%-6s | %-22s | %-10s | %-10s%n", "ID", "USERNAME", "ROLE", "STATUS");
        for (User u : users) System.out.printf("%-6d | %-22s | %-10s | %-10s%n", u.id(), fit(u.username(),22), u.role(), u.status());
        if (users.isEmpty()) System.out.println("No users found.");
    }
    private void safeLog(String type, String desc) {
        try { logDao.logAction(currentAdmin.id(), type, desc); }
        catch (SQLException e) { System.out.println("Warning: operation succeeded but audit log failed: " + e.getMessage()); }
    }
    private boolean validUsername(String s) { return s.length() >= 4 && s.length() <= 50 && s.matches("[A-Za-z0-9_.-]+"); }
    private String fit(String s, int n) { return s.length() <= n ? s : s.substring(0,n-1) + "…"; }
}
