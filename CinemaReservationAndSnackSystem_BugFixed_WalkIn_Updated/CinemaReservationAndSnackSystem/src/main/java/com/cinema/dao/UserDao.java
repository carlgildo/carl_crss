package com.cinema.dao;

import com.cinema.model.User;
import java.sql.*;
import java.util.*;

public class UserDao {
    private static final Set<String> STAFF_ROLES = Set.of("MANAGER", "CASHIER");

    /** Public self-registration is restricted to Cashier applicants; Admin approval is required. */
    public boolean registerCashier(String username, String passwordHash) throws SQLException {
        return insertUser(username, passwordHash, "CASHIER", "PENDING");
    }

    /** Admin-created staff accounts are approved immediately. */
    public boolean createStaffAccount(String username, String passwordHash, String role) throws SQLException {
        if (!STAFF_ROLES.contains(role)) throw new IllegalArgumentException("Staff role must be MANAGER or CASHIER.");
        return insertUser(username, passwordHash, role, "APPROVED");
    }

    private boolean insertUser(String username, String passwordHash, String role, String status) throws SQLException {
        String sql = "INSERT INTO users(username,password_hash,role,status) VALUES(?,?,?,?)";
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username); ps.setString(2, passwordHash); ps.setString(3, role); ps.setString(4, status);
            ps.executeUpdate(); return true;
        } catch (SQLException e) {
            if (e.getErrorCode() == 19 || (e.getMessage() != null && e.getMessage().toLowerCase().contains("unique"))) return false;
            throw e;
        }
    }

    public Optional<User> findByUsername(String username) throws SQLException {
        String sql = "SELECT id,username,password_hash,role,status FROM users WHERE username=?";
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? Optional.of(map(rs)) : Optional.empty(); }
        }
    }

    public List<User> getAllUsers() throws SQLException { return query("SELECT id,username,password_hash,role,status FROM users ORDER BY id"); }
    public List<User> getPendingUsers() throws SQLException { return query("SELECT id,username,password_hash,role,status FROM users WHERE status='PENDING' ORDER BY id"); }

    public boolean approveUser(int userId) throws SQLException {
        String sql = "UPDATE users SET status = 'APPROVED' WHERE id = ? AND role IN ('MANAGER','CASHIER') AND status='PENDING';";
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId); return ps.executeUpdate() == 1;
        }
    }


    /** Updates a staff member's username and role without changing their password. */
    public boolean updateStaffAccount(int userId, String username, String role) throws SQLException {
        if (!STAFF_ROLES.contains(role)) throw new IllegalArgumentException("Staff role must be MANAGER or CASHIER.");
        String sql = "UPDATE users SET username=?, role=? WHERE id=? AND role IN ('MANAGER','CASHIER')";
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, username.trim()); ps.setString(2, role); ps.setInt(3, userId);
            return ps.executeUpdate() == 1;
        } catch (SQLException e) {
            if (e.getErrorCode() == 19 || (e.getMessage() != null && e.getMessage().toLowerCase().contains("unique")))
                throw new IllegalArgumentException("That username is already in use.", e);
            throw e;
        }
    }

    /** Staff accounts are deactivated, not physically deleted, to preserve transaction history. */
    public boolean setStaffActive(int userId, boolean active) throws SQLException {
        String sql = active
                ? "UPDATE users SET status='APPROVED' WHERE id=? AND role IN ('MANAGER','CASHIER') AND status='INACTIVE'"
                : "UPDATE users SET status='INACTIVE' WHERE id=? AND role IN ('MANAGER','CASHIER') AND status='APPROVED'";
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, userId); return ps.executeUpdate() == 1;
        }
    }


    public boolean rejectUser(int userId) throws SQLException {
        try (Connection c=DatabaseConnection.getConnection(); PreparedStatement ps=c.prepareStatement("UPDATE users SET status='REJECTED' WHERE id=? AND status='PENDING' AND role IN ('MANAGER','CASHIER')")) { ps.setInt(1,userId); return ps.executeUpdate()==1; }
    }

    public int getOrCreateWalkInCustomer() throws SQLException {
        try (Connection c=DatabaseConnection.getConnection()) {
            try (PreparedStatement q=c.prepareStatement("SELECT id FROM users WHERE username='walkin_customer'"); ResultSet r=q.executeQuery()) { if(r.next()) return r.getInt(1); }
            String hash; try { hash=com.cinema.security.PasswordHasher.hashPassword(java.util.UUID.randomUUID().toString()); } catch(Exception e) { throw new SQLException("Cannot initialize walk-in account",e); }
            try (PreparedStatement p=c.prepareStatement("INSERT OR IGNORE INTO users(username,password_hash,role,status) VALUES('walkin_customer',?,'CUSTOMER','INACTIVE')")) { p.setString(1,hash); p.executeUpdate(); }
            try (PreparedStatement q=c.prepareStatement("SELECT id FROM users WHERE username='walkin_customer'"); ResultSet r=q.executeQuery()) { if(r.next()) return r.getInt(1); }
            throw new SQLException("Walk-in customer account could not be created.");
        }
    }

    public boolean updatePassword(int userId, String currentPassword, String newPassword) throws SQLException {
        try (Connection c=DatabaseConnection.getConnection(); PreparedStatement q=c.prepareStatement("SELECT password_hash FROM users WHERE id=?")) {
            q.setInt(1,userId); try(ResultSet r=q.executeQuery()) { if(!r.next()) return false; try { if(!com.cinema.security.PasswordHasher.verifyPassword(currentPassword,r.getString(1))) return false; } catch(Exception ex) { throw new SQLException("Could not verify current password",ex); } }
        }
        String hash; try { hash=com.cinema.security.PasswordHasher.hashPassword(newPassword); } catch(Exception e) { throw new SQLException("Password hashing failed",e); }
        try(Connection c=DatabaseConnection.getConnection(); PreparedStatement p=c.prepareStatement("UPDATE users SET password_hash=? WHERE id=?")){p.setString(1,hash);p.setInt(2,userId);return p.executeUpdate()==1;}
    }

    private List<User> query(String sql) throws SQLException {
        List<User> list = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) list.add(map(rs));
        }
        return list;
    }

    private User map(ResultSet rs) throws SQLException {
        return new User(rs.getInt("id"), rs.getString("username"), rs.getString("password_hash"), rs.getString("role"), rs.getString("status"));
    }
}
