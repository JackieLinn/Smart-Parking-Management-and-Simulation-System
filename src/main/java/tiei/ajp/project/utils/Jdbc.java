/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Runs annotated repository methods on the current JDBC transaction.
 */
public class Jdbc implements AutoCloseable {
    private static final Pattern PARAMETER = Pattern.compile("'(?:''|[^'])*'|:([A-Za-z][A-Za-z0-9_]*)");
    private final Connection connection;
    private int depth;
    private final Map<String, PreparedStatement> statementCache = new HashMap<>();
    private final ThreadLocal<WriteBatch> recording = new ThreadLocal<>();
    private boolean unusable;

    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet row) throws SQLException;
    }

    /** A generated or looked-up ID that becomes available while the writer executes the batch. */
    public static class Key {
        private Long value;

        public long value() {
            if (value == null) throw new IllegalStateException("MySQL key has not been written");
            return value;
        }
    }

    public static class WriteBatch {
        private final List<Command> commands = new ArrayList<>();
    }

    private record Command(String sql, List<Object> values, Key key, boolean scalar) {}

    public Jdbc(String url, String user, String password) {
        this(url, user, password, false);
    }

    public Jdbc(String url, String user, String password, boolean multiQueries) {
        try {
            var properties = new Properties();
            properties.setProperty("user", user);
            properties.setProperty("password", password);
            if (multiQueries) properties.setProperty("allowMultiQueries", "true");
            connection = DriverManager.getConnection(url, properties);
            connection.setAutoCommit(false);
        } catch (SQLException error) {
            throw failure("connect", error);
        }
    }

    /**
     * Runs work under the connection lock. The outermost call commits or rolls back the transaction.
     *
     * @param <T> type of the result
     * @param work database work to run within the transaction
     * @return the result supplied by the work
     */
    public synchronized <T> T transaction(Supplier<T> work) {
        requireUsable();
        if (depth != 0) return work.get();
        depth++;
        try {
            T value = work.get();
            connection.commit();
            return value;
        } catch (SQLException | RuntimeException | Error error) {
            try {
                connection.rollback();
            } catch (SQLException rollback) {
                error.addSuppressed(rollback);
            }
            if (error instanceof SQLException || error instanceof IllegalStateException && error.getCause() instanceof SQLException) {
                unusable = true;
            }
            if (error instanceof SQLException sql) throw failure("commit", sql);
            if (error instanceof RuntimeException runtime) throw runtime;
            throw (Error) error;
        } finally {
            depth--;
        }
    }

    private void requireUsable() {
        if (unusable) throw new IllegalStateException("Restart the console to reload the last committed MySQL state");
    }

    /**
     * Reports whether the current work is in a database transaction or is recording a simulation write batch.
     *
     * @return {@code true} while recording writes or executing a database transaction
     */
    public boolean inTransaction() {
        if (recording.get() != null) return true;
        synchronized (this) {
            return depth != 0;
        }
    }

    public boolean recordingWrites() {
        return recording.get() != null;
    }

    /**
     * Captures SQL writes from the calling thread for later execution by the simulation writer.
     *
     * @param work the operation to execute
     * @return the collected SQL writes in capture order
     */
    public WriteBatch recordWrites(Runnable work) {
        var batch = new WriteBatch();
        recording.set(batch);
        try {
            work.run();
            return batch;
        } finally {
            recording.remove();
        }
    }

    /**
     * Executes captured batches in order in one transaction so business changes and simulation progress commit together.
     *
     * @param batches the captured write batches in submission order
     */
    public void writeBatches(List<WriteBatch> batches) {
        transaction(() -> {
            var commands = new ArrayList<Command>();
            for (var batch : batches) commands.addAll(batch.commands);
            try {
                for (int from = 0; from < commands.size(); from += 256) {
                    writeCommands(commands.subList(from, Math.min(from + 256, commands.size())));
                }
            } catch (SQLException error) {
                throw failure("write simulation batch", error);
            }
            return null;
        });
    }

    /**
     * Executes a group of statements and resolves generated keys for dependent writes.
     * MySQL session variables connect statements in the same group. Later groups bind the resolved keys.
     *
     * @param commands the recorded SQL statements in their execution order
     * @throws SQLException if a statement fails or the generated keys cannot be read
     */
    private void writeCommands(List<Command> commands) throws SQLException {
        // Same-packet commands reference MySQL session variables. Later packets bind the returned IDs.
        var variables = new IdentityHashMap<Key, String>();
        var keys = new ArrayList<Key>();
        var values = new ArrayList<Object>();
        var sql = new StringBuilder();
        for (var command : commands) {
            String variable = command.key == null ? null : "@parking_key_" + keys.size();
            if (command.scalar) sql.append("SET ").append(variable).append("=(");
            int index = 0;
            for (int offset = 0; offset < command.sql.length(); offset++) {
                char character = command.sql.charAt(offset);
                if (character != '?') {
                    sql.append(character);
                    continue;
                }
                Object value = command.values.get(index++);
                String reference = value instanceof Key key ? variables.get(key) : null;
                if (reference != null) {
                    sql.append(reference);
                } else {
                    sql.append('?');
                    values.add(value);
                }
            }
            if (command.scalar) sql.append(')');
            sql.append(';');
            if (variable != null) {
                if (!command.scalar) sql.append("SET ").append(variable).append("=LAST_INSERT_ID();");
                variables.put(command.key, variable);
                keys.add(command.key);
            }
        }
        if (!keys.isEmpty()) {
            sql.append("SELECT ");
            for (int index = 0; index < keys.size(); index++) {
                if (index != 0) sql.append(',');
                sql.append(variables.get(keys.get(index)));
            }
        }
        try (var statement = connection.prepareStatement(sql.toString())) {
            bind(statement, values);
            boolean result = statement.execute();
            for (;;) {
                if (result) {
                    try (var rows = statement.getResultSet()) {
                        if (!rows.next()) throw new SQLException("Missing simulation batch keys");
                        for (int index = 0; index < keys.size(); index++) {
                            keys.get(index).value = rows.getLong(index + 1);
                            if (rows.wasNull()) throw new SQLException("Missing simulation batch key " + index);
                        }
                    }
                } else if (statement.getUpdateCount() == -1) {
                    break;
                }
                result = statement.getMoreResults();
            }
        }
    }

    /**
     * Creates a proxy that binds repository arguments to annotated SQL and maps query results.
     *
     * @param <T> the repository interface type
     * @param type the annotated repository interface to implement
     * @return a proxy implementing the supplied repository interface
     */
    public <T> T repository(Class<T> type) {
        Map<Method, String> queries = new java.util.concurrent.ConcurrentHashMap<>();
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, arguments) -> execute(method, arguments, queries)));
    }

    private Object execute(Method method, Object[] arguments, Map<Method, String> queries) {
        var select = method.getAnnotation(Select.class);
        var insert = method.getAnnotation(Insert.class);
        var update = method.getAnnotation(Update.class);
        var delete = method.getAnnotation(Delete.class);
        String sql = queries.computeIfAbsent(method, ignored -> {
            if (select != null) return select.value();
            if (insert != null) return insert.value();
            if (update != null) return update.value();
            if (delete != null) return delete.value();
            throw new IllegalArgumentException("Missing JDBC annotation on " + method.getName());
        });
        Map<String, Object> values = new HashMap<>();
        RowMapper<?> mapper = null;
        var parameters = method.getParameters();
        for (int index = 0; index < parameters.length; index++) {
            var parameter = parameters[index].getAnnotation(Param.class);
            if (parameter != null) {
                values.put(parameter.value(), arguments[index]);
            } else if (arguments[index] instanceof RowMapper<?> rowMapper) {
                mapper = rowMapper;
            } else if (arguments[index] instanceof Map<?, ?> columns) {
                columns.forEach((key, value) -> values.put((String) key, value));
            } else {
                throw new IllegalArgumentException("Missing @Param on " + method.getName());
            }
        }
        var bound = new ArrayList<>();
        String prepared = PARAMETER.matcher(sql).replaceAll(match -> {
            String key = match.group(1);
            if (key == null) return java.util.regex.Matcher.quoteReplacement(match.group());
            if (!values.containsKey(key)) throw new IllegalArgumentException("Missing SQL parameter " + key);
            bound.add(values.get(key));
            return "?";
        });
        boolean generated = insert != null && insert.generatedKey();
        boolean keyResult = method.getReturnType() == Key.class;
        var batch = recording.get();
        if (batch != null) {
            if (!keyResult && (generated || select != null)) {
                throw new IllegalStateException("Simulation write batch cannot read " + method.getName());
            }
            Key key = keyResult ? new Key() : null;
            batch.commands.add(new Command(prepared, bound, key, select != null));
            return keyResult ? key : 0;
        }
        return executeNow(method, prepared, bound, select != null, generated, keyResult, mapper);
    }

    private synchronized Object executeNow(Method method, String prepared, List<Object> bound, boolean select,
                                           boolean generated, boolean keyResult, RowMapper<?> mapper) {
        requireUsable();
        try {
            String cacheKey = (generated ? "key:" : "no-key:") + prepared;
            PreparedStatement statement = statementCache.get(cacheKey);
            if (statement == null) {
                statement = connection.prepareStatement(prepared,
                        generated ? Statement.RETURN_GENERATED_KEYS : Statement.NO_GENERATED_KEYS);
                statementCache.put(cacheKey, statement);
            }
            bind(statement, bound);
            if (select) {
                if (mapper == null && !keyResult) throw new IllegalArgumentException("@Select requires a row mapper");
                try (ResultSet rows = statement.executeQuery()) {
                    if (keyResult) {
                        var key = readKey(rows);
                        if (depth == 0) connection.commit();
                        return key;
                    }
                    List<Object> result = new ArrayList<>();
                    while (rows.next()) result.add(mapper.map(rows));
                    if (depth == 0) connection.commit();
                    return result;
                }
            }
            int count = statement.executeUpdate();
            Object result = count;
            if (generated) {
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    var key = readKey(keys);
                    result = keyResult ? key : key.value();
                }
            }
            if (depth == 0) connection.commit();
            return result;
        } catch (SQLException error) {
            if (depth == 0) {
                try {
                    connection.rollback();
                } catch (SQLException rollback) {
                    error.addSuppressed(rollback);
                }
            }
            throw failure(method.getName(), error);
        }
    }

    private static Key readKey(ResultSet rows) throws SQLException {
        if (!rows.next()) throw new SQLException("Statement returned no key");
        var key = new Key();
        key.value = rows.getLong(1);
        if (rows.wasNull()) throw new SQLException("Statement returned a null key");
        return key;
    }

    private static void bind(PreparedStatement statement, List<Object> bound) throws SQLException {
        for (int index = 0; index < bound.size(); index++) {
            Object value = bound.get(index);
            if (value instanceof Key key) value = key.value();
            if (value instanceof Instant instant) value = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
            if (value instanceof Enum<?> choice) value = choice.name();
            statement.setObject(index + 1, value);
        }
    }

    public static Instant instant(ResultSet row, String column) throws SQLException {
        var local = row.getObject(column, LocalDateTime.class);
        return local == null ? null : local.toInstant(ZoneOffset.UTC);
    }

    private static IllegalStateException failure(String action, SQLException error) {
        return new IllegalStateException(String.format(Locale.ROOT, "MySQL %s failed (%s): %s",
                action, error.getSQLState(), error.getMessage()), error);
    }

    @Override
    public synchronized void close() {
        try {
            connection.close();
        } catch (SQLException error) {
            throw failure("close", error);
        }
    }
}
