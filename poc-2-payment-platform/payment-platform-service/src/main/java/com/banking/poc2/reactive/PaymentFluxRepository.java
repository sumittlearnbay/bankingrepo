package com.banking.poc2.reactive;

import com.banking.platform.saga.JpaFluxRepository;
import com.banking.poc2.domain.PaymentDomain.PaymentOrder;
import com.banking.poc2.domain.PaymentDomain.PaymentOrderRepository;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentFluxRepository extends JpaFluxRepository<PaymentOrder, String> {
    public PaymentFluxRepository(PaymentOrderRepository jpaRepository) {
        super(jpaRepository);
    }
}
