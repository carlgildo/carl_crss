package com.cinema.ui;

import com.cinema.dao.ActivityLogDao;
import com.cinema.dao.ProductDao;
import com.cinema.dao.SnackOrderDao;
import com.cinema.model.Product;
import com.cinema.model.SnackOrder;
import com.cinema.model.SnackOrderItem;
import com.cinema.model.User;

import java.sql.SQLException;
import java.util.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Staff dashboards for Manager operations and physical walk-in Cashier transactions. */
public class RoleDashboard {
    private final Scanner scanner;
    private final ProductDao productDao;
    private final SnackOrderDao snackOrderDao;
    private final ActivityLogDao logDao;
    private final com.cinema.dao.BookingDao bookingDao = new com.cinema.dao.BookingDao();
    private final SnackOrderDao snackReportDao = new SnackOrderDao();
    private static final DateTimeFormatter SHOWTIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public RoleDashboard(Scanner scanner, ProductDao productDao, ActivityLogDao logDao) {
        this.scanner = scanner;
        this.productDao = productDao;
        this.snackOrderDao = new SnackOrderDao();
        this.logDao = logDao;
    }

    /** Full CRUD dashboard exposed to ADMIN; MANAGER keeps the same operational tools. */
    public void runAdminFullManagement(User admin) throws SQLException {
        boolean open = true;
        while (open) {
            System.out.println("\n========== ADMIN: FULL SYSTEM MANAGEMENT ==========");
            System.out.println("1. Product / Snack CRUD");
            System.out.println("2. Movie and Showtime CRUD");
            System.out.println("3. View Sales / Operations Reports");
            System.out.println("0. Return to Admin Menu");
            System.out.print("Enter your choice: ");
            switch (scanner.nextLine().trim()) {
                case "1" -> {
                    boolean productsOpen = true;
                    while (productsOpen) {
                        System.out.println("\n--- ADMIN PRODUCT / SNACK CRUD ---");
                        System.out.println("1. Add Product  2. View Products  3. Update Product  4. Delete Product  0. Back");
                        System.out.print("Choice: ");
                        switch (scanner.nextLine().trim()) {
                            case "1" -> addProduct(admin);
                            case "2" -> viewProducts();
                            case "3" -> updateProduct(admin);
                            case "4" -> deleteProduct(admin);
                            case "0" -> productsOpen = false;
                            default -> System.out.println("Invalid choice.");
                        }
                    }
                }
                case "2" -> manageMoviesAndShowtimes(admin);
                case "3" -> viewReports();
                case "0" -> open = false;
                default -> System.out.println("Invalid choice.");
            }
        }
    }

    public void run(User user) {
        boolean active = true;
        if ("MANAGER".equals(user.role())) showLowStockOnManagerLogin();
        while (active) {
            System.out.println("\n========== " + user.role() + " DASHBOARD ==========");
            System.out.println("Logged in as: " + user.username());
            switch (user.role()) {
                case "MANAGER" -> {
                    System.out.println("1. Add Product / Snack");
                    System.out.println("2. View Products");
                    System.out.println("3. Update Product");
                    System.out.println("4. Delete Product");
                    System.out.println("5. Restock Product");
                    System.out.println("6. Movie and Showtime Management");
                    System.out.println("7. View Sales/Operations Reports");
                    System.out.println("8. Review Refund Requests");
                }
                case "CASHIER" -> {
                    System.out.println("1. Walk-in Ticket Sales (Movie / Showtime / Seats)");
                    System.out.println("2. Walk-in Snack Sales");
                    System.out.println("3. Request Ticket Cancellation / Refund Review");
                    System.out.println("4. My Sales Today");
                    System.out.println("5. Reprint Receipt");
                    System.out.println("6. Cancel / Void Snack Order");
                }
                default -> { System.out.println("Unsupported role."); return; }
            }
            System.out.println("9. Change Password");
            System.out.println("0. Logout");
            System.out.print("Enter your choice: ");
            String choice = scanner.nextLine().trim();
            if ("9".equals(choice)) { changePassword(user); continue; }
            if ("0".equals(choice)) {
                active = false;
                System.out.println("Logout successful. Returning to the main menu...");
                continue;
            }
            try {
                switch (user.role()) {
                    case "MANAGER" -> handleManagerChoice(choice, user);
                    case "CASHIER" -> handleCashierChoice(choice, user);
                    default -> System.out.println("Unsupported role.");
                }
            } catch (SQLException e) {
                System.out.println("Database operation failed: " + e.getMessage());
            } catch (IllegalArgumentException e) {
                System.out.println("Invalid input: " + e.getMessage());
            } catch (RuntimeException e) {
                System.out.println("This action could not be completed: " + e.getMessage());
                System.out.println("Your session is still active. Please check the input and try again.");
            }
        }
    }

