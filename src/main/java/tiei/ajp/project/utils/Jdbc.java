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
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    private boolean unusable;

    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet row) throws SQLException;
    }

    public Jdbc(String url, String user, String password) {
        try {
            connection = DriverManager.getConnection(url, user, password);
            connection.setAutoCommit(false);
        } catch (SQLException error) {
            throw failure("connect", error);
        }
    }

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

    public synchronized boolean inTransaction() {
        return depth != 0;
    }

    public <T> T repository(Class<T> type) {
        Map<Method, String> queries = new HashMap<>();
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, arguments) -> execute(method, arguments, queries)));
    }

    private synchronized Object execute(Method method, Object[] arguments, Map<Method, String> queries) {
        requireUsable();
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
        try {
            String cacheKey = (generated ? "key:" : "no-key:") + prepared;
            PreparedStatement statement = statementCache.get(cacheKey);
            if (statement == null) {
                statement = connection.prepareStatement(prepared,
                        generated ? Statement.RETURN_GENERATED_KEYS : Statement.NO_GENERATED_KEYS);
                statementCache.put(cacheKey, statement);
            }
            for (int index = 0; index < bound.size(); index++) {
                Object value = bound.get(index);
                if (value instanceof Instant instant) value = LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
                if (value instanceof Enum<?> choice) value = choice.name();
                statement.setObject(index + 1, value);
            }
            if (select != null) {
                if (mapper == null) throw new IllegalArgumentException("@Select requires a row mapper");
                try (ResultSet rows = statement.executeQuery()) {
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
                    if (!keys.next()) throw new SQLException("Insert returned no generated key");
                    result = keys.getLong(1);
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
