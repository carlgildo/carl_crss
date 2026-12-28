# Cinema Reservation and Snack System — Walk-in Counter Edition

A Java 17 + Maven + SQLite console system designed to model a physical cinema counter. Customers are served by a cashier; there is no customer account, online ticket booking, or online snack ordering.

## Staff roles
- **ADMIN** — manages staff accounts, approves/rejects Cashier registrations, manages products/snacks, movies and showtimes, views audit logs, and reviews ticket refund requests.
- **MANAGER** — manages products/snacks, restocks inventory, manages movies/showtimes and screens, views date-filtered reports and low-stock alerts, and reviews refund requests.
- **CASHIER** — registers for a staff account (pending Admin approval), sells walk-in tickets and snacks, selects seats, records Cash/GCash payments, applies eligible Senior Citizen/PWD discount after checking the presented ID, prints/reprints TXT receipts, views own sales for today, submits ticket refund requests, and voids eligible snack sales before handover.
- **WALK-IN CUSTOMER** — internal inactive database account used only to associate counter sales with a customer record. It cannot register, log in, book online, or order online.

## Registration and login
1. The startup menu provides **Staff Login**, **Register as Cashier**, and **Exit**.
2. Cashier self-registration creates a `CASHIER` account with `PENDING` status.
3. Admin reviews pending Cashier applications and approves or rejects them.
4. Only `APPROVED` staff accounts can log in. Admin can also create Manager/Cashier accounts directly.

## Walk-in ticket sale
1. Cashier selects a movie and upcoming showtime.
2. The system displays the screen number and seat map (`OO` available, `XX` occupied).
3. Cashier selects one or more seats; database seat claims prevent duplicate sales for the same showtime.
4. Cashier checks the Senior Citizen/PWD ID if a 20% discount is applicable and records an ID reference.
5. Cashier accepts Cash or manually verifies GCash. GCash requires the exact amount and a unique reference number.
6. The system records payment, calculates change, confirms the booking, and saves a TXT ticket receipt in `receipts/`.

## Walk-in snack sale
1. Cashier selects snacks/drinks and quantities.
2. Cashier accepts Cash or manually verifies GCash (exact amount and reference number required).
3. Stock is deducted only after successful payment.
4. A TXT receipt is saved in `receipts/`.
5. An unpaid order can be cancelled by the cashier; pending snack orders also expire after 30 minutes. A paid order may be voided by the cashier before handover; stock is restored and the payment is marked `VOIDED`.

## Refund and cancellation policy
- Cashier submits a ticket cancellation/refund request with a reason before showtime.
- The booking is cancelled and seats are released; refund status becomes `REVIEW_REQUIRED`.
- Manager or Admin records `REFUNDED` or `REJECTED`. Actual money transfer is manual; there is no live GCash/bank integration.
- Requests after showtime starts or passes are blocked.

## Manager operations and reports
- Product CRUD and separate Restock Product action.
- Movie and Showtime CRUD with screen assignment and same-screen overlap validation (movie duration plus 15-minute turnover).
- Date-filtered ticket/snack sales, sales per cashier, sales per movie, and low-stock alert (stock 5 or below).

## Audit and security
- PBKDF2WithHmacSHA256 password hashing.
- Admin password is seeded using `INSERT OR IGNORE`; an existing password is not reset on every startup.
- Staff can change their password after verifying the current password.
- Failed login, Cashier registration, staff approval/rejection, password changes, sales, voids, and refund decisions are logged where applicable.
- SQLite foreign-key enforcement is enabled for every connection.
- Schema upgrades use column-existence checks before `ALTER TABLE`, preserving existing database columns and records.

## Default Admin
- Username: `admincrss`
- Initial password: `admincrss`

Change this password after the first login. The initializer does not reset an existing Admin password on each startup.

## Requirements and run instructions
- JDK 17 or later
- IntelliJ IDEA
- Maven 3.8+

1. Extract the ZIP.
2. Open the `CinemaReservationAndSnackSystem` folder (the folder containing `pom.xml`) in IntelliJ as a Maven project.
3. Set Project SDK to Java 17 or later and allow Maven dependencies to load.
4. Run `src/main/java/com/cinema/Main.java`, or run `mvn clean test` followed by `mvn exec:java` in a terminal.
5. Sign in with the default Admin credentials, change the password, then create Manager/Cashier accounts or approve a Cashier registration.

The database file `CinemaReservationAndSnackSystem.db` is created in the working directory. Back it up before replacing or deleting it.

## Verification note
Java 17 source compilation and local pure-Java smoke checks are run before packaging. The SQLite JDBC-backed application must still be tested on the target computer with Maven dependencies available; see `TEST_GUIDE.txt`. GCash verification and actual refunds are manual staff actions. TXT receipts are generated; physical printer integration is not included.