    private void showLowStockOnManagerLogin() {
        try {
            var low=productDao.getAllProducts().stream().filter(p->p.stock()<=5).toList();
            if(!low.isEmpty()) {
                System.out.println("\n--- LOW STOCK ALERT (5 OR BELOW) ---");
                for(Product p:low)System.out.println(p.name()+" | Stock: "+p.stock());
                System.out.println("Use Restock Product to add inventory.");
            }
        } catch(SQLException e) { System.out.println("Low-stock alert unavailable: "+e.getMessage()); }
    }

    private void handleManagerChoice(String choice, User user) throws SQLException {
        switch (choice) {
            case "1" -> addProduct(user);
            case "2" -> viewProducts();
            case "3" -> updateProduct(user);
            case "4" -> deleteProduct(user);
            case "5" -> restockProduct(user);
            case "6" -> manageMoviesAndShowtimes(user);
            case "7" -> viewReports();
            case "8" -> resolveRefunds(user);
            default -> System.out.println("Invalid menu choice.");
        }
    }

    private void handleCashierChoice(String choice, User cashier) throws SQLException {
        switch (choice) {
            case "1" -> sellWalkInTickets(cashier);
            case "2" -> sellWalkInSnacks(cashier);
            case "3" -> requestTicketRefund(cashier);
            case "4" -> showCashierSalesToday(cashier);
            case "5" -> reprintReceipt(cashier);
            case "6" -> cancelSnackOrder(cashier);
            default -> System.out.println("Invalid menu choice.");
        }
    }

    // ---------------- MANAGER: PRODUCT CRUD ----------------
    private void addProduct(User user) throws SQLException {
        System.out.println("\n--- ADD PRODUCT / SNACK ---");
        String name = readRequired("Product name: ");
        String category = readRequired("Category (use Snack or Drink for customer snack menu): ");
        double price = readNonNegativeDouble("Price: ");
        int stock = readNonNegativeInt("Stock quantity: ");
        System.out.print("Description (optional): ");
        String description = scanner.nextLine().trim();
        int id = productDao.addProduct(name, category, price, stock, description);
        System.out.println("Product added successfully. Product ID: " + id);
        log(user, "PRODUCT_ADDED", "Added product: " + name + " (ID " + id + ")");
    }

    private void viewProducts() throws SQLException {
        List<Product> products = productDao.getAllProducts();
        System.out.println("\n--- PRODUCT LIST ---");
        if (products.isEmpty()) { System.out.println("No products found."); return; }
        printProductHeader();
        for (Product p : products) printProduct(p);
    }

    private void updateProduct(User user) throws SQLException {
        System.out.println("\n--- UPDATE PRODUCT ---");
        int id = readPositiveInt("Product ID to update: ");
        Optional<Product> existing = productDao.findById(id);
        if (existing.isEmpty()) { System.out.println("Product not found."); return; }
        Product old = existing.get();
        System.out.println("Press ENTER to keep the current value.");
        String name = readOptional("Name [" + old.name() + "]: ", old.name());
        String category = readOptional("Category [" + old.category() + "]: ", old.category());
        double price = readOptionalDouble("Price [" + old.price() + "]: ", old.price());
        int stock = readOptionalInt("Stock [" + old.stock() + "]: ", old.stock());
        String description = readOptional("Description [" + old.description() + "]: ", old.description());
        if (productDao.updateProduct(id, name, category, price, stock, description)) {
            System.out.println("Product updated successfully.");
            log(user, "PRODUCT_UPDATED", "Updated product ID " + id + ": " + name);
        } else System.out.println("Product was not updated.");
    }

