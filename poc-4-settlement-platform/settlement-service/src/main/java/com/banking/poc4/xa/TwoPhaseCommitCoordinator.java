package com.banking.poc4.xa;

import com.arjuna.ats.jta.TransactionManager;
import jakarta.annotation.PostConstruct;
import jakarta.transaction.Status;
import jakarta.transaction.Transaction;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.stereotype.Service;

import javax.sql.XAConnection;
import javax.transaction.xa.XAResource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * Real Narayana JTA/XA Two-Phase Commit across two independent XA databases:
 * 1) settlement_xa_db
 * 2) ledger_xa_db
 */
@Service
public class TwoPhaseCommitCoordinator {

    private JdbcDataSource settlementXaDs;
    private JdbcDataSource ledgerXaDs;

    @PostConstruct
    void initXaDatabases() throws Exception {
        settlementXaDs = new JdbcDataSource();
        settlementXaDs.setURL("jdbc:h2:mem:xa_settlement;DB_CLOSE_DELAY=-1");
        settlementXaDs.setUser("sa");
        settlementXaDs.setPassword("");

        ledgerXaDs = new JdbcDataSource();
        ledgerXaDs.setURL("jdbc:h2:mem:xa_ledger;DB_CLOSE_DELAY=-1");
        ledgerXaDs.setUser("sa");
        ledgerXaDs.setPassword("");

        try (Connection c1 = settlementXaDs.getConnection(); Statement s1 = c1.createStatement()) {
            s1.execute("CREATE TABLE IF NOT EXISTS xa_settlements (batch_id VARCHAR(64) PRIMARY KEY, amount DECIMAL(19,2))");
        }
        try (Connection c2 = ledgerXaDs.getConnection(); Statement s2 = c2.createStatement()) {
            s2.execute("CREATE TABLE IF NOT EXISTS xa_ledger_posts (batch_id VARCHAR(64) PRIMARY KEY, amount DECIMAL(19,2))");
        }
    }

    public void executeXaTwoPhaseCommit(String batchId, BigDecimal amount, boolean failSecondResource) throws Exception {
        jakarta.transaction.TransactionManager tm = TransactionManager.transactionManager();
        tm.begin();
        Transaction tx = tm.getTransaction();

        XAConnection xa1 = settlementXaDs.getXAConnection();
        XAConnection xa2 = ledgerXaDs.getXAConnection();
        XAResource res1 = xa1.getXAResource();
        XAResource res2 = xa2.getXAResource();
        Connection c1 = null;
        Connection c2 = null;

        try {
            tx.enlistResource(res1);
            c1 = xa1.getConnection();
            try (PreparedStatement ps1 = c1.prepareStatement("INSERT INTO xa_settlements (batch_id, amount) VALUES (?, ?)")) {
                ps1.setString(1, batchId);
                ps1.setBigDecimal(2, amount);
                ps1.executeUpdate();
            }

            tx.enlistResource(res2);
            c2 = xa2.getConnection();
            if (failSecondResource) {
                throw new IllegalStateException("Simulated XA Resource 2 failure before 2PC commit");
            }

            try (PreparedStatement ps2 = c2.prepareStatement("INSERT INTO xa_ledger_posts (batch_id, amount) VALUES (?, ?)")) {
                ps2.setString(1, batchId);
                ps2.setBigDecimal(2, amount);
                ps2.executeUpdate();
            }

            tx.delistResource(res1, XAResource.TMSUCCESS);
            tx.delistResource(res2, XAResource.TMSUCCESS);
            tm.commit();
        } catch (Exception ex) {
            int status = tm.getStatus();
            if (status == Status.STATUS_ACTIVE || status == Status.STATUS_MARKED_ROLLBACK) {
                tm.rollback();
            }
            throw ex;
        } finally {
            if (c1 != null) try { c1.close(); } catch (Exception ignored) {}
            if (c2 != null) try { c2.close(); } catch (Exception ignored) {}
            try { xa1.close(); } catch (Exception ignored) {}
            try { xa2.close(); } catch (Exception ignored) {}
        }
    }

    public boolean existsInSettlementXa(String batchId) throws Exception {
        try (Connection c = settlementXaDs.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM xa_settlements WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1) > 0;
            }
        }
    }

    public boolean existsInLedgerXa(String batchId) throws Exception {
        try (Connection c = ledgerXaDs.getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM xa_ledger_posts WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1) > 0;
            }
        }
    }
}
