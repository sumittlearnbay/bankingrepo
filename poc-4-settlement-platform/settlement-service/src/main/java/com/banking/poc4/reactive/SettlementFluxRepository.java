package com.banking.poc4.reactive;

import com.banking.platform.saga.JpaFluxRepository;
import com.banking.poc4.domain.SettlementDomain.SettlementRecord;
import com.banking.poc4.domain.SettlementDomain.SettlementRepo;
import org.springframework.stereotype.Repository;

@Repository
public class SettlementFluxRepository extends JpaFluxRepository<SettlementRecord, String> {
    public SettlementFluxRepository(SettlementRepo jpaRepository) {
        super(jpaRepository);
    }
}