    private void restockProduct(User user) throws SQLException {
        System.out.println("\n--- RESTOCK PRODUCT ---");
        viewProducts();
        int id = readPositiveInt("Product ID to restock (0 to back): ");
        if (id == 0) return;
        Optional<Product> product = productDao.findById(id);
        if (product.isEmpty()) { System.out.println("Product not found."); return; }
        int quantity = readPositiveInt("Additional quantity: ");
        if (quantity <= 0) { System.out.println("Quantity must be greater than zero."); return; }
        if (productDao.restockProduct(id, quantity)) {
            log(user, "PRODUCT_RESTOCKED", "Restocked " + product.get().name() + " by " + quantity);
            System.out.println("Restock completed. New stock: " + (product.get().stock() + quantity));
        } else System.out.println("Restock failed.");
    }

    private void deleteProduct(User user) throws SQLException {
        System.out.println("\n--- DELETE PRODUCT ---");
        int id = readPositiveInt("Product ID to delete: ");
        Optional<Product> found = productDao.findById(id);
        if (found.isEmpty()) { System.out.println("Product not found."); return; }
        System.out.print("Delete '" + found.get().name() + "'? Type YES to confirm: ");
        if ("YES".equalsIgnoreCase(scanner.nextLine().trim()) && productDao.deleteProduct(id)) {
            System.out.println("Product deleted successfully.");
            log(user, "PRODUCT_DELETED", "Deleted product ID " + id + ": " + found.get().name());
        } else System.out.println("Delete cancelled or product not found.");
    }

