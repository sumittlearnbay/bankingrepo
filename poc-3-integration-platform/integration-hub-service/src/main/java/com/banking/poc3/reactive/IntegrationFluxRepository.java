package com.banking.poc3.reactive;

import com.banking.platform.saga.JpaFluxRepository;
import com.banking.poc3.domain.IntegrationDomain.IntegrationDispatchRecord;
import com.banking.poc3.domain.IntegrationDomain.IntegrationDispatchRepository;
import org.springframework.stereotype.Repository;

@Repository
public class IntegrationFluxRepository extends JpaFluxRepository<IntegrationDispatchRecord, String> {
    public IntegrationFluxRepository(IntegrationDispatchRepository jpaRepository) {
        super(jpaRepository);
    }
}
