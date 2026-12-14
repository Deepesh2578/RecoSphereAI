package com.recosherai.evaluation;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicLong;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.AbstractDataSource;

/**
 * Test-only {@link DataSource} wrapper that counts prepared statements. It is
 * used to report database round trips per recommendation without asserting
 * latency thresholds.
 */
final class CountingDataSource extends AbstractDataSource {

    private final DataSource delegate;
    private final AtomicLong statements = new AtomicLong();

    CountingDataSource(DataSource delegate) {
        this.delegate = delegate;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return wrap(delegate.getConnection());
    }

    @Override
    public Connection getConnection(String username, String password)
            throws SQLException {
        return wrap(delegate.getConnection(username, password));
    }

    long statementCount() {
        return statements.get();
    }

    void reset() {
        statements.set(0L);
    }

    private Connection wrap(Connection connection) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class},
                (proxy, method, arguments) -> {
                    String name = method.getName();
                    if ("prepareStatement".equals(name)
                            || "prepareCall".equals(name)
                            || "createStatement".equals(name)) {
                        statements.incrementAndGet();
                    }
                    try {
                        return method.invoke(connection, arguments);
                    } catch (InvocationTargetException exception) {
                        throw exception.getTargetException();
                    }
                });
    }
}