    // ---------------- MOVIES, SHOWTIMES AND TICKETS ----------------
    private void manageMoviesAndShowtimes(User manager) throws SQLException {
        while (true) {
            System.out.println("\n--- MOVIE & SHOWTIME MANAGEMENT ---");
            System.out.println("1. Add Movie  2. View Movies  3. Update Movie  4. Delete Movie");
            System.out.println("5. Add Showtime  6. View Showtimes  7. Update Showtime  8. Cancel Showtime  0. Back");
            System.out.print("Choice: "); String choice=scanner.nextLine().trim();
            switch(choice) {
                case "0" -> { return; }
                case "1" -> { String title=readRequired("Movie title: "); String genre=readRequired("Genre: "); int duration=readPositiveInt("Duration (minutes): "); String rating=readRequired("Rating (e.g. PG, PG-13, R-13): "); System.out.print("Description (optional): "); String desc=scanner.nextLine(); int id=bookingDao.addMovie(title,genre,duration,rating,desc); log(manager,"MOVIE_ADDED","Added movie ID "+id+": "+title); System.out.println("Movie added. ID: "+id); }
                case "2" -> printMovies();
                case "3" -> { printMovies(); int id=readPositiveInt("Movie ID: "); var old=bookingDao.movies().stream().filter(m->m.id()==id).findFirst().orElse(null); if(old==null){System.out.println("Movie not found.");break;} String title=readOptional("Title ["+old.title()+"]: ",old.title()); String genre=readOptional("Genre ["+old.genre()+"]: ",old.genre()); int dur=readOptionalInt("Duration ["+old.duration()+"]: ",old.duration()); String rating=readOptional("Rating ["+old.rating()+"]: ",old.rating()); String desc=readOptional("Description ["+old.description()+"]: ",old.description()); if(bookingDao.updateMovie(id,title,genre,dur,rating,desc)){log(manager,"MOVIE_UPDATED","Updated movie ID "+id);System.out.println("Movie updated.");}else System.out.println("Movie was not updated."); }
                case "4" -> { printMovies(); int id=readPositiveInt("Movie ID to delete: "); if(bookingDao.deleteMovie(id)){log(manager,"MOVIE_DELETED","Deleted movie ID "+id);System.out.println("Movie deleted.");}else System.out.println("Cannot delete: movie not found or showtimes already exist."); }
                case "5" -> { printMovies(); int movieId=readPositiveInt("Movie ID: "); LocalDateTime starts=readDateTime("Start date/time (yyyy-MM-dd HH:mm): "); double price=readNonNegativeDouble("Ticket price: "); int rows=readPositiveInt("Seat rows (1-26): "); int seats=readPositiveInt("Seats per row (1-30): "); int screen=readPositiveInt("Screen number: "); if(rows>26||seats>30){System.out.println("Seat layout limit is 26 rows and 30 seats per row.");break;} int id=bookingDao.addShowtime(movieId,starts,price,rows,seats,screen); log(manager,"SHOWTIME_ADDED","Added showtime ID "+id+" for movie ID "+movieId); System.out.println("Showtime created. ID: "+id); }
                case "6" -> printShowtimes();
                case "7" -> { printShowtimes(); int id=readPositiveInt("Showtime ID: "); LocalDateTime starts=readDateTime("New start (yyyy-MM-dd HH:mm): "); double price=readNonNegativeDouble("New ticket price: "); int rows=readPositiveInt("Seat rows: "); int seats=readPositiveInt("Seats per row: "); int screen=readPositiveInt("Screen number: "); if(rows>26||seats>30){System.out.println("Seat layout limit is 26 rows and 30 seats per row.");break;} if(bookingDao.updateShowtime(id,starts,price,rows,seats,screen)){log(manager,"SHOWTIME_UPDATED","Updated showtime ID "+id);System.out.println("Showtime updated.");}else System.out.println("Cannot update: showtime not found or it already has active bookings."); }
                case "8" -> { printShowtimes(); int id=readPositiveInt("Showtime ID to cancel: "); if(bookingDao.cancelShowtime(id)){log(manager,"SHOWTIME_CANCELLED","Cancelled showtime ID "+id);System.out.println("Showtime cancelled.");}else System.out.println("Cannot cancel: showtime not found or has active bookings."); }
                default -> System.out.println("Invalid choice.");
            }
        }
    }
    private void printMovies() throws SQLException { var list=bookingDao.movies(); System.out.println("\n--- MOVIES ---"); if(list.isEmpty()){System.out.println("No movies yet.");return;} for(var m:list)System.out.printf("ID %d | %s | %s | %d min | %s | %s%n",m.id(),m.title(),m.genre(),m.duration(),m.rating(),m.description()); }
    private void printShowtimes() throws SQLException { var list=bookingDao.showtimes(false); System.out.println("\n--- SHOWTIMES ---"); if(list.isEmpty()){System.out.println("No showtimes found.");return;} for(var st:list)System.out.printf(Locale.US,"ID %d | %s | %s | %.2f | Screen %d | %d x %d seats | %s%n",st.id(),st.movieTitle(),st.startsAt(),st.price(),st.screenNo(),st.rows(),st.seatsPerRow(),st.status()); }
    private void browseMoviesAndShowtimes() throws SQLException { printMovies(); var list=bookingDao.showtimes(true); System.out.println("\n--- UPCOMING SHOWTIMES ---"); if(list.isEmpty()){System.out.println("No upcoming showtimes.");return;} for(var st:list)System.out.printf(Locale.US,"Showtime %d | %s | %s | Screen %d | Ticket %.2f%n",st.id(),st.movieTitle(),st.startsAt(),st.screenNo(),st.price()); }
    private void viewReports() throws SQLException {
        System.out.println("\n--- SALES REPORT ---");System.out.print("From date (yyyy-MM-dd): ");String from=scanner.nextLine().trim();System.out.print("To date (yyyy-MM-dd): ");String to=scanner.nextLine().trim();
        try{java.time.LocalDate start=java.time.LocalDate.parse(from);java.time.LocalDate end=java.time.LocalDate.parse(to);if(end.isBefore(start)){System.out.println("To date cannot be earlier than From date.");return;}}catch(Exception e){System.out.println("Invalid date. Use yyyy-MM-dd.");return;}
        System.out.println(bookingDao.salesSummary(from,to));
        System.out.println("--- TICKET SALES PER CASHIER ---\n" + bookingDao.salesByCashier(from,to));
        System.out.println("--- SNACK SALES PER CASHIER ---\n" + snackReportDao.salesByCashier(from,to));
        for(String line:bookingDao.salesByMovie(from,to))System.out.println(line);
        System.out.println(snackReportDao.salesSummary(from,to));
        var pending=bookingDao.pendingBookings();System.out.println("Pending ticket bookings: "+pending.size());
        System.out.println("\n--- SEAT OCCUPANCY BY SHOWTIME ---");
        for(var st:bookingDao.showtimes(false))System.out.println(st.movieTitle()+" | "+st.startsAt()+" | Screen "+st.screenNo()+" | "+bookingDao.seatOccupancySummary(st.id())+" | Available: "+bookingDao.availableSeats(st.id()).size());
        System.out.println("\n--- LOW STOCK ALERT (5 OR BELOW) ---");var all=productDao.getAllProducts().stream().filter(x->x.stock()<=5).toList();if(all.isEmpty())System.out.println("No low-stock products.");else for(Product x:all)System.out.println(x.name()+" | Stock: "+x.stock());
    }
    private LocalDateTime readDateTime(String prompt) { while(true){System.out.print(prompt);try{return LocalDateTime.parse(scanner.nextLine().trim(),SHOWTIME_FORMAT);}catch(Exception e){System.out.println("Use format yyyy-MM-dd HH:mm (example: 2026-12-20 19:30).");}} }

