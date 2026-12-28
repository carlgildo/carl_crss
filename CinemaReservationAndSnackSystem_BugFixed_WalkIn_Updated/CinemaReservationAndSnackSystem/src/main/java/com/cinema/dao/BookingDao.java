package com.cinema.dao;

import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Movie, showtime, seat reservation, ticket payment and cancellation persistence. */
public class BookingDao {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String SEATS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    public void initializeTables() throws SQLException {
        try (Connection c = DatabaseConnection.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS movies (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL COLLATE NOCASE UNIQUE, genre TEXT NOT NULL, duration_minutes INTEGER NOT NULL CHECK(duration_minutes > 0), rating TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS showtimes (id INTEGER PRIMARY KEY AUTOINCREMENT, movie_id INTEGER NOT NULL, starts_at TEXT NOT NULL, ticket_price REAL NOT NULL CHECK(ticket_price >= 0), rows_count INTEGER NOT NULL DEFAULT 5 CHECK(rows_count BETWEEN 1 AND 26), seats_per_row INTEGER NOT NULL DEFAULT 10 CHECK(seats_per_row BETWEEN 1 AND 30), screen_no INTEGER NOT NULL DEFAULT 1 CHECK(screen_no > 0), status TEXT NOT NULL DEFAULT 'SCHEDULED' CHECK(status IN ('SCHEDULED','CANCELLED')), FOREIGN KEY(movie_id) REFERENCES movies(id) ON DELETE RESTRICT, UNIQUE(movie_id, starts_at))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS bookings (id INTEGER PRIMARY KEY AUTOINCREMENT, booking_ref TEXT NOT NULL UNIQUE, customer_id INTEGER NOT NULL, showtime_id INTEGER NOT NULL, status TEXT NOT NULL CHECK(status IN ('PENDING_PAYMENT','PAID','CANCELLED','NO_SHOW','EXPIRED')), total_amount REAL NOT NULL CHECK(total_amount >= 0), created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP, expires_at TEXT NOT NULL, cancelled_at TEXT, refund_status TEXT NOT NULL DEFAULT 'NOT_APPLICABLE' CHECK(refund_status IN ('NOT_APPLICABLE','REVIEW_REQUIRED','REFUNDED','REJECTED')), FOREIGN KEY(customer_id) REFERENCES users(id) ON DELETE RESTRICT, FOREIGN KEY(showtime_id) REFERENCES showtimes(id) ON DELETE RESTRICT)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS booking_seats (id INTEGER PRIMARY KEY AUTOINCREMENT, booking_id INTEGER NOT NULL, seat_number TEXT NOT NULL, FOREIGN KEY(booking_id) REFERENCES bookings(id) ON DELETE CASCADE, UNIQUE(booking_id, seat_number))");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS seat_claims (showtime_id INTEGER NOT NULL, seat_number TEXT NOT NULL, booking_id INTEGER NOT NULL, PRIMARY KEY(showtime_id, seat_number), FOREIGN KEY(showtime_id) REFERENCES showtimes(id) ON DELETE RESTRICT, FOREIGN KEY(booking_id) REFERENCES bookings(id) ON DELETE CASCADE)");
            migrateSeatClaims(c);
            s.executeUpdate("CREATE TABLE IF NOT EXISTS ticket_payments (id INTEGER PRIMARY KEY AUTOINCREMENT, booking_id INTEGER NOT NULL UNIQUE, cashier_id INTEGER NOT NULL, amount REAL NOT NULL CHECK(amount >= 0), payment_method TEXT NOT NULL CHECK(payment_method IN ('CASH','GCASH')), cash_received REAL NOT NULL CHECK(cash_received >= amount), change_amount REAL NOT NULL CHECK(change_amount >= 0), paid_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(booking_id) REFERENCES bookings(id) ON DELETE RESTRICT, FOREIGN KEY(cashier_id) REFERENCES users(id) ON DELETE RESTRICT)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_showtimes_date ON showtimes(starts_at)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_bookings_customer ON bookings(customer_id)");
            s.executeUpdate("CREATE INDEX IF NOT EXISTS idx_bookings_status ON bookings(status)");
            ensureColumn(c,"showtimes","screen_no","INTEGER NOT NULL DEFAULT 1");
            ensureColumn(c,"ticket_payments","discount_type","TEXT NOT NULL DEFAULT 'NONE'");
            ensureColumn(c,"ticket_payments","discount_amount","REAL NOT NULL DEFAULT 0");
            ensureColumn(c,"ticket_payments","reference_no","TEXT");
            ensureColumn(c,"ticket_payments","discount_id_reference","TEXT");
            ensureColumn(c,"bookings","refund_reason","TEXT");
            s.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS idx_ticket_payment_reference ON ticket_payments(reference_no) WHERE reference_no IS NOT NULL AND reference_no <> ''");
        }
    }

