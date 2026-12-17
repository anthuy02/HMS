package com.team12.hms.infrastructure.persistence.adapter;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Helper thực thi các thao tác ngắn, độc lập trên bảng {@code idempotency_records} bằng một
 * {@link HikariDataSource} phụ riêng ({@code idempotency-aux-pool}), tách biệt hoàn toàn khỏi pool chính.
 *
 * <p>Lớp này KHÔNG implement {@link DataSource} và KHÔNG khai báo {@code @Bean DataSource} để giữ nguyên
 * {@code DataSourceAutoConfiguration} của Spring Boot. Các thao tác qua {@code auxPool} chỉ chạy SQL ngắn
 * trên {@code idempotency_records} rồi commit/trả connection ngay, không bao giờ xin connection của pool
 * chính hay acquire advisory lock nên không thể tạo vòng chờ ngược (self-deadlock).
 */
@Component
public class IdempotencyAuxTransactionExecutor implements DisposableBean {

    private static final String AUX_POOL_NAME = "idempotency-aux-pool";

    private final DataSource primaryDataSource;
    private final int auxPoolSize;
    private final Object initLock = new Object();

    private volatile AuxContext auxContext;
    private boolean closed;

    @Autowired
    public IdempotencyAuxTransactionExecutor(
            DataSource primaryDataSource,
            @Value("${app.idempotency.aux-pool-size:4}") int auxPoolSize) {
        this.primaryDataSource = Objects.requireNonNull(primaryDataSource, "primaryDataSource must not be null");
        if (auxPoolSize < 1) {
            throw new IllegalArgumentException("app.idempotency.aux-pool-size phải >= 1, nhận được: " + auxPoolSize);
        }
        this.auxPoolSize = auxPoolSize;
    }

    public <T> T executeWrite(Function<JdbcTemplate, T> action) {
        Objects.requireNonNull(action, "action must not be null");
        AuxContext ctx = ensureInitialized();
        return ctx.writeTxTemplate().execute(status -> action.apply(ctx.jdbcTemplate()));
    }

    public void executeWriteWithoutResult(Consumer<JdbcTemplate> action) {
        Objects.requireNonNull(action, "action must not be null");
        AuxContext ctx = ensureInitialized();
        ctx.writeTxTemplate().executeWithoutResult(status -> action.accept(ctx.jdbcTemplate()));
    }

    public <T> T executeRead(Function<JdbcTemplate, T> action) {
        Objects.requireNonNull(action, "action must not be null");
        AuxContext ctx = ensureInitialized();
        return ctx.readTxTemplate().execute(status -> action.apply(ctx.jdbcTemplate()));
    }

    private AuxContext ensureInitialized() {
        AuxContext current = this.auxContext;
        if (current != null) {
            return current;
        }
        synchronized (initLock) {
            if (this.auxContext != null) {
                return this.auxContext;
            }
            if (this.closed) {
                throw new IllegalStateException("IdempotencyAuxTransactionExecutor đã bị đóng");
            }
            HikariDataSource primaryHikari = unwrapHikari(primaryDataSource);

            HikariConfig config = new HikariConfig();
            config.setPoolName(AUX_POOL_NAME);
            config.setMaximumPoolSize(auxPoolSize);
            config.setMinimumIdle(0);
            config.setAutoCommit(false);
            config.setJdbcUrl(primaryHikari.getJdbcUrl());
            config.setUsername(primaryHikari.getUsername());
            config.setPassword(primaryHikari.getPassword());
            if (primaryHikari.getDriverClassName() != null && !primaryHikari.getDriverClassName().isBlank()) {
                config.setDriverClassName(primaryHikari.getDriverClassName());
            }
            if (primaryHikari.getSchema() != null && !primaryHikari.getSchema().isBlank()) {
                config.setSchema(primaryHikari.getSchema());
            }
            if (primaryHikari.getConnectionInitSql() != null && !primaryHikari.getConnectionInitSql().isBlank()) {
                config.setConnectionInitSql(primaryHikari.getConnectionInitSql());
            }

            HikariDataSource auxDataSource = new HikariDataSource(config);
            DataSourceTransactionManager auxTxManager = new DataSourceTransactionManager(auxDataSource);

            TransactionTemplate writeTxTemplate = new TransactionTemplate(auxTxManager);
            writeTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

            TransactionTemplate readTxTemplate = new TransactionTemplate(auxTxManager);
            readTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            readTxTemplate.setReadOnly(true);

            JdbcTemplate jdbcTemplate = new JdbcTemplate(auxDataSource);

            AuxContext created = new AuxContext(auxDataSource, writeTxTemplate, readTxTemplate, jdbcTemplate);
            this.auxContext = created;
            return created;
        }
    }

    private static HikariDataSource unwrapHikari(DataSource dataSource) {
        try {
            if (dataSource instanceof HikariDataSource hikari) {
                return hikari;
            }
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                return dataSource.unwrap(HikariDataSource.class);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Không thể unwrap HikariDataSource từ primaryDataSource", ex);
        }
        throw new IllegalStateException(
                "primaryDataSource không phải HikariDataSource (actual: " + dataSource.getClass().getName() + ")");
    }

    @Override
    public void destroy() {
        synchronized (initLock) {
            this.closed = true;
            if (this.auxContext != null) {
                this.auxContext.dataSource().close();
                this.auxContext = null;
            }
        }
    }

    private record AuxContext(
            HikariDataSource dataSource,
            TransactionTemplate writeTxTemplate,
            TransactionTemplate readTxTemplate,
            JdbcTemplate jdbcTemplate) {
    }
}