    // ---------------- PHYSICAL CINEMA CASHIER SALES ----------------
    private void sellWalkInTickets(User cashier) throws SQLException {
        browseMoviesAndShowtimes();
        int showtimeId=readPositiveInt("Select Showtime ID (0 to back): "); if(showtimeId==0)return;
        var showtime=bookingDao.showtimes(true).stream().filter(x->x.id()==showtimeId).findFirst().orElse(null);
        if(showtime==null){System.out.println("Showtime is unavailable.");return;}
        var available=bookingDao.availableSeats(showtimeId); var seatStatuses=bookingDao.seatStatuses(showtimeId);
        System.out.println("\nSEAT MAP (OO = available, HD = held, PD = paid)");
        for(int row=0;row<showtime.rows();row++){for(int col=1;col<=showtime.seatsPerRow();col++){String seat=""+(char)('A'+row)+col;System.out.printf("[%s:%s] ",seat,seatStatuses.getOrDefault(seat,"OO"));}System.out.println();}
        System.out.println(bookingDao.seatOccupancySummary(showtimeId)+" | Available seats: "+available.size());
        System.out.println("Available seat numbers: "+String.join(", ",available));
        System.out.print("Enter seat numbers separated by commas (e.g. A1,A2): ");
        List<String> seats=Arrays.stream(scanner.nextLine().split(",")).map(String::trim).filter(x->!x.isEmpty()).toList();
        if(seats.isEmpty())return;
        int walkinId=new com.cinema.dao.UserDao().getOrCreateWalkInCustomer();
        var booking=bookingDao.createBooking(walkinId,showtimeId,seats);
        String discountType="NONE"; double discount=0;
        System.out.print("Eligible Senior Citizen/PWD discount? Verify valid ID (Y/N): ");
        String discountId=null;
        if(scanner.nextLine().trim().equalsIgnoreCase("Y")){discountType="SENIOR_PWD_20";discount=Math.round(booking.total()*0.20*100.0)/100.0;discountId=readRequired("Verified Senior Citizen/PWD ID reference: ");}
        double due=Math.round((booking.total()-discount)*100.0)/100.0;
        System.out.printf(Locale.US,"Subtotal %.2f | Discount %.2f | AMOUNT DUE %.2f%n",booking.total(),discount,due);
        String method=choosePaymentMethod(); double received; String ref=null;
        while(true) {
            received=readNonNegativeDouble(method.equals("CASH")?"Cash received: ":"GCash amount received: ");
            if(method.equals("CASH") && received+0.00001<due){System.out.printf(Locale.US,"Insufficient cash. Amount due is %.2f.\n",due);continue;}
            if(method.equals("GCASH") && Math.abs(received-due)>0.00001){System.out.printf(Locale.US,"GCash amount must be exactly %.2f.\n",due);continue;}
            if(method.equals("GCASH")) { ref=readRequired("GCash reference number: "); if(bookingDao.isTicketReferenceUsed(ref)){System.out.println("That GCash reference number has already been used. Enter a different reference.");continue;} }
            break;
        }
        System.out.print("Confirm payment received? (Y/N): ");if(!scanner.nextLine().trim().equalsIgnoreCase("Y")){bookingDao.cancelWalkInPendingBooking(booking.id());System.out.println("Sale cancelled; seat released.");return;}
        bookingDao.payBooking(booking.id(),cashier.id(),method,received,discountType,discount,ref,discountId);
        double change=Math.round((received-due)*100.0)/100.0;
        String receipt="CINEMA TICKET RECEIPT\nTransaction time: "+java.time.LocalDateTime.now()+"\nBooking: "+booking.reference()+"\nMovie: "+booking.movie()+"\nShowtime: "+booking.startsAt()+"\nSeats: "+String.join(",",booking.seats())+"\nSubtotal: "+booking.total()+"\nDiscount: "+discountType+" "+discount+" | ID: "+(discountId==null?"N/A":discountId)+"\nTotal: "+due+"\nPayment: "+method+"\nReference: "+(ref==null?"N/A":ref)+"\nCash received: "+received+"\nChange: "+change+"\nCashier: "+cashier.username();
        saveReceipt(booking.reference(),receipt);System.out.println(receipt);log(cashier,"WALKIN_TICKET_SALE",booking.reference()+" total "+due);
    }

