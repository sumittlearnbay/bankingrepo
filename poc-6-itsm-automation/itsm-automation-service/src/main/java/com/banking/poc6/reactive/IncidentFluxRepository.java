package com.banking.poc6.reactive;

import com.banking.platform.saga.JpaFluxRepository;
import com.banking.poc6.domain.ItsmDomain.IncidentRepository;
import com.banking.poc6.domain.ItsmDomain.IncidentTicket;
import org.springframework.stereotype.Repository;

@Repository
public class IncidentFluxRepository extends JpaFluxRepository<IncidentTicket, String> {
    public IncidentFluxRepository(IncidentRepository jpaRepository) {
        super(jpaRepository);
    }
}
