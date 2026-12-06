package com.banking.poc1.reactive;

import com.banking.platform.saga.JpaFluxRepository;
import com.banking.poc1.domain.AccountDomain.AccountRepository;
import com.banking.poc1.domain.AccountDomain.BankAccountEntity;
import org.springframework.stereotype.Repository;

@Repository
public class AccountFluxRepository extends JpaFluxRepository<BankAccountEntity, String> {
    public AccountFluxRepository(AccountRepository jpaRepository) {
        super(jpaRepository);
    }
}