    private void sellWalkInSnacks(User cashier) throws SQLException {
        snackOrderDao.expirePendingOrders();
        List<Product> products=snackOrderDao.getAvailableSnacks();if(products.isEmpty()){System.out.println("No available snacks.");return;}
        printProductHeader();for(Product p:products)printProduct(p);Map<Integer,Integer> cart=new LinkedHashMap<>();
        while(true){int id=readPositiveInt("Snack ID (0 to checkout): ");if(id==0)break;Product p=products.stream().filter(x->x.id()==id).findFirst().orElse(null);if(p==null){System.out.println("Invalid product ID.");continue;}int qty=readPositiveInt("Quantity: ");int newQty=cart.getOrDefault(id,0)+qty;if(qty<=0||newQty>p.stock()){System.out.println("Quantity exceeds available stock ("+p.stock()+").");continue;}cart.put(id,newQty);}
        if(cart.isEmpty())return;int walkinId=new com.cinema.dao.UserDao().getOrCreateWalkInCustomer();int orderId=snackOrderDao.createPendingOrder(walkinId,cart);
        SnackOrder order=snackOrderDao.getPendingOrders().stream().filter(o->o.id()==orderId).findFirst().orElseThrow();
        String method=choosePaymentMethod();double received;String ref=null;
        while(true){
            received=readNonNegativeDouble(method.equals("CASH")?"Cash received: ":"GCash amount received: ");
            if(method.equals("CASH") && received+0.00001<order.totalAmount()){System.out.printf(Locale.US,"Insufficient cash. Amount due is %.2f.\n",order.totalAmount());continue;}
            if(method.equals("GCASH") && Math.abs(received-order.totalAmount())>0.00001){System.out.printf(Locale.US,"GCash amount must be exactly %.2f.\n",order.totalAmount());continue;}
            if(method.equals("GCASH")){ref=readRequired("GCash reference number: ");if(snackOrderDao.isSnackReferenceUsed(ref)){System.out.println("That GCash reference number has already been used. Enter a different reference.");continue;}}
            break;
        }
        System.out.print("Confirm payment received? (Y/N): ");if(!scanner.nextLine().trim().equalsIgnoreCase("Y")){snackOrderDao.cancelPendingOrder(orderId);log(cashier,"SNACK_ORDER_CANCELLED","Cancelled unpaid snack order "+orderId+" at customer request.");System.out.println("Snack order cancelled. No stock was deducted.");return;}
        snackOrderDao.completePayment(orderId,cashier.id(),method,received,ref);double change=Math.round((received-order.totalAmount())*100.0)/100.0;
        StringBuilder receiptBuilder=new StringBuilder("SNACK SALES RECEIPT\nTransaction time: ").append(java.time.LocalDateTime.now()).append("\nOrder: ").append(orderId).append("\n");for(SnackOrderItem it:snackOrderDao.getOrderItems(orderId))receiptBuilder.append(it.productName()).append(" x ").append(it.quantity()).append(" = ").append(it.lineTotal()).append("\n");String receipt=receiptBuilder.append("Amount: ").append(order.totalAmount()).append("\nPayment: ").append(method).append("\nReference: ").append(ref==null?"N/A":ref).append("\nReceived: ").append(received).append("\nChange: ").append(change).append("\nCashier: ").append(cashier.username()).toString();saveReceipt("SNACK-"+orderId,receipt);System.out.println(receipt);log(cashier,"WALKIN_SNACK_SALE","Snack order "+orderId+" paid.");
    }

