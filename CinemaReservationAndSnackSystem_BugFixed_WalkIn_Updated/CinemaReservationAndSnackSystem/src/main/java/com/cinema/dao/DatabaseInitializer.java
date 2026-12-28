package com.cinema.dao;

import com.cinema.security.PasswordHasher;
import java.sql.*;

/** Creates/upgrades the users table, audit table, and default administrator. */
public final class DatabaseInitializer {
    private static final String ADMIN_USERNAME = "admincrss";
    private static final String ADMIN_PASSWORD = "admincrss";
    private static final String[] ROLES = {"ADMIN", "MANAGER", "CASHIER", "CUSTOMER"};

    private DatabaseInitializer() { }

    public static void initialize() throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            if (!tableExists(connection, "users")) {
                createUsersTable(connection, "users");
            } else if (requiresMigration(connection)) {
                migrateUsersTable(connection);
            }
            createActivityLogsTable(connection);
            migrateActivityLogsIfNeeded(connection);
            createProductsTable(connection);
            createSnackOrderTables(connection);
            try(Statement st=connection.createStatement()){st.executeUpdate("UPDATE snack_orders SET status='EXPIRED' WHERE status='PENDING' AND expires_at IS NOT NULL AND expires_at<=datetime('now','localtime')");}
            new BookingDao().initializeTables();
            ensureColumn(connection, "activity_logs", "attempted_username", "TEXT");
            ensureColumn(connection, "activity_logs", "user_id", "INTEGER");
            ensureDefaultAdmin(connection);
        }
    }

    private static boolean tableExists(Connection c, String table) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    private static boolean requiresMigration(Connection c) throws SQLException {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='users'")) {
            if (!rs.next() || rs.getString(1) == null) return true;
            String sql = rs.getString(1).toUpperCase();
            for (String role : ROLES) if (!sql.contains("'" + role + "'")) return true;
            return !sql.contains("'APPROVED'") || !sql.contains("'PENDING'") || !sql.contains("'REJECTED'") || !sql.contains("'INACTIVE'");
        }
    }

    private static void createUsersTable(Connection c, String name) throws SQLException {
        String sql = "CREATE TABLE IF NOT EXISTS " + name + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "username TEXT NOT NULL COLLATE NOCASE UNIQUE,"
                + "password_hash TEXT NOT NULL,"
                + "role TEXT NOT NULL CHECK (role IN ('ADMIN','MANAGER','CASHIER','CUSTOMER')) ,"
                + "status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED','INACTIVE')) ,"
                + "created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)";
        try (Statement st = c.createStatement()) { st.execute(sql); }
    }

    /** Converts legacy TEACHER/STUDENT accounts to CUSTOMER and ACTIVE to APPROVED. */
    private static void migrateUsersTable(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) { st.execute("PRAGMA foreign_keys = OFF"); }
        boolean committed = false;
        try {
            c.setAutoCommit(false);
            try (Statement st = c.createStatement()) { st.execute("DROP TABLE IF EXISTS users_new"); }
            createUsersTable(c, "users_new");
            String copy = "INSERT INTO users_new (id,username,password_hash,role,status,created_at) "
                    + "SELECT id,username,password_hash, "
                    + "CASE WHEN role='ADMIN' THEN 'ADMIN' "
                    + "WHEN role='MANAGER' THEN 'MANAGER' WHEN role='CASHIER' THEN 'CASHIER' ELSE 'CUSTOMER' END, "
                    + "CASE WHEN status='ACTIVE' THEN 'APPROVED' "
                    + "WHEN status IN ('PENDING','APPROVED','REJECTED','INACTIVE') THEN status ELSE 'PENDING' END, "
                    + "created_at FROM users";
            try (Statement st = c.createStatement()) {
                st.executeUpdate(copy);
                st.execute("DROP TABLE users");
                st.execute("ALTER TABLE users_new RENAME TO users");
            }
            c.commit();
            committed = true;
        } finally {
            if (!committed) try { c.rollback(); } catch (SQLException ignored) { }
            c.setAutoCommit(true);
            try (Statement st = c.createStatement()) { st.execute("PRAGMA foreign_keys = ON"); }
        }
    }

    private static void createActivityLogsTable(Connection c) throws SQLException {
        String sql = "CREATE TABLE IF NOT EXISTS activity_logs ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "user_id INTEGER, attempted_username TEXT, action_type TEXT NOT NULL, description TEXT NOT NULL,"
                + "timestamp TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)";
        try (Statement st = c.createStatement()) { st.execute(sql); }
    }

    private static void createProductsTable(Connection c) throws SQLException {
        String sql = "CREATE TABLE IF NOT EXISTS products ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "name TEXT NOT NULL COLLATE NOCASE UNIQUE,"
                + "category TEXT NOT NULL,"
                + "price REAL NOT NULL CHECK(price >= 0),"
                + "stock INTEGER NOT NULL DEFAULT 0 CHECK(stock >= 0),"
                + "description TEXT NOT NULL DEFAULT '',"
                + "created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)";
        try (Statement st = c.createStatement()) { st.execute(sql); }
    }


    private static void createSnackOrderTables(Connection c) throws SQLException {
        String orders = "CREATE TABLE IF NOT EXISTS snack_orders ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "customer_id INTEGER NOT NULL,"
                + "status TEXT NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','PAID','CANCELLED','EXPIRED'))," 
                + "total_amount REAL NOT NULL CHECK(total_amount >= 0),"
                + "created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "paid_at TEXT," 
                + "FOREIGN KEY(customer_id) REFERENCES users(id) ON DELETE RESTRICT)";
        String items = "CREATE TABLE IF NOT EXISTS snack_order_items ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "order_id INTEGER NOT NULL,"
                + "product_id INTEGER," 
                + "product_name TEXT NOT NULL,"
                + "quantity INTEGER NOT NULL CHECK(quantity > 0),"
                + "unit_price REAL NOT NULL CHECK(unit_price >= 0),"
                + "line_total REAL NOT NULL CHECK(line_total >= 0),"
                + "FOREIGN KEY(order_id) REFERENCES snack_orders(id) ON DELETE CASCADE,"
                + "FOREIGN KEY(product_id) REFERENCES products(id) ON DELETE SET NULL)";
        String payments = "CREATE TABLE IF NOT EXISTS snack_payments ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "order_id INTEGER NOT NULL UNIQUE,"
                + "cashier_id INTEGER NOT NULL,"
                + "amount REAL NOT NULL CHECK(amount >= 0),"
                + "payment_method TEXT NOT NULL CHECK(payment_method IN ('CASH','GCASH'))," 
                + "cash_received REAL NOT NULL CHECK(cash_received >= amount),"
                + "change_amount REAL NOT NULL CHECK(change_amount >= 0),"
                + "paid_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "FOREIGN KEY(order_id) REFERENCES snack_orders(id) ON DELETE RESTRICT,"
                + "FOREIGN KEY(cashier_id) REFERENCES users(id) ON DELETE RESTRICT)";
        try (Statement st = c.createStatement()) {
            st.execute(orders);
            st.execute(items);
            st.execute(payments);
        }
        migrateSnackOrdersForExpiry(c);
        ensureColumn(c, "snack_orders", "expires_at", "TEXT");
        ensureColumn(c, "snack_payments", "reference_no", "TEXT");
        ensureColumn(c, "snack_payments", "payment_status", "TEXT NOT NULL DEFAULT 'COMPLETED'");
        try (Statement st = c.createStatement()) {
            st.execute("CREATE UNIQUE INDEX IF NOT EXISTS idx_snack_payment_reference ON snack_payments(reference_no) WHERE reference_no IS NOT NULL AND reference_no <> ''");
            st.execute("CREATE INDEX IF NOT EXISTS idx_snack_orders_status ON snack_orders(status)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_snack_orders_customer ON snack_orders(customer_id)");
            st.execute("CREATE INDEX IF NOT EXISTS idx_snack_items_order ON snack_order_items(order_id)");
        }
    }

    private static void migrateActivityLogsIfNeeded(Connection c) throws SQLException {
        boolean required=false, hasAttempt=false;
        try(Statement st=c.createStatement();ResultSet rs=st.executeQuery("PRAGMA table_info(activity_logs)")){
            while(rs.next()){if("user_id".equalsIgnoreCase(rs.getString("name")) && rs.getInt("notnull")==1)required=true;if("attempted_username".equalsIgnoreCase(rs.getString("name")))hasAttempt=true;}
        }
        if(!required && hasAttempt)return;
        try(Statement st=c.createStatement()){st.execute("PRAGMA foreign_keys=OFF");}
        boolean ok=false;try{c.setAutoCommit(false);try(Statement st=c.createStatement()){
            st.execute("CREATE TABLE activity_logs_new (id INTEGER PRIMARY KEY AUTOINCREMENT,user_id INTEGER,attempted_username TEXT,action_type TEXT NOT NULL,description TEXT NOT NULL,timestamp TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,FOREIGN KEY(user_id) REFERENCES users(id) ON DELETE CASCADE)");
            String attempted=hasAttempt?"attempted_username":"NULL";
            st.executeUpdate("INSERT INTO activity_logs_new(id,user_id,attempted_username,action_type,description,timestamp) SELECT id,user_id,"+attempted+",action_type,description,timestamp FROM activity_logs");
            st.execute("DROP TABLE activity_logs");st.execute("ALTER TABLE activity_logs_new RENAME TO activity_logs");
        }c.commit();ok=true;}finally{if(!ok)c.rollback();c.setAutoCommit(true);try(Statement st=c.createStatement()){st.execute("PRAGMA foreign_keys=ON");}}
    }

    private static void migrateSnackOrdersForExpiry(Connection c)throws SQLException{
        boolean needs=false;try(Statement st=c.createStatement();ResultSet rs=st.executeQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='snack_orders'")){if(rs.next()){String sql=rs.getString(1).toUpperCase();needs=!sql.contains("'EXPIRED'");}}
        if(!needs)return;
        try(Statement st=c.createStatement()){st.execute("PRAGMA foreign_keys=OFF");}
        boolean ok=false;try{c.setAutoCommit(false);try(Statement st=c.createStatement()){
            st.execute("CREATE TABLE snack_orders_new (id INTEGER PRIMARY KEY AUTOINCREMENT,customer_id INTEGER NOT NULL,status TEXT NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','PAID','CANCELLED','EXPIRED')),total_amount REAL NOT NULL CHECK(total_amount>=0),created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,paid_at TEXT,expires_at TEXT,FOREIGN KEY(customer_id) REFERENCES users(id) ON DELETE RESTRICT)");
            boolean hasExpiry=false;try(ResultSet cols=st.executeQuery("PRAGMA table_info(snack_orders)")){while(cols.next())if("expires_at".equalsIgnoreCase(cols.getString("name")))hasExpiry=true;}
            String expiry=hasExpiry?"expires_at":"NULL";
            st.executeUpdate("INSERT INTO snack_orders_new(id,customer_id,status,total_amount,created_at,paid_at,expires_at) SELECT id,customer_id,status,total_amount,created_at,paid_at,"+expiry+" FROM snack_orders");
            st.execute("DROP TABLE snack_orders");st.execute("ALTER TABLE snack_orders_new RENAME TO snack_orders");
        }c.commit();ok=true;}finally{if(!ok)c.rollback();c.setAutoCommit(true);try(Statement st=c.createStatement()){st.execute("PRAGMA foreign_keys=ON");}}
    }

    private static void ensureColumn(Connection c, String table, String column, String definition) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) if (column.equalsIgnoreCase(rs.getString("name"))) return;
        }
        try (Statement st = c.createStatement()) {
            st.execute("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
        }
    }

    private static void ensureDefaultAdmin(Connection c) throws SQLException {
        String hash;
        try { hash = PasswordHasher.hashPassword(ADMIN_PASSWORD); }
        catch (Exception e) { throw new SQLException("Could not hash default administrator password.", e); }

        // Upgrade the previous built-in account name without creating a duplicate.
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE users SET username=?, password_hash=?, role='ADMIN', status='APPROVED' WHERE username='cinema_admin' AND NOT EXISTS (SELECT 1 FROM users WHERE username=?)")) {
            ps.setString(1, ADMIN_USERNAME);
            ps.setString(2, hash);
            ps.setString(3, ADMIN_USERNAME);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT OR IGNORE INTO users(username,password_hash,role,status) VALUES(?,?,'ADMIN','APPROVED')")) {
            ps.setString(1, ADMIN_USERNAME);
            ps.setString(2, hash);
            ps.executeUpdate();
        }
    }
}
