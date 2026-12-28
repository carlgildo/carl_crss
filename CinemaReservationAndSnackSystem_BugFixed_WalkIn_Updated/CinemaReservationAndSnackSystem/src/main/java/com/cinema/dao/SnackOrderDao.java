package com.cinema.dao;

import com.cinema.model.Product;
import com.cinema.model.SnackOrder;
import com.cinema.model.SnackOrderItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.util.*;

/** Transaction-safe snack ordering, stock deduction, and payment recording. */
public class SnackOrderDao {
    public List<Product> getAvailableSnacks() throws SQLException {
        List<Product> result = new ArrayList<>();
        String sql = "SELECT id,name,category,price,stock,description FROM products "
                + "WHERE (LOWER(category) LIKE '%snack%' OR LOWER(category) LIKE '%drink%') AND stock > 0 ORDER BY name";
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            while (rs.next()) result.add(mapProduct(rs));
        }
        return result;
    }

    /** Creates a PENDING order. Stock is reserved only at successful cashier payment. */
    public int createPendingOrder(int customerId, Map<Integer, Integer> quantities) throws SQLException {
        if (quantities == null || quantities.isEmpty()) throw new IllegalArgumentException("Select at least one snack.");
        try (Connection c = DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                double total = 0.0;
                List<SnackOrderItem> items = new ArrayList<>();
                String productSql = "SELECT id,name,category,price,stock FROM products WHERE id=?";
                try (PreparedStatement ps = c.prepareStatement(productSql)) {
                    for (var entry : quantities.entrySet()) {
                        int productId = entry.getKey();
                        int quantity = entry.getValue();
                        if (quantity <= 0) throw new IllegalArgumentException("Snack quantity must be greater than zero.");
                        ps.setInt(1, productId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) throw new SQLException("A selected snack no longer exists (ID " + productId + ").");
                            String category = rs.getString("category").toLowerCase(Locale.ROOT);
                            if (!category.contains("snack") && !category.contains("drink")) throw new SQLException("Product ID " + productId + " is not categorized as a snack or drink.");
                            int stock = rs.getInt("stock");
                            if (stock < quantity) throw new SQLException("Insufficient stock for " + rs.getString("name") + ". Available: " + stock);
                            double price = rs.getDouble("price");
                            double line = money(price * quantity);
                            total = money(total + line);
                            items.add(new SnackOrderItem(productId, rs.getString("name"), quantity, price, line));
                        }
                    }
                }
                int orderId;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO snack_orders(customer_id,status,total_amount,expires_at) VALUES(?,'PENDING',?,datetime('now','localtime','+30 minutes'))", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, customerId); ps.setDouble(2, total); ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (keys.next()) orderId = keys.getInt(1);
                        else try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT last_insert_rowid()")) {
                            if (!rs.next()) throw new SQLException("Could not retrieve the new order ID.");
                            orderId = rs.getInt(1);
                        }
                    }
                }
                String itemSql = "INSERT INTO snack_order_items(order_id,product_id,product_name,quantity,unit_price,line_total) VALUES(?,?,?,?,?,?)";
                try (PreparedStatement ps = c.prepareStatement(itemSql)) {
                    for (SnackOrderItem item : items) {
                        ps.setInt(1, orderId); ps.setInt(2, item.productId()); ps.setString(3, item.productName());
                        ps.setInt(4, item.quantity()); ps.setDouble(5, item.unitPrice()); ps.setDouble(6, item.lineTotal()); ps.addBatch();
                    }
                    ps.executeBatch();
                }
                c.commit();
                return orderId;
            } catch (Exception e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                if (e instanceof SQLException se) throw se;
                if (e instanceof RuntimeException re) throw re;
                throw new SQLException("Could not create snack order.", e);
            } finally { c.setAutoCommit(true); }
        }
    }

    public List<SnackOrder> getPendingOrders() throws SQLException {
        expirePendingOrders();
        String sql = "SELECT o.id,o.customer_id,u.username,o.status,o.total_amount,o.created_at "
                + "FROM snack_orders o JOIN users u ON u.id=o.customer_id WHERE o.status='PENDING' ORDER BY o.id";
        return queryOrders(sql, null);
    }

    public List<SnackOrder> getOrdersForCustomer(int customerId) throws SQLException {
        return queryOrders("SELECT o.id,o.customer_id,u.username,o.status,o.total_amount,o.created_at "
                + "FROM snack_orders o JOIN users u ON u.id=o.customer_id WHERE o.customer_id=? ORDER BY o.id DESC", customerId);
    }

    public List<SnackOrderItem> getOrderItems(int orderId) throws SQLException {
        List<SnackOrderItem> items = new ArrayList<>();
        String sql = "SELECT product_id,product_name,quantity,unit_price,line_total FROM snack_order_items WHERE order_id=? ORDER BY id";
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) items.add(new SnackOrderItem(rs.getInt("product_id"), rs.getString("product_name"), rs.getInt("quantity"), rs.getDouble("unit_price"), rs.getDouble("line_total")));
            }
        }
        return items;
    }

    public boolean isSnackReferenceUsed(String referenceNo) throws SQLException {
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT 1 FROM snack_payments WHERE reference_no=? LIMIT 1")){
            p.setString(1,referenceNo);try(ResultSet r=p.executeQuery()){return r.next();}
        }
    }

    public boolean cancelPendingOrder(int orderId) throws SQLException {
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(
                "UPDATE snack_orders SET status='CANCELLED' WHERE id=? AND status='PENDING'")) {
            p.setInt(1,orderId); return p.executeUpdate()==1;
        }
    }

    /** Cashier voids a paid snack order before handover; stock is restored and payment is marked VOIDED. */
    public boolean voidPaidOrder(int orderId, int cashierId) throws SQLException {
        try(Connection c=DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                try(PreparedStatement q=c.prepareStatement("SELECT id FROM snack_payments WHERE order_id=? AND cashier_id=? AND payment_status='COMPLETED'")) {
                    q.setInt(1,orderId); q.setInt(2,cashierId); try(ResultSet r=q.executeQuery()){if(!r.next())throw new IllegalArgumentException("Completed snack sale not found for this cashier.");}
                }
                try(PreparedStatement q=c.prepareStatement("SELECT product_id,quantity FROM snack_order_items WHERE order_id=?")) {
                    q.setInt(1,orderId); try(ResultSet r=q.executeQuery()) { while(r.next()) { int productId=r.getInt(1); if(!r.wasNull()) try(PreparedStatement up=c.prepareStatement("UPDATE products SET stock=stock+?,updated_at=CURRENT_TIMESTAMP WHERE id=?")){up.setInt(1,r.getInt(2));up.setInt(2,productId);up.executeUpdate();} } }
                }
                try(PreparedStatement p=c.prepareStatement("UPDATE snack_orders SET status='CANCELLED' WHERE id=? AND status='PAID'")){p.setInt(1,orderId);if(p.executeUpdate()!=1)throw new IllegalArgumentException("Snack order is not eligible for voiding.");}
                try(PreparedStatement p=c.prepareStatement("UPDATE snack_payments SET payment_status='VOIDED' WHERE order_id=? AND cashier_id=? AND payment_status='COMPLETED'")){p.setInt(1,orderId);p.setInt(2,cashierId);if(p.executeUpdate()!=1)throw new SQLException("Payment status could not be updated.");}
                c.commit(); return true;
            } catch(Exception e) { c.rollback(); if(e instanceof SQLException se)throw se; if(e instanceof RuntimeException re)throw re; throw new SQLException(e); }
            finally { c.setAutoCommit(true); }
        }
    }

    public void expirePendingOrders() throws SQLException {
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("UPDATE snack_orders SET status='EXPIRED' WHERE status='PENDING' AND expires_at IS NOT NULL AND expires_at<=datetime('now','localtime')")){p.executeUpdate();}
    }

    /** Atomically deducts stock, marks the order paid, and records the cashier payment. */
    public boolean completePayment(int orderId, int cashierId, String method, double cashReceived) throws SQLException { return completePayment(orderId,cashierId,method,cashReceived,null); }
    public boolean completePayment(int orderId, int cashierId, String method, double cashReceived,String referenceNo) throws SQLException {
        expirePendingOrders();
        if (!Set.of("CASH", "GCASH").contains(method)) throw new IllegalArgumentException("Payment method must be CASH or GCASH.");
        if (!Double.isFinite(cashReceived) || cashReceived < 0) throw new IllegalArgumentException("Received payment must be a valid non-negative amount.");
        try (Connection c = DatabaseConnection.getConnection()) {
            c.setAutoCommit(false);
            try {
                double total;
                try (PreparedStatement ps = c.prepareStatement("SELECT total_amount,status FROM snack_orders WHERE id=?")) {
                    ps.setInt(1, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new SQLException("Order not found.");
                        if (!"PENDING".equals(rs.getString("status"))) throw new SQLException("This order is not pending payment.");
                        total = rs.getDouble("total_amount");
                    }
                }
                double received = money(cashReceived);
                if (received + 0.000001 < total) throw new SQLException("Payment is insufficient. Amount due: " + String.format(Locale.US, "%.2f", total));
                if ("GCASH".equals(method) && Math.abs(received - total) > 0.000001) throw new SQLException("For GCASH recording, enter the exact amount due.");
                if ("GCASH".equals(method) && (referenceNo==null || referenceNo.isBlank())) throw new SQLException("GCash reference number is required.");

                List<int[]> stockLines = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT product_id,quantity,product_name FROM snack_order_items WHERE order_id=?")) {
                    ps.setInt(1, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            int productId = rs.getInt("product_id");
                            if (rs.wasNull()) throw new SQLException("A snack in this order was removed from inventory. Payment cannot be completed.");
                            stockLines.add(new int[]{productId, rs.getInt("quantity")});
                        }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE products SET stock=stock-? WHERE id=? AND stock>=?")) {
                    for (int[] line : stockLines) {
                        ps.setInt(1, line[1]); ps.setInt(2, line[0]); ps.setInt(3, line[1]);
                        if (ps.executeUpdate() != 1) throw new SQLException("Insufficient stock for product ID " + line[0] + ". No payment was recorded.");
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE snack_orders SET status='PAID',paid_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'")) {
                    ps.setInt(1, orderId);
                    if (ps.executeUpdate() != 1) throw new SQLException("Order status changed. Payment was not recorded.");
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO snack_payments(order_id,cashier_id,amount,payment_method,cash_received,change_amount,reference_no) VALUES(?,?,?,?,?,?,?)")) {
                    ps.setInt(1, orderId); ps.setInt(2, cashierId); ps.setDouble(3, total); ps.setString(4, method);
                    ps.setDouble(5, received); ps.setDouble(6, money(received - total)); ps.setString(7,referenceNo); ps.executeUpdate();
                }
                c.commit();
                return true;
            } catch (Exception e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                if (e instanceof SQLException se) throw se;
                if (e instanceof RuntimeException re) throw re;
                throw new SQLException("Could not complete snack payment.", e);
            } finally { c.setAutoCommit(true); }
        }
    }

    public String cashierSalesToday(int cashierId) throws SQLException {
        String sql="SELECT COUNT(*) transactions,COALESCE(SUM(CASE WHEN payment_method='CASH' THEN amount ELSE 0 END),0) cash_total,COALESCE(SUM(CASE WHEN payment_method='GCASH' THEN amount ELSE 0 END),0) gcash_total,COALESCE(SUM(amount),0) total FROM snack_payments WHERE cashier_id=? AND payment_status='COMPLETED' AND date(paid_at,'localtime')=date('now','localtime')";
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){
            p.setInt(1,cashierId);try(ResultSet r=p.executeQuery()){r.next();return "Snack transactions: "+r.getInt("transactions")+" | Cash: "+String.format(Locale.US,"%.2f",r.getDouble("cash_total"))+" | GCash: "+String.format(Locale.US,"%.2f",r.getDouble("gcash_total"))+" | Total: "+String.format(Locale.US,"%.2f",r.getDouble("total"));}
        }
    }

    private List<SnackOrder> queryOrders(String sql, Integer customerId) throws SQLException {
        List<SnackOrder> orders = new ArrayList<>();
        try (Connection c = DatabaseConnection.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (customerId != null) ps.setInt(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) orders.add(new SnackOrder(rs.getInt("id"), rs.getInt("customer_id"), rs.getString("username"), rs.getString("status"), rs.getDouble("total_amount"), rs.getString("created_at")));
            }
        }
        return orders;
    }

    private Product mapProduct(ResultSet rs) throws SQLException {
        return new Product(rs.getInt("id"), rs.getString("name"), rs.getString("category"), rs.getDouble("price"), rs.getInt("stock"), rs.getString("description"));
    }
    private static double money(double value) { return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue(); }

    public String salesByCashier(String from,String to) throws SQLException {
        List<String> rows=new ArrayList<>();
        String sql="SELECT u.username,COUNT(sp.id) transactions,COALESCE(SUM(sp.amount),0) revenue FROM snack_payments sp JOIN users u ON u.id=sp.cashier_id WHERE sp.payment_status='COMPLETED' AND date(sp.paid_at,'localtime') BETWEEN date(?) AND date(?) GROUP BY u.id,u.username ORDER BY revenue DESC";
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,from);p.setString(2,to);try(ResultSet r=p.executeQuery()){while(r.next())rows.add(r.getString("username")+" | Snack transactions: "+r.getInt("transactions")+" | Revenue: "+String.format(Locale.US,"%.2f",r.getDouble("revenue")));}}
        return rows.isEmpty()?"No snack sales by cashier for this period.":String.join(System.lineSeparator(),rows);
    }

    public String salesSummary(String from,String to) throws SQLException {
        String sql="SELECT COUNT(*) paid_orders,COALESCE(SUM(total_amount),0) revenue FROM snack_orders WHERE status='PAID' AND date(paid_at,'localtime') BETWEEN date(?) AND date(?)";
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,from);p.setString(2,to);try(ResultSet r=p.executeQuery()){r.next();return "Paid snack orders: "+r.getInt("paid_orders")+" | Snack revenue: "+String.format(Locale.US,"%.2f",r.getDouble("revenue"));}}
    }
    public String salesSummary() throws SQLException {
        String sql = "SELECT COUNT(*) AS paid_orders, COALESCE(SUM(total_amount),0) AS revenue, " +
                "(SELECT COUNT(*) FROM snack_orders WHERE status='PENDING') AS pending_orders FROM snack_orders WHERE status='PAID'";
        try (Connection c = DatabaseConnection.getConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return "Paid snack orders: " + rs.getInt("paid_orders") + " | Snack revenue: " + String.format(Locale.US, "%.2f", rs.getDouble("revenue")) + " | Pending snack orders: " + rs.getInt("pending_orders");
        }
    }
}