    private void showCashierSalesToday(User cashier) throws SQLException {
        System.out.println("\n--- MY SALES TODAY ---");
        System.out.println(bookingDao.cashierSalesToday(cashier.id()));
        System.out.println(snackOrderDao.cashierSalesToday(cashier.id()));
    }

    private void reprintReceipt(User cashier) {
        System.out.print("Enter booking reference or SNACK-order reference (e.g. CRS-ABC12345 or SNACK-12): ");
        String ref = scanner.nextLine().trim();
        if (!ref.matches("[A-Za-z0-9-]{1,60}")) {
            System.out.println("Invalid receipt reference."); return;
        }
        java.nio.file.Path receipt = java.nio.file.Path.of("receipts", ref + ".txt");
        try {
            if (!java.nio.file.Files.isRegularFile(receipt)) { System.out.println("Receipt not found."); return; }
            String content = java.nio.file.Files.readString(receipt);
            System.out.println("\n--- RECEIPT REPRINT ---\n" + content);
            log(cashier, "RECEIPT_REPRINTED", "Reprinted receipt " + ref);
        } catch (java.io.IOException e) { System.out.println("Could not read receipt: " + e.getMessage()); }
    }

    private void cancelSnackOrder(User cashier) throws SQLException {
        System.out.println("Cashier may void a paid snack order before it is handed to the customer.");
        int orderId=readPositiveInt("Snack Order ID to void (0 to back): "); if(orderId==0)return;
        System.out.print("Confirm the snack order has NOT been handed to the customer? (Y/N): ");
        if(!scanner.nextLine().trim().equalsIgnoreCase("Y")){System.out.println("Void cancelled.");return;}
        String reason=readRequired("Void reason: ");
        if(snackOrderDao.voidPaidOrder(orderId,cashier.id())) {
            log(cashier,"SNACK_ORDER_VOIDED","Voided snack order "+orderId+". Reason: "+reason);
            System.out.println("Snack order voided. Stock restored. No Manager refund review is required for this counter void.");
        }
    }

