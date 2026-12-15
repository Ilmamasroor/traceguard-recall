package ai.traceguard.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;

/** A small JDBC helper: every unit of work is one transaction and every value is a bound parameter. */
public final class Db {
    @FunctionalInterface public interface Work<T> { T run(Tx tx) throws SQLException; }
    @FunctionalInterface public interface Row<T> { T map(ResultSet rs) throws SQLException; }

    private final DataSource dataSource;

    public Db(DataSource dataSource) { this.dataSource = dataSource; }

    public <T> T tx(Work<T> work) {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                T result = work.run(new Tx(connection));
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            } finally {
                connection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Database error: " + e.getMessage(), e);
        }
    }

    /** Creates the tables if they are missing. */
    public void createSchema(String resource) {
        try (InputStream in = Db.class.getResourceAsStream(resource)) {
            String sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            tx(tx -> {
                try (Statement statement = tx.connection.createStatement()) { return statement.execute(sql); }
            });
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static final class Tx {
        private final Connection connection;

        Tx(Connection connection) { this.connection = connection; }

        public <T> List<T> list(String sql, Row<T> row, Object... args) throws SQLException {
            try (PreparedStatement statement = prepare(sql, args); ResultSet rs = statement.executeQuery()) {
                List<T> rows = new ArrayList<>();
                while (rs.next()) rows.add(row.map(rs));
                return rows;
            }
        }

        public <T> Optional<T> one(String sql, Row<T> row, Object... args) throws SQLException {
            List<T> rows = list(sql, row, args);
            return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.getFirst());
        }

        public int update(String sql, Object... args) throws SQLException {
            try (PreparedStatement statement = prepare(sql, args)) { return statement.executeUpdate(); }
        }

        public void batch(String sql, List<Object[]> rows) throws SQLException {
            if (rows.isEmpty()) return;
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (Object[] row : rows) { bind(statement, row); statement.addBatch(); }
                statement.executeBatch();
            }
        }

        private PreparedStatement prepare(String sql, Object... args) throws SQLException {
            PreparedStatement statement = connection.prepareStatement(sql);
            bind(statement, args);
            return statement;
        }

        /** A collection becomes a PostgreSQL array, for use with "= any(?)". */
        private void bind(PreparedStatement statement, Object... args) throws SQLException {
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Collection<?> values) {
                    boolean numbers = !values.isEmpty() && values.iterator().next() instanceof Long;
                    statement.setArray(i + 1, connection.createArrayOf(numbers ? "bigint" : "text", values.toArray()));
                } else {
                    statement.setObject(i + 1, args[i]);
                }
            }
        }
    }
}
