package com.ladybugdb;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;


/**
 * Connection is used to interact with a Database instance. Each Connection is thread-safe. Multiple
 * connections can connect to the same Database instance in a multi-threaded environment.
 */
public class Connection implements AutoCloseable {

    long conn_ref;
    boolean destroyed = false;

    /**
     * Creates a connection to the database.
     *
     * @param db: Database instance.
     */
    public Connection(Database db) {
        if (db == null)
            throw new AssertionError("Cannot create connection, database is null.");
        conn_ref = Native.lbugConnectionInit(db);
    }

    /**
     * Check if the connection has been destroyed.
     *
     * @throws RuntimeException If the connection has been destroyed.
     */
    private void checkNotDestroyed() {
        if (destroyed)
            throw new RuntimeException("Connection has been destroyed.");
    }

    /**
     * Close the connection and release the underlying resources. This method is invoked automatically on objects managed by the try-with-resources statement.
     *
     * @throws RuntimeException If the connection has been destroyed.
     */
    @Override
    public void close() {
        destroy();
    }

    /**
     * Destroy the connection.
     *
     * @throws RuntimeException If the connection has been destroyed.
     */
    private void destroy() {
        checkNotDestroyed();
        Native.lbugConnectionDestroy(this);
        destroyed = true;
    }

    /**
     * Return the maximum number of threads used for execution in the current connection.
     *
     * @return The maximum number of threads used for execution in the current connection.
     * @throws RuntimeException If the connection has been destroyed.
     */
    public long getMaxNumThreadForExec() {
        checkNotDestroyed();
        return Native.lbugConnectionGetMaxNumThreadForExec(this);
    }

    /**
     * Sets the maximum number of threads to use for execution in the current connection.
     *
     * @param numThreads: The maximum number of threads to use for execution in the current connection
     * @throws RuntimeException If the connection has been destroyed.
     */
    public void setMaxNumThreadForExec(long numThreads) {
        checkNotDestroyed();
        Native.lbugConnectionSetMaxNumThreadForExec(this, numThreads);
    }

    /**
     * Executes the given query and returns the result.
     *
     * @param queryStr: The query to execute.
     * @return The result of the query.
     * @throws RuntimeException If the connection has been destroyed.
     */
    public QueryResult query(String queryStr) {
        checkNotDestroyed();
        return Native.lbugConnectionQuery(this, queryStr);
    }

    /**
     * Prepares the given query and returns the prepared statement.
     *
     * @param queryStr: The query to prepare.
     * @return The prepared statement.
     * @throws RuntimeException If the connection has been destroyed.
     */
    public PreparedStatement prepare(String queryStr) {
        checkNotDestroyed();
        return Native.lbugConnectionPrepare(this, queryStr);
    }

    /**
     * Executes the given prepared statement with args and returns the result.
     *
     * <p>Values that are not already {@link Value} instances are automatically converted from
     * their boxed Java type (e.g. {@link String}, {@link Long}, {@link java.util.UUID}, etc.).
     * If a value's type is not supported, an {@link IllegalArgumentException} is thrown instead
     * of crashing the JVM.
     *
     * @param ps The prepared statement to execute.
     * @param params The parameter map. Each value must be a {@link Value} or one of the
     *               supported boxed types: Boolean, Byte, Short, Integer, Long, BigInteger,
     *               Float, Double, BigDecimal, String, InternalID, UUID, LocalDate, Instant,
     *               Duration.
     * @return The result of the query.
     * @throws RuntimeException         If the connection has been destroyed.
     * @throws IllegalArgumentException  If a parameter value has an unsupported type.
     */
    public QueryResult execute(PreparedStatement ps, Map<String, ?> params) {
        checkNotDestroyed();
        return Native.lbugConnectionExecute(this, ps, coerceParams(params));
    }

    /**
     * Convert the user-supplied {@code Map<String, ?>} into the strict
     * {@code Map<String, Value>} shape the JNI binding expects. Already-wrapped
     * {@link Value} instances are passed through (the JNI will clone them when
     * binding); boxed Java types are auto-converted via {@link Value#Value}.
     *
     * <p>Doing the conversion on the Java side keeps the public API ergonomic
     * ({@code Map<String, ?>} instead of forcing users into a raw-type cast)
     * while letting the native binding stay strictly typed — no
     * {@code @SuppressWarnings("unchecked")} required, and the conversion logic
     * is testable without round-tripping through JNI.
     */
    private static Map<String, Value> coerceParams(Map<String, ?> params) {
        Map<String, Value> coerced = new LinkedHashMap<>(params.size());
        for (Map.Entry<String, ?> e : params.entrySet()) {
            coerced.put(e.getKey(), coerceParam(e.getKey(), e.getValue()));
        }
        return coerced;
    }

    private static Value coerceParam(String key, Object v) {
        // Kept (Android): the upstream Java 21 pattern-matching switch needs SwitchBootstraps, which the Android
        // runtime does not provide; an equivalent instanceof chain keeps the same contract.
        if (v == null) {
            throw new IllegalArgumentException(
                "Parameter '" + key + "' is null; use Value.createNull() to bind SQL NULL.");
        }
        if (v instanceof Value) return (Value) v;
        if (v instanceof Boolean || v instanceof Byte || v instanceof Short || v instanceof Integer
                || v instanceof Long || v instanceof BigInteger || v instanceof Float || v instanceof Double
                || v instanceof BigDecimal || v instanceof String || v instanceof InternalID || v instanceof UUID
                || v instanceof LocalDate || v instanceof Instant || v instanceof Duration) {
            return new Value(v);
        }
        throw new IllegalArgumentException(
            "Parameter '" + key + "' has unsupported type " + v.getClass().getName()
                + ". Accepted types: Value, Boolean, Byte, Short, Integer, Long, "
                + "BigInteger, Float, Double, BigDecimal, String, InternalID, UUID, "
                + "LocalDate, Instant, Duration");
    }

    /**
     * Interrupts all queries currently executed within this connection.
     *
     * @throws RuntimeException If the connection has been destroyed.
     */
    public void interrupt() {
        checkNotDestroyed();
        Native.lbugConnectionInterrupt(this);
    }

    /**
     * Sets the query timeout value of the current connection. A value of zero (the default) disables the timeout.
     *
     * @param timeoutInMs: The query timeout value in milliseconds.
     * @throws RuntimeException If the connection has been destroyed.
     */
    public void setQueryTimeout(long timeoutInMs) {
        checkNotDestroyed();
        Native.lbugConnectionSetQueryTimeout(this, timeoutInMs);
    }




}