    private String choosePaymentMethod(){while(true){System.out.print("Payment method 1. CASH  2. GCASH: ");String x=scanner.nextLine().trim();if(x.equals("1"))return "CASH";if(x.equals("2"))return "GCASH";System.out.println("Choose 1 or 2.");}}
    private void saveReceipt(String ref,String content){try{java.nio.file.Path dir=java.nio.file.Path.of("receipts");java.nio.file.Files.createDirectories(dir);java.nio.file.Files.writeString(dir.resolve(ref+".txt"),content+System.lineSeparator());}catch(java.io.IOException e){System.out.println("Receipt file could not be saved: "+e.getMessage());}}
    private void resolveRefunds(User manager)throws SQLException{var requests=bookingDao.refundRequests();if(requests.isEmpty()){System.out.println("No refund requests awaiting review.");return;}for(var b:requests)System.out.printf("ID %d | %s | %s | %s | %.2f%n",b.id(),b.reference(),b.movie(),b.customer(),b.total());
        for(var b:requests)System.out.println("  Reason: "+b.refundReason());
        int id=readPositiveInt("Booking ID to resolve (0 to back): ");if(id==0)return;System.out.print("1. Approve refund  2. Reject refund: ");String choice=scanner.nextLine().trim();if(!choice.equals("1")&&!choice.equals("2"))return;if(bookingDao.resolveRefund(id,choice.equals("1"))){log(manager,choice.equals("1")?"REFUND_APPROVED":"REFUND_REJECTED","Resolved refund request for booking "+id);System.out.println("Refund decision recorded. Process the actual refund manually if approved.");}else System.out.println("Request not found or already resolved.");}
    private void requestTicketRefund(User cashier)throws SQLException{
        System.out.println("Paid ticket cancellations are only accepted before showtime.");
        int id=readPositiveInt("Booking ID to cancel/request refund (0 to back): "); if(id==0)return;
        String reason=readRequired("Reason for cancellation/refund request: ");
        if(bookingDao.requestRefund(id,reason)){log(cashier,"REFUND_REQUESTED","Cashier submitted refund review for booking "+id+". Reason: "+reason);System.out.println("Refund request submitted. Ticket remains PAID and its seats remain reserved until Manager/Admin review.");}
    }

    private void printProductHeader() { System.out.printf("%-5s %-22s %-14s %10s %8s %s%n", "ID", "NAME", "CATEGORY", "PRICE", "STOCK", "DESCRIPTION"); }
    private void printProduct(Product p) { System.out.printf(Locale.US, "%-5d %-22s %-14s %10.2f %8d %s%n", p.id(), p.name(), p.category(), p.price(), p.stock(), p.description()); }
    private void log(User user, String type, String description) {
        try { logDao.logAction(user.id(), type, description); }
        catch (SQLException e) { System.out.println("Warning: operation succeeded but audit log failed: " + e.getMessage()); }
    }
    private void changePassword(User user){
        System.out.print("Current password: ");String current=scanner.nextLine();System.out.print("New password (8-128 chars): ");String next=scanner.nextLine();if(next.length()<8||next.length()>128){System.out.println("Password must be 8-128 characters.");return;}try{if(new com.cinema.dao.UserDao().updatePassword(user.id(),current,next)){log(user,"PASSWORD_CHANGED","Password changed successfully.");System.out.println("Password changed.");}else System.out.println("Current password is incorrect.");}catch(SQLException e){System.out.println("Password change failed: "+e.getMessage());}
    }
    private String readRequired(String prompt) {
        while (true) { System.out.print(prompt); String value = scanner.nextLine().trim(); if (!value.isEmpty()) return value; System.out.println("This field is required."); }
    }
    private int readPositiveInt(String prompt) { return InputHelper.readPositiveInt(scanner,prompt,prompt.contains("(0 to")); }
    private int readNonNegativeInt(String prompt) {
        while (true) { System.out.print(prompt); try { int value = Integer.parseInt(scanner.nextLine().trim()); if (value >= 0) return value; } catch (NumberFormatException ignored) { } System.out.println("Enter a valid whole number (0 or greater)."); }
    }
    private double readNonNegativeDouble(String prompt) { return InputHelper.readNonNegativeDouble(scanner,prompt); }
    private String readOptional(String prompt, String old) { System.out.print(prompt); String value = scanner.nextLine().trim(); return value.isEmpty() ? old : value; }
    private int readOptionalInt(String prompt, int old) {
        while (true) { System.out.print(prompt); String raw = scanner.nextLine().trim(); if (raw.isEmpty()) return old; try { int value = Integer.parseInt(raw); if (value >= 0) return value; } catch (NumberFormatException ignored) { } System.out.println("Enter a whole number (0 or greater), or press ENTER to keep current."); }
    }
    private double readOptionalDouble(String prompt, double old) {
        while (true) { System.out.print(prompt); String raw = scanner.nextLine().trim(); if (raw.isEmpty()) return old; try { double value = Double.parseDouble(raw); if (Double.isFinite(value) && value >= 0) return value; } catch (NumberFormatException ignored) { } System.out.println("Enter a valid amount (0 or greater), or press ENTER to keep current."); }
    }
}
