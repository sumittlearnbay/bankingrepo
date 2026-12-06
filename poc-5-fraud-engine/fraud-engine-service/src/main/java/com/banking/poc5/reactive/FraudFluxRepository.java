package com.banking.poc5.reactive;

import com.banking.platform.saga.JpaFluxRepository;
import com.banking.poc5.domain.FraudDomain.FraudCaseRecord;
import com.banking.poc5.domain.FraudDomain.FraudCaseRepository;
import org.springframework.stereotype.Repository;

@Repository
public class FraudFluxRepository extends JpaFluxRepository<FraudCaseRecord, String> {
    public FraudFluxRepository(FraudCaseRepository jpaRepository) {
        super(jpaRepository);
    }
}
