package com.kawa.filter;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/** A reservation survives client and gateway restarts, including ambiguous upstream timeouts. */
final class ApprovalDispatchLedger {
    enum Reservation { RESERVED, DUPLICATE, UNAVAILABLE }

    private final String url;
    private final String user;
    private final String password;

    ApprovalDispatchLedger(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    Reservation reserve(String key) throws SQLException {
        if (url.isEmpty()) return Reservation.UNAVAILABLE;
        try (Connection connection = DriverManager.getConnection(url, user, password);
             PreparedStatement insert = connection.prepareStatement("INSERT INTO trip_approval_dispatch(approval_id) VALUES(?)")) {
            connection.setAutoCommit(true);
            insert.setQueryTimeout(5);
            insert.setString(1, key);
            insert.executeUpdate();
            return Reservation.RESERVED;
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) return Reservation.DUPLICATE;
            throw e;
        }
    }
}
