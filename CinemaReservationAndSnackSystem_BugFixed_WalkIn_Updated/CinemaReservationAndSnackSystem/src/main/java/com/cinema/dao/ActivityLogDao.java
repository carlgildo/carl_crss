package com.cinema.dao;

import com.cinema.model.ActivityLog;
import java.sql.*;
import java.util.*;

public class ActivityLogDao {
    public void logAction(int userId, String actionType, String description) throws SQLException {
        try (Connection c=DatabaseConnection.getConnection(); PreparedStatement ps=c.prepareStatement("INSERT INTO activity_logs(user_id,action_type,description) VALUES(?,?,?)")) { ps.setInt(1,userId); ps.setString(2,actionType); ps.setString(3,description); ps.executeUpdate(); }
    }
    public void logCashierRegistration(String username, String description) throws SQLException {
        try (Connection c=DatabaseConnection.getConnection(); PreparedStatement ps=c.prepareStatement(
                "INSERT INTO activity_logs(user_id,attempted_username,action_type,description) VALUES(NULL,?,'USER_REGISTERED',?)")) {
            ps.setString(1, username); ps.setString(2, description); ps.executeUpdate();
        }
    }
    public void logFailedLogin(String username, String description) throws SQLException {
        try (Connection c=DatabaseConnection.getConnection(); PreparedStatement ps=c.prepareStatement("INSERT INTO activity_logs(user_id,attempted_username,action_type,description) VALUES(NULL,?,'LOGIN_FAILED',?)")) { ps.setString(1,username); ps.setString(2,description); ps.executeUpdate(); }
    }
    public List<ActivityLog> getAllLogs() throws SQLException { return query("SELECT * FROM activity_logs ORDER BY timestamp DESC,id DESC", null); }
    public List<ActivityLog> getLogsByUserId(int userId) throws SQLException { return query("SELECT * FROM activity_logs WHERE user_id=? ORDER BY timestamp DESC,id DESC", userId); }
    public int clearAllLogs() throws SQLException { try (Connection c=DatabaseConnection.getConnection(); PreparedStatement ps=c.prepareStatement("DELETE FROM activity_logs")) { return ps.executeUpdate(); } }
    private List<ActivityLog> query(String sql, Integer userId) throws SQLException {
        List<ActivityLog> logs=new ArrayList<>(); try(Connection c=DatabaseConnection.getConnection(); PreparedStatement ps=c.prepareStatement(sql)){ if(userId!=null)ps.setInt(1,userId); try(ResultSet rs=ps.executeQuery()){while(rs.next()){int id=rs.getInt("user_id"); if(rs.wasNull()) id=0; logs.add(new ActivityLog(rs.getInt("id"),id,rs.getString("action_type"),rs.getString("description"),rs.getString("timestamp")));}}} return logs;
    }
}