    private void migrateSeatClaims(Connection c)throws SQLException{
        boolean uniqueBooking=false;try(Statement st=c.createStatement();ResultSet rs=st.executeQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='seat_claims'")){if(rs.next()){String sql=rs.getString(1).toUpperCase(Locale.ROOT);uniqueBooking=sql.contains("BOOKING_ID INTEGER NOT NULL UNIQUE");}}
        if(!uniqueBooking)return;
        try(Statement st=c.createStatement()){st.execute("CREATE TABLE seat_claims_new(showtime_id INTEGER NOT NULL,seat_number TEXT NOT NULL,booking_id INTEGER NOT NULL,PRIMARY KEY(showtime_id,seat_number),FOREIGN KEY(showtime_id) REFERENCES showtimes(id) ON DELETE RESTRICT,FOREIGN KEY(booking_id) REFERENCES bookings(id) ON DELETE CASCADE)");st.executeUpdate("INSERT INTO seat_claims_new(showtime_id,seat_number,booking_id) SELECT showtime_id,seat_number,booking_id FROM seat_claims");st.execute("DROP TABLE seat_claims");st.execute("ALTER TABLE seat_claims_new RENAME TO seat_claims");}
    }

    private void ensureColumn(Connection c,String table,String column,String definition)throws SQLException {
        try(Statement st=c.createStatement();ResultSet rs=st.executeQuery("PRAGMA table_info("+table+")")){while(rs.next())if(column.equalsIgnoreCase(rs.getString("name")))return;}
        try(Statement st=c.createStatement()){st.execute("ALTER TABLE "+table+" ADD COLUMN "+column+" "+definition);}
    }

    public record Movie(int id, String title, String genre, int duration, String rating, String description) {}
    public record Showtime(int id, String movieTitle, String startsAt, double price, int rows, int seatsPerRow, int screenNo, String status) {}
    public record Booking(int id, String reference, String customer, String movie, String startsAt, String status, double total, String refundStatus, String refundReason, List<String> seats) {}

    public int addMovie(String title, String genre, int duration, String rating, String description) throws SQLException {
        try (Connection c=DatabaseConnection.getConnection(); PreparedStatement p=c.prepareStatement("INSERT INTO movies(title,genre,duration_minutes,rating,description) VALUES(?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            p.setString(1,title.trim()); p.setString(2,genre.trim()); p.setInt(3,duration); p.setString(4,rating.trim()); p.setString(5,description==null?"":description.trim()); p.executeUpdate(); try(ResultSet r=p.getGeneratedKeys()){if(r.next())return r.getInt(1);} }
        throw new SQLException("Movie could not be created.");
    }
    public List<Movie> movies() throws SQLException { List<Movie> out=new ArrayList<>(); try(Connection c=DatabaseConnection.getConnection(); Statement s=c.createStatement(); ResultSet r=s.executeQuery("SELECT * FROM movies ORDER BY title")){while(r.next())out.add(new Movie(r.getInt("id"),r.getString("title"),r.getString("genre"),r.getInt("duration_minutes"),r.getString("rating"),r.getString("description")));} return out; }
    public boolean updateMovie(int id,String title,String genre,int duration,String rating,String description)throws SQLException {try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("UPDATE movies SET title=?,genre=?,duration_minutes=?,rating=?,description=? WHERE id=?")){p.setString(1,title.trim());p.setString(2,genre.trim());p.setInt(3,duration);p.setString(4,rating.trim());p.setString(5,description==null?"":description.trim());p.setInt(6,id);return p.executeUpdate()==1;}}
    public boolean deleteMovie(int id)throws SQLException {try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("DELETE FROM movies WHERE id=? AND NOT EXISTS(SELECT 1 FROM showtimes WHERE movie_id=?)")){p.setInt(1,id);p.setInt(2,id);return p.executeUpdate()==1;}}

    public int addShowtime(int movieId, LocalDateTime starts, double price, int rows, int seats)throws SQLException {
        return addShowtime(movieId, starts, price, rows, seats, 1);
    }
    public int addShowtime(int movieId, LocalDateTime starts, double price, int rows, int seats, int screenNo)throws SQLException {
        if(!starts.isAfter(LocalDateTime.now())) throw new IllegalArgumentException("Showtime must be in the future.");
        if(screenNo<=0)throw new IllegalArgumentException("Screen number must be greater than zero.");
        try(Connection c=DatabaseConnection.getConnection()) {
            assertNoScreenOverlap(c,movieId,starts,screenNo,0);
            try(PreparedStatement p=c.prepareStatement("INSERT INTO showtimes(movie_id,starts_at,ticket_price,rows_count,seats_per_row,screen_no) VALUES(?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){
                p.setInt(1,movieId);p.setString(2,starts.format(FMT));p.setDouble(3,price);p.setInt(4,rows);p.setInt(5,seats);p.setInt(6,screenNo);p.executeUpdate();
                try(ResultSet r=p.getGeneratedKeys()){if(r.next())return r.getInt(1);}
            }
        }
        throw new SQLException("Showtime could not be created.");
    }
    private void assertNoScreenOverlap(Connection c,int movieId,LocalDateTime starts,int screenNo,int excludeId)throws SQLException {
        int duration;
        try(PreparedStatement p=c.prepareStatement("SELECT duration_minutes FROM movies WHERE id=?")){p.setInt(1,movieId);try(ResultSet r=p.executeQuery()){if(!r.next())throw new IllegalArgumentException("Movie not found.");duration=r.getInt(1);}}
        String sql="SELECT s.id FROM showtimes s JOIN movies m ON m.id=s.movie_id WHERE s.status='SCHEDULED' AND s.screen_no=? AND s.id<>? AND datetime(s.starts_at) < datetime(?, '+' || ? || ' minutes', '+15 minutes') AND datetime(s.starts_at, '+' || m.duration_minutes || ' minutes', '+15 minutes') > datetime(?) LIMIT 1";
        try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,screenNo);p.setInt(2,excludeId);p.setString(3,starts.format(FMT));p.setInt(4,duration);p.setString(5,starts.format(FMT));try(ResultSet r=p.executeQuery()){if(r.next())throw new IllegalArgumentException("Showtime overlaps another movie on Screen "+screenNo+". Allow at least movie duration plus 15-minute turnover.");}}
    }
    public List<Showtime> showtimes(boolean futureOnly)throws SQLException {List<Showtime> out=new ArrayList<>();String sql="SELECT s.*,m.title FROM showtimes s JOIN movies m ON m.id=s.movie_id WHERE s.status='SCHEDULED' "+(futureOnly?"AND s.starts_at>? ":"")+"ORDER BY s.starts_at";try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){if(futureOnly)p.setString(1,LocalDateTime.now().format(FMT));try(ResultSet r=p.executeQuery()){while(r.next())out.add(new Showtime(r.getInt("id"),r.getString("title"),r.getString("starts_at"),r.getDouble("ticket_price"),r.getInt("rows_count"),r.getInt("seats_per_row"),r.getInt("screen_no"),r.getString("status")));}}return out;}
    public boolean updateShowtime(int id,LocalDateTime starts,double price,int rows,int seats)throws SQLException {
        Showtime existing=showtimes(false).stream().filter(st->st.id()==id).findFirst().orElse(null);
        if(existing==null)return false;
        return updateShowtime(id,starts,price,rows,seats,existing.screenNo());
    }
    public boolean updateShowtime(int id,LocalDateTime starts,double price,int rows,int seats,int screenNo)throws SQLException {
        if(!starts.isAfter(LocalDateTime.now()))throw new IllegalArgumentException("Showtime must be in the future.");
        if(screenNo<=0)throw new IllegalArgumentException("Screen number must be greater than zero.");
        try(Connection c=DatabaseConnection.getConnection()) {
            int movieId;try(PreparedStatement q=c.prepareStatement("SELECT movie_id FROM showtimes WHERE id=?")){q.setInt(1,id);try(ResultSet r=q.executeQuery()){if(!r.next())return false;movieId=r.getInt(1);}}
            assertNoScreenOverlap(c,movieId,starts,screenNo,id);
            try(PreparedStatement p=c.prepareStatement("UPDATE showtimes SET starts_at=?,ticket_price=?,rows_count=?,seats_per_row=?,screen_no=? WHERE id=? AND NOT EXISTS(SELECT 1 FROM bookings WHERE showtime_id=? AND status IN ('PENDING_PAYMENT','PAID'))")){
                p.setString(1,starts.format(FMT));p.setDouble(2,price);p.setInt(3,rows);p.setInt(4,seats);p.setInt(5,screenNo);p.setInt(6,id);p.setInt(7,id);return p.executeUpdate()==1;
            }
        }
    }
    public boolean cancelShowtime(int id)throws SQLException {try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("UPDATE showtimes SET status='CANCELLED' WHERE id=? AND NOT EXISTS(SELECT 1 FROM bookings WHERE showtime_id=? AND status IN ('PENDING_PAYMENT','PAID'))")){p.setInt(1,id);p.setInt(2,id);return p.executeUpdate()==1;}}

    public List<String> availableSeats(int showtimeId)throws SQLException {expireUnpaid();Showtime st=findShowtime(showtimeId);if(st==null)throw new IllegalArgumentException("Showtime not found.");Set<String> taken=new HashSet<>();try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT seat_number FROM seat_claims WHERE showtime_id=?")){p.setInt(1,showtimeId);try(ResultSet r=p.executeQuery()){while(r.next())taken.add(r.getString(1));}}List<String> out=new ArrayList<>();for(int row=0;row<st.rows();row++)for(int n=1;n<=st.seatsPerRow();n++){String seat=""+SEATS.charAt(row)+(n);if(!taken.contains(seat))out.add(seat);}return out;}
    private Showtime findShowtime(int id)throws SQLException {try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT s.*,m.title FROM showtimes s JOIN movies m ON m.id=s.movie_id WHERE s.id=? AND s.status='SCHEDULED'")){p.setInt(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())return null;return new Showtime(r.getInt("id"),r.getString("title"),r.getString("starts_at"),r.getDouble("ticket_price"),r.getInt("rows_count"),r.getInt("seats_per_row"),r.getInt("screen_no"),r.getString("status"));}}}

    public Booking createBooking(int customerId,int showtimeId,List<String> requested)throws SQLException {
        List<String> seats=SeatValidator.normalizeAndValidate(requested,26,30);
        try(Connection c=DatabaseConnection.getConnection()) {c.setAutoCommit(false);try {
            Showtime st=findShowtimeOn(c,showtimeId);if(st==null||!LocalDateTime.parse(st.startsAt(),FMT).isAfter(LocalDateTime.now()))throw new IllegalArgumentException("This showtime is no longer available.");
            SeatValidator.normalizeAndValidate(seats,st.rows(),st.seatsPerRow());
            double total=Math.round(st.price()*seats.size()*100.0)/100.0;String ref="CRS-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(Locale.ROOT);
            int bookingId;try(PreparedStatement p=c.prepareStatement("INSERT INTO bookings(booking_ref,customer_id,showtime_id,status,total_amount,expires_at) VALUES(?,?,?,'PENDING_PAYMENT',?,?)",Statement.RETURN_GENERATED_KEYS)){p.setString(1,ref);p.setInt(2,customerId);p.setInt(3,showtimeId);p.setDouble(4,total);p.setString(5,LocalDateTime.now().plusMinutes(15).format(FMT));p.executeUpdate();try(ResultSet r=p.getGeneratedKeys()){r.next();bookingId=r.getInt(1);}}
            for(String seat:seats){try(PreparedStatement p=c.prepareStatement("INSERT INTO booking_seats(booking_id,seat_number) VALUES(?,?)")){p.setInt(1,bookingId);p.setString(2,seat);p.executeUpdate();}try(PreparedStatement p=c.prepareStatement("INSERT INTO seat_claims(showtime_id,seat_number,booking_id) VALUES(?,?,?)")){p.setInt(1,showtimeId);p.setString(2,seat);p.setInt(3,bookingId);p.executeUpdate();}}
            c.commit();return getBooking(c,bookingId);
        }catch(Exception e){c.rollback();if(e instanceof SQLException se && se.getMessage()!=null && se.getMessage().contains("seat_claims"))throw new IllegalArgumentException("A selected seat was just booked by another customer. Please choose again.");if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}finally{c.setAutoCommit(true);}}
    }
    private Showtime findShowtimeOn(Connection c,int id)throws SQLException {try(PreparedStatement p=c.prepareStatement("SELECT s.*,m.title FROM showtimes s JOIN movies m ON m.id=s.movie_id WHERE s.id=? AND s.status='SCHEDULED'")){p.setInt(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())return null;return new Showtime(r.getInt("id"),r.getString("title"),r.getString("starts_at"),r.getDouble("ticket_price"),r.getInt("rows_count"),r.getInt("seats_per_row"),r.getInt("screen_no"),r.getString("status"));}}}
    public List<Booking> customerBookings(int customerId)throws SQLException {expireUnpaid();markNoShows();List<Booking> out=new ArrayList<>();try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT b.id FROM bookings b WHERE b.customer_id=? ORDER BY b.created_at DESC")){p.setInt(1,customerId);try(ResultSet r=p.executeQuery()){while(r.next())out.add(getBooking(c,r.getInt(1)));}}return out;}
    public List<Booking> pendingBookings()throws SQLException {expireUnpaid();markNoShows();List<Booking> out=new ArrayList<>();try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT id FROM bookings WHERE status='PENDING_PAYMENT' ORDER BY created_at" );ResultSet r=p.executeQuery()){while(r.next())out.add(getBooking(c,r.getInt(1)));}return out;}
    public void payBooking(int bookingId,int cashierId,String method,double received)throws SQLException { payBooking(bookingId,cashierId,method,received,"NONE",0,null,null); }
    public void payBooking(int bookingId,int cashierId,String method,double received,String discountType,double discountAmount,String referenceNo)throws SQLException { payBooking(bookingId,cashierId,method,received,discountType,discountAmount,referenceNo,null); }
    public void payBooking(int bookingId,int cashierId,String method,double received,String discountType,double discountAmount,String referenceNo,String discountIdReference)throws SQLException {
        expireUnpaid();
        if(!Set.of("CASH","GCASH").contains(method))throw new IllegalArgumentException("Payment method must be CASH or GCASH.");
        if(!Double.isFinite(received)||received<0)throw new IllegalArgumentException("Invalid payment amount.");
        try(Connection c=DatabaseConnection.getConnection()){c.setAutoCommit(false);try{
            Booking b=getBooking(c,bookingId);if(b==null||!"PENDING_PAYMENT".equals(b.status()))throw new IllegalArgumentException("Booking is not awaiting payment.");
            if(!LocalDateTime.parse(b.startsAt(),FMT).isAfter(LocalDateTime.now()))throw new IllegalArgumentException("Showtime has started or passed. Payment is not allowed.");
            if(discountType==null)discountType="NONE";
            if("NONE".equals(discountType)){if(discountAmount>0||discountIdReference!=null&&!discountIdReference.isBlank())throw new IllegalArgumentException("No discount should not include a discount amount or ID.");}
            else if("SENIOR_PWD_20".equals(discountType)){double expected=Math.round(b.total()*0.20*100.0)/100.0;if(Math.abs(discountAmount-expected)>0.01||discountIdReference==null||discountIdReference.isBlank())throw new IllegalArgumentException("Senior/PWD discount requires a verified ID and exactly 20% of the eligible ticket subtotal.");}
            else throw new IllegalArgumentException("Unsupported discount type.");
            double discount=Math.max(0,Math.min(b.total(),discountAmount));double due=Math.round((b.total()-discount)*100.0)/100.0;
            if(received+0.00001<due)throw new IllegalArgumentException("Insufficient payment. Amount due: "+due);
            if("GCASH".equals(method)&&(Math.abs(received-due)>0.00001||referenceNo==null||referenceNo.isBlank()))throw new IllegalArgumentException("GCASH requires exact payment and a reference number.");
            try(PreparedStatement p=c.prepareStatement("INSERT INTO ticket_payments(booking_id,cashier_id,amount,payment_method,cash_received,change_amount,discount_type,discount_amount,reference_no,discount_id_reference) VALUES(?,?,?,?,?,?,?,?,?,?)")){
                p.setInt(1,bookingId);p.setInt(2,cashierId);p.setDouble(3,due);p.setString(4,method);p.setDouble(5,received);p.setDouble(6,Math.round((received-due)*100.0)/100.0);p.setString(7,discountType);p.setDouble(8,discount);p.setString(9,referenceNo);p.setString(10,discountIdReference);p.executeUpdate();}
            try(PreparedStatement p=c.prepareStatement("UPDATE bookings SET status='PAID' WHERE id=? AND status='PENDING_PAYMENT'")){p.setInt(1,bookingId);if(p.executeUpdate()!=1)throw new SQLException("Booking status changed; retry.");}
            c.commit();
        }catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}finally{c.setAutoCommit(true);}}
    }
    public boolean isTicketReferenceUsed(String referenceNo) throws SQLException {
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT 1 FROM ticket_payments WHERE reference_no=? LIMIT 1")){
            p.setString(1,referenceNo);try(ResultSet r=p.executeQuery()){return r.next();}
        }
    }
    public boolean requestRefund(int bookingId)throws SQLException{return requestRefund(bookingId, "Customer requested cancellation at counter.");}
    public boolean requestRefund(int bookingId,String reason)throws SQLException{
        if(reason==null||reason.isBlank())throw new IllegalArgumentException("Refund reason is required.");
        try(Connection c=DatabaseConnection.getConnection()){
            c.setAutoCommit(false);
            try{
                Booking b=getBooking(c,bookingId);
                if(b==null||!"PAID".equals(b.status()))throw new IllegalArgumentException("Only paid tickets can be submitted for refund review.");
                if(!"NOT_APPLICABLE".equals(b.refundStatus()))throw new IllegalArgumentException("A refund request already exists or has been resolved.");
                if(!LocalDateTime.parse(b.startsAt(),FMT).isAfter(LocalDateTime.now()))throw new IllegalArgumentException("Refund request is closed because the showtime has started or passed.");
                try(PreparedStatement p=c.prepareStatement("UPDATE bookings SET refund_status='REVIEW_REQUIRED',refund_reason=? WHERE id=? AND status='PAID' AND refund_status='NOT_APPLICABLE'")){
                    p.setString(1,reason.trim());p.setInt(2,bookingId);
                    if(p.executeUpdate()!=1)throw new SQLException("Booking status changed; retry.");
                }
                c.commit();return true;
            }catch(Exception e){try{c.rollback();}catch(SQLException rollback){e.addSuppressed(rollback);}if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}
            finally{c.setAutoCommit(true);}
        }
    }
    public void cancelWalkInPendingBooking(int bookingId)throws SQLException{
        try(Connection c=DatabaseConnection.getConnection()){
            c.setAutoCommit(false);
            try{
                try(PreparedStatement p=c.prepareStatement("UPDATE bookings SET status='CANCELLED',refund_status='NOT_APPLICABLE',cancelled_at=datetime('now','localtime') WHERE id=? AND status='PENDING_PAYMENT'")){
                    p.setInt(1,bookingId);if(p.executeUpdate()!=1)throw new SQLException("Pending booking could not be cancelled.");
                }
                try(PreparedStatement p=c.prepareStatement("DELETE FROM seat_claims WHERE booking_id=?")){p.setInt(1,bookingId);p.executeUpdate();}
                c.commit();
            }catch(Exception e){try{c.rollback();}catch(SQLException rollback){e.addSuppressed(rollback);}if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException("Could not cancel pending walk-in booking.",e);}
            finally{c.setAutoCommit(true);}
        }
    }
    public List<Booking> refundRequests()throws SQLException{List<Booking> out=new ArrayList<>();try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT id FROM bookings WHERE refund_status='REVIEW_REQUIRED' ORDER BY created_at" );ResultSet r=p.executeQuery()){while(r.next())out.add(getBooking(c,r.getInt(1)));}return out;}
    public boolean resolveRefund(int bookingId,boolean approve)throws SQLException{
        try(Connection c=DatabaseConnection.getConnection()){
            c.setAutoCommit(false);
            try{
                String sql=approve?"UPDATE bookings SET status='CANCELLED',cancelled_at=datetime('now','localtime'),refund_status='REFUNDED' WHERE id=? AND refund_status='REVIEW_REQUIRED' AND status='PAID'":"UPDATE bookings SET refund_status='REJECTED' WHERE id=? AND refund_status='REVIEW_REQUIRED' AND status='PAID'";
                try(PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,bookingId);if(p.executeUpdate()!=1){c.rollback();return false;}}
                if(approve){try(PreparedStatement p=c.prepareStatement("DELETE FROM seat_claims WHERE booking_id=?")){p.setInt(1,bookingId);p.executeUpdate();}}
                c.commit();return true;
            }catch(Exception e){try{c.rollback();}catch(SQLException rollback){e.addSuppressed(rollback);}if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}
            finally{c.setAutoCommit(true);}
        }
    }
    public Map<String,String> seatStatuses(int showtimeId)throws SQLException {
        Map<String,String> statuses=new HashMap<>();
        String sql="SELECT sc.seat_number,b.status FROM seat_claims sc JOIN bookings b ON b.id=sc.booking_id WHERE sc.showtime_id=?";
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,showtimeId);try(ResultSet r=p.executeQuery()){while(r.next()){String status=r.getString("status");statuses.put(r.getString("seat_number"),"PAID".equals(status)?"PD":"HD");}}}
        return statuses;
    }
    public String seatOccupancySummary(int showtimeId)throws SQLException {
        String sql="SELECT SUM(CASE WHEN b.status='PAID' THEN 1 ELSE 0 END) paid,SUM(CASE WHEN b.status='PENDING_PAYMENT' THEN 1 ELSE 0 END) held FROM seat_claims sc JOIN bookings b ON b.id=sc.booking_id WHERE sc.showtime_id=?";
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,showtimeId);try(ResultSet r=p.executeQuery()){r.next();return "Paid seats: "+r.getInt("paid")+" | Held seats: "+r.getInt("held");}}
    }
    public List<String> occupiedSeats(int showtimeId)throws SQLException{Set<String> taken=new HashSet<>();try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT seat_number FROM seat_claims WHERE showtime_id=?")){p.setInt(1,showtimeId);try(ResultSet r=p.executeQuery()){while(r.next())taken.add(r.getString(1));}}return new ArrayList<>(taken);}

    public void cancelBooking(int bookingId,int customerId)throws SQLException {try(Connection c=DatabaseConnection.getConnection()){c.setAutoCommit(false);try{Booking b=getBooking(c,bookingId);int owner=-1;try(PreparedStatement ownerQuery=c.prepareStatement("SELECT customer_id FROM bookings WHERE id=?")){ownerQuery.setInt(1,bookingId);try(ResultSet ownerRs=ownerQuery.executeQuery()){if(ownerRs.next())owner=ownerRs.getInt(1);}}if(b==null||owner!=customerId)throw new IllegalArgumentException("Booking not found for this customer.");if(!b.status().equals("PENDING_PAYMENT")&&!b.status().equals("PAID"))throw new IllegalArgumentException("This booking can no longer be cancelled.");if(!LocalDateTime.parse(b.startsAt(),FMT).isAfter(LocalDateTime.now()))throw new IllegalArgumentException("Cancellation is closed because the showtime has started or passed. No refund is available.");String refund=b.status().equals("PAID")?"REVIEW_REQUIRED":"NOT_APPLICABLE";try(PreparedStatement p=c.prepareStatement("UPDATE bookings SET status='CANCELLED',cancelled_at=CURRENT_TIMESTAMP,refund_status=? WHERE id=?")){p.setString(1,refund);p.setInt(2,bookingId);p.executeUpdate();}try(PreparedStatement p=c.prepareStatement("DELETE FROM seat_claims WHERE booking_id=?")){p.setInt(1,bookingId);p.executeUpdate();}c.commit();}catch(Exception e){c.rollback();if(e instanceof SQLException se)throw se;if(e instanceof RuntimeException re)throw re;throw new SQLException(e);}finally{c.setAutoCommit(true);}}}
    private void expireUnpaid()throws SQLException {try(Connection c=DatabaseConnection.getConnection()){c.setAutoCommit(false);try(Statement s=c.createStatement()){s.executeUpdate("UPDATE bookings SET status='EXPIRED' WHERE status='PENDING_PAYMENT' AND (expires_at<=strftime('%Y-%m-%d %H:%M','now','localtime') OR showtime_id IN (SELECT id FROM showtimes WHERE starts_at<=strftime('%Y-%m-%d %H:%M','now','localtime')))");s.executeUpdate("DELETE FROM seat_claims WHERE booking_id IN (SELECT id FROM bookings WHERE status='EXPIRED')");c.commit();}catch(SQLException e){c.rollback();throw e;}finally{c.setAutoCommit(true);}}}
    private void markNoShows()throws SQLException {try(Connection c=DatabaseConnection.getConnection()){c.setAutoCommit(false);try(Statement s=c.createStatement()){s.executeUpdate("UPDATE bookings SET status='NO_SHOW' WHERE status='PAID' AND refund_status<>'REVIEW_REQUIRED' AND showtime_id IN (SELECT id FROM showtimes WHERE starts_at<=strftime('%Y-%m-%d %H:%M','now','localtime'))");s.executeUpdate("DELETE FROM seat_claims WHERE booking_id IN (SELECT id FROM bookings WHERE status IN ('NO_SHOW','EXPIRED'))");c.commit();}catch(SQLException e){c.rollback();throw e;}finally{c.setAutoCommit(true);}}}
    private Booking getBooking(Connection c,int id)throws SQLException {try(PreparedStatement p=c.prepareStatement("SELECT b.*,u.username,m.title,s.starts_at FROM bookings b JOIN users u ON u.id=b.customer_id JOIN showtimes s ON s.id=b.showtime_id JOIN movies m ON m.id=s.movie_id WHERE b.id=?")){p.setInt(1,id);try(ResultSet r=p.executeQuery()){if(!r.next())return null;List<String> seats=new ArrayList<>();try(PreparedStatement q=c.prepareStatement("SELECT seat_number FROM booking_seats WHERE booking_id=? ORDER BY seat_number")){q.setInt(1,id);try(ResultSet z=q.executeQuery()){while(z.next())seats.add(z.getString(1));}}return new Booking(id,r.getString("booking_ref"),r.getString("username"),r.getString("title"),r.getString("starts_at"),r.getString("status"),r.getDouble("total_amount"),r.getString("refund_status"),r.getString("refund_reason"),seats);}}}
    public Booking getBookingById(int id)throws SQLException {try(Connection c=DatabaseConnection.getConnection()){return getBooking(c,id);}}
    public List<String> salesByMovie(String from,String to)throws SQLException{List<String> out=new ArrayList<>();String sql="SELECT m.title,COUNT(tp.id) tickets,COALESCE(SUM(tp.amount),0) revenue FROM ticket_payments tp JOIN bookings b ON b.id=tp.booking_id JOIN showtimes s ON s.id=b.showtime_id JOIN movies m ON m.id=s.movie_id WHERE date(tp.paid_at,'localtime') BETWEEN date(?) AND date(?) GROUP BY m.id,m.title ORDER BY revenue DESC";try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,from);p.setString(2,to);try(ResultSet r=p.executeQuery()){while(r.next())out.add(r.getString("title")+" | Tickets: "+r.getInt("tickets")+" | Revenue: "+String.format(Locale.US,"%.2f",r.getDouble("revenue")));}}return out;}
    public String salesSummary(String from,String to)throws SQLException{try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement("SELECT COUNT(*) tickets,COALESCE(SUM(amount),0) sales FROM ticket_payments WHERE date(paid_at,'localtime') BETWEEN date(?) AND date(?)")){p.setString(1,from);p.setString(2,to);try(ResultSet r=p.executeQuery()){r.next();return "Ticket transactions: "+r.getInt("tickets")+" | Ticket revenue: "+String.format(Locale.US,"%.2f",r.getDouble("sales"));}}}
    public String salesByCashier(String from,String to)throws SQLException {
        List<String> rows=new ArrayList<>();
        String sql="SELECT u.username,COUNT(tp.id) transactions,COALESCE(SUM(tp.amount),0) revenue FROM ticket_payments tp JOIN users u ON u.id=tp.cashier_id WHERE date(tp.paid_at,'localtime') BETWEEN date(?) AND date(?) GROUP BY u.id,u.username ORDER BY revenue DESC";
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setString(1,from);p.setString(2,to);try(ResultSet r=p.executeQuery()){while(r.next())rows.add(r.getString("username")+" | Transactions: "+r.getInt("transactions")+" | Revenue: "+String.format(Locale.US,"%.2f",r.getDouble("revenue")));}}
        return rows.isEmpty()?"No ticket sales by cashier for this period.":String.join(System.lineSeparator(),rows);
    }
    public String salesSummary()throws SQLException {try(Connection c=DatabaseConnection.getConnection();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) tickets, COALESCE(SUM(amount),0) sales FROM ticket_payments")){r.next();return "Paid ticket bookings: "+r.getInt("tickets")+" | Ticket revenue: "+String.format(Locale.US,"%.2f",r.getDouble("sales"));}}
    public String cashierSalesToday(int cashierId)throws SQLException {
        String sql="SELECT COUNT(*) transactions,COALESCE(SUM(CASE WHEN payment_method='CASH' THEN amount ELSE 0 END),0) cash_total,COALESCE(SUM(CASE WHEN payment_method='GCASH' THEN amount ELSE 0 END),0) gcash_total,COALESCE(SUM(amount),0) total FROM ticket_payments WHERE cashier_id=? AND date(paid_at,'localtime')=date('now','localtime')";
        try(Connection c=DatabaseConnection.getConnection();PreparedStatement p=c.prepareStatement(sql)){p.setInt(1,cashierId);try(ResultSet r=p.executeQuery()){r.next();return "Ticket transactions: "+r.getInt("transactions")+" | Cash: "+String.format(Locale.US,"%.2f",r.getDouble("cash_total"))+" | GCash: "+String.format(Locale.US,"%.2f",r.getDouble("gcash_total"))+" | Total: "+String.format(Locale.US,"%.2f",r.getDouble("total"));}}
    }
}
